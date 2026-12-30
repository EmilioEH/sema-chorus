"""Opens the app and uses it: a list of steps in, plain words about what showed out. Every run starts fresh."""
import base64
import collections
import json
import pathlib
import re
import shutil
import tempfile
import zlib

from sema_trial import checks

HERE = pathlib.Path(__file__).resolve().parent / "android"


def play(work, scripts, timeout=600):
    """Runs each list of steps in a freshly opened app. Returns (results, build error or None)."""
    work = pathlib.Path(work)
    dest = work / "app/src/testDebug/java/com/emilioeh/cudo/NightHandsTest.kt"
    dest.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(HERE / "NightHandsTest.kt", dest)
    tmp = pathlib.Path(tempfile.mkdtemp(prefix="hands-"))
    (tmp / "in.json").write_text(json.dumps(scripts), encoding="utf-8")
    try:
        code, out, err = checks._run([str(work / "gradlew"), "-p", str(work), ":app:testDebugUnitTest", "--tests", "com.emilioeh.cudo.NightHandsTest",
                                      "-I", str(HERE / "night.init.gradle"), f"-PnightIn={tmp / 'in.json'}", f"-PnightOut={tmp / 'out.json'}",
                                      "--console=plain", *checks.SMALL_GRADLE], timeout, env=checks._android_env())
        if (tmp / "out.json").is_file():
            return json.loads((tmp / "out.json").read_text(encoding="utf-8")), None
        if code == -1:
            return [], "The app took too long and was stopped."
        return [], "It does not compile:\n" + checks.shorten_compile_errors(out + "\n" + err, work)
    finally:
        dest.unlink(missing_ok=True)
        shutil.rmtree(tmp, ignore_errors=True)


# ---------- telling ----------

def _line(n):
    if n["desc"] == "Board" and n["kind"] == "text" and n["w"] > 300 and n["h"] > 300:
        return "[board] the open board, behind everything else"
    parts = [f"[{n['kind']}]"]
    if n["text"]:
        parts.append(f'"{n["text"]}"')
    if n["desc"] and n["desc"] != n["text"]:
        parts.append(f'"{n["desc"]}"')
    if n["kind"] == "input":
        parts.append(f'holds "{n["value"]}"')
    parts += [w for w in ("selected", "disabled") if n.get(w)]
    if n.get("over"):
        return " ".join(parts) + " in a window on top, use its words"
    return " ".join(parts) + f" at {n['x'] + n['w'] // 2},{n['y'] + n['h'] // 2} ({n['w']}x{n['h']})"


def _board(shot):
    """Where each thing on the open board is on the screen, worked out from what the app saved."""
    for path, text in (shot.get("saved") or {}).items():
        if path.endswith("board.json"):
            try:
                b = json.loads(text)
            except json.JSONDecodeError:
                continue
            c = b.get("camera") or {}
            z = c.get("zoom", 1)
            rows = []
            for it in b.get("items", [])[:20]:
                w, h = it.get("w", 0) * z, it.get("h", 0) * z
                x = (it.get("x", 0) - c.get("centerX", 0)) * z + shot["width"] / 2  # x and y are its middle
                y = (it.get("y", 0) - c.get("centerY", 0)) * z + shot["height"] / 2
                name = it.get("title") or it.get("text") or ""
                rows.append(f'  {it.get("kind")} {it.get("id")}' + (f' "{name[:30]}"' if name else "") + f" at {x:.0f},{y:.0f} ({w:.0f}x{h:.0f})")
            return rows
    return []


def _flat(value, at=""):
    if isinstance(value, dict):
        out = {}
        for k, v in value.items():
            out.update(_flat(v, f"{at}.{k}" if at else str(k)))
        return out
    if isinstance(value, list):
        out = {}
        for i, v in enumerate(value):
            key = v.get("id", i) if isinstance(v, dict) else i
            out.update(_flat(v, f"{at}[{key}]"))
        return out or {at: []}
    return {at: value}


def _facts(shot):
    """Everything the app saved, one value per name."""
    out = {}
    for path, text in (shot.get("saved") or {}).items():
        short = path.split("/")[-1]
        try:
            for k, v in _flat(json.loads(text)).items():
                if not re.search(r"(updatedAt|createdAt)$", k):
                    out[f"{short}: {k}"] = v
        except json.JSONDecodeError:
            for m in re.finditer(r'<(\w+) name="([^"]+)"(?: value="([^"]*)")?\s*/?>([^<]*)', text):
                out[f"{short}: {m.group(2)}"] = m.group(3) if m.group(3) is not None else m.group(4)
    return out


def _r(v):
    return f"{v:.1f}".rstrip("0").rstrip(".") if isinstance(v, float) else json.dumps(v)


def saved_changes(a, b):
    x, y = _facts(a), _facts(b)
    out = []
    for k in sorted(set(x) | set(y)):
        if k not in x:
            out.append(f"{k} = {_r(y[k])} (new)")
        elif k not in y:
            out.append(f"{k} is gone")
        elif x[k] != y[k]:
            out.append(f"{k}: {_r(x[k])} -> {_r(y[k])}")
    return out


def step_words(s):
    rest = ", ".join(f"{k}={json.dumps(v)}" for k, v in s.items() if k != "do")
    return s.get("do", "?") + (f" ({rest})" if rest else "")


NAMES = {"black": (20, 20, 24), "white": (250, 250, 250), "gray": (128, 128, 132), "red": (220, 50, 50), "orange": (240, 140, 40), "yellow": (250, 215, 70), "green": (60, 170, 90),
         "blue": (60, 120, 240), "purple": (130, 90, 230), "pink": (240, 110, 170), "teal": (40, 170, 170), "brown": (130, 90, 60)}


def _color(c):
    name = min(NAMES, key=lambda k: sum((a - b) ** 2 for a, b in zip(NAMES[k], c)))
    return f"{name} #{c[0]:02x}{c[1]:02x}{c[2]:02x}"


def drawn_changes(a, b, most=5):
    """What changed in the drawing itself, away from buttons and words: outlines, dots and filled areas."""
    if not a.get("picture") or not b.get("picture") or a["width"] != b["width"]:
        return []
    w, h = b["width"], b["height"]
    x, y = zlib.decompress(base64.b64decode(a["picture"])), zlib.decompress(base64.b64decode(b["picture"]))
    lines = {json.dumps({k: n[k] for k in ("text", "desc", "value", "selected", "x", "y", "w", "h")}) for n in a["screen"]}
    moved = [n for n in b["screen"] if json.dumps({k: n[k] for k in ("text", "desc", "value", "selected", "x", "y", "w", "h")}) not in lines]
    now = {json.dumps({k: n[k] for k in ("text", "desc", "value", "selected", "x", "y", "w", "h")}) for n in b["screen"]}
    moved += [n for n in a["screen"] if json.dumps({k: n[k] for k in ("text", "desc", "value", "selected", "x", "y", "w", "h")}) not in now]
    skip = [(n["x"] - 8, n["y"] - 8, n["x"] + n["w"] + 8, n["y"] + n["h"] + 8) for n in moved if n["w"] * n["h"] < w * h * 0.4]
    diff = set()
    for i in range(w * h):
        j = i * 3
        if x[j:j + 3] != y[j:j + 3] and abs(x[j] - y[j]) + abs(x[j + 1] - y[j + 1]) + abs(x[j + 2] - y[j + 2]) > 40:
            px, py = i % w, i // w
            if not any(l <= px <= r and t <= py <= u for l, t, r, u in skip):
                diff.add((px, py))
    if len(diff) > w * h * 0.6:
        return ["almost the whole picture is different"]
    out = []
    while diff:
        todo, got = [diff.pop()], []
        while todo:
            px, py = todo.pop()
            got.append((px, py))
            for dx in range(-2, 3):
                for dy in range(-2, 3):
                    q = (px + dx, py + dy)
                    if q in diff:
                        diff.discard(q)
                        todo.append(q)
        if len(got) < 6:
            continue
        l, t = min(p[0] for p in got), min(p[1] for p in got)
        ww, hh = max(p[0] for p in got) - l + 1, max(p[1] for p in got) - t + 1
        col = collections.Counter(tuple(y[(q[1] * w + q[0]) * 3:(q[1] * w + q[0]) * 3 + 3]) for q in got).most_common(1)[0][0]
        what = "a dot" if ww <= 18 and hh <= 18 else "a line" if min(ww, hh) <= 5 else "an outline" if len(got) < ww * hh * 0.3 else "an area"
        inside = ""
        if what == "an outline":
            # Which lines it is made of: tells one box around two things from a box around each.
            cols, rows = collections.Counter(p[0] for p in got), collections.Counter(p[1] for p in got)
            inside = _lines(cols, hh, "upright lines at x") + _lines(rows, ww, "flat lines at y")
        out.append((len(got), f"{what} from {l},{t} to {l + ww - 1},{t + hh - 1}, now {_color(col)}{inside}"))
    if len(out) > 60:
        return ["many things moved or were redrawn"]
    out.sort(key=lambda o: -o[0])
    return [o[1] for o in out[:most] if o[0] >= 25 or o is out[0]]


def _lines(count, length, words):
    at = sorted(k for k, n in count.items() if n >= length * 0.4)
    firsts = [k for i, k in enumerate(at) if i == 0 or k - at[i - 1] > 3]
    return f", {words} {', '.join(map(str, firsts))}" if firsts else ""


HOW = "Each line: kind, words, the x,y of its middle, (width x height)."


def tell(steps, shots, limit=9000, start=True, skip=0):
    """What happened, in words: the first screen whole, then only what each step changed. The first [skip] steps were told before."""
    if not shots:
        return "Nothing came back."
    first = shots[0]
    if first.get("crash"):
        return first["note"]
    out = []
    if start:
        out += [f"{first['note']} Screen {first['width']}x{first['height']}. {HOW}"] + [_line(n) for n in first["screen"]]
        board = _board(first)
        if board:
            out += ["Things on the board:"] + board
    prev = first
    for i, shot in enumerate(shots[1:]):
        old = i < skip
        if old and shot["ok"]:
            prev = shot
            continue
        out.append(f"\n{'An earlier step' if old else 'Step ' + str(i - skip + 1)}: {step_words(steps[i]) if i < len(steps) else ''}")
        if not shot["ok"]:
            out.append("FAILED: " + shot["note"])
        if shot.get("crash"):
            break
        a, b = [_line(n) for n in prev["screen"]], [_line(n) for n in shot["screen"]]
        new, gone = [l for l in b if l not in a], [n for n in prev["screen"] if _line(n) not in b]
        if len(new) > 25 or shot["width"] != prev["width"]:
            out += ["The screen now:"] + b[:60]
        elif new or gone:
            out += ["+ " + l for l in new]
            words = [n["text"] or n["desc"] or n["value"] or n["kind"] for n in gone]
            left = [w for w in words if not any(f'"{w}"' in l for l in new)]
            if left:
                out.append("No longer there: " + ", ".join(left[:30]))
        else:
            out.append("No buttons or words changed" + ("." if shot["ok"] else ", because the step did not work."))
        if not shot["ok"]:
            out.append("On the screen: " + ", ".join(dict.fromkeys(f'"{n["desc"] or n["text"]}"' for n in shot["screen"] if n["desc"] or n["text"]))[:900])
        drawn = drawn_changes(prev, shot)
        if drawn:
            out.append("The drawing changed: " + "; ".join(drawn))
        kept = saved_changes(prev, shot)
        if kept:
            out.append("Saved on the phone: " + "; ".join(kept[:14]) + (f"; and {len(kept) - 14} more" if len(kept) > 14 else ""))
        prev = shot
    text = "\n".join(out).strip()
    return text if len(text) <= limit else text[:limit - 200] + "\n... (cut)"


class Phone:
    """The app in someone's hand: every use goes on where the last one stopped, until the app is changed or closed.
    Behind it the app starts fresh each time and does the earlier steps again."""

    def __init__(self, work):
        self.work, self.done, self.version, self.start = work, [], None, None

    def use(self, steps, version="", fresh=False, limit=9000):
        """Returns (words, build error or None)."""
        words = ""
        if version != self.version:
            words = "This is the app with your last change, freshly opened.\n" if self.version is not None and self.done else ""
            self.done, self.version = [], version
        elif fresh:
            self.done, words = [], "Freshly opened.\n"
        before = list(self.done)
        got, wrong = play(self.work, [before + steps])
        if wrong:
            return "", wrong
        shots = got[0] if got else []
        now = [_line(n) for n in shots[0]["screen"]] if shots and not shots[0].get("crash") else None
        show = not before and now != self.start
        if not before and now is not None:
            words += "" if show else "It starts with the same screen as before.\n"
            self.start = now
        elif before:
            words = "Going on from where you were."
        for step, shot in zip(steps, shots[1 + len(before):]):
            if shot["ok"] and not shot.get("crash"):
                self.done.append(step)
        if shots and shots[-1].get("crash"):
            self.done = []
        return (words + "\n" + tell(before + steps, shots, limit, start=show, skip=len(before))).strip(), None
