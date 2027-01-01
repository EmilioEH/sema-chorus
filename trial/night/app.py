"""Opens the app and uses it: a list of steps in, plain words about what showed out. Every run starts fresh."""
import base64
import collections
import hashlib
import json
import pathlib
import re
import shutil
import tempfile
import zlib

from sema_trial import checks

from . import saved

HERE = pathlib.Path(__file__).resolve().parent / "android"


AI = False  # True when the wish is about the app's own AI: then a stand-in answers for it


def needs_ai(request):
    """Does he ask for something the app's own AI does?"""
    return bool(re.search(r"\b(helper|ai|gemma|assistant|suggest\w*|summar\w*|name ideas)\b", request, re.I))


def play(work, scripts, timeout=600, trace=False):
    """Runs each list of steps in a freshly opened app. Returns (results, build error or None)."""
    return tuple(saved.once("play", [saved.code_of(work), scripts, trace, AI] if saved.os.environ.get("NIGHT_SAVED") else None, lambda: _play(work, scripts, timeout, trace)))


def _play(work, scripts, timeout, trace):
    work = pathlib.Path(work)
    dest = work / "app/src/testDebug/java/com/emilioeh/cudo/NightHandsTest.kt"
    dest.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(HERE / "NightHandsTest.kt", dest)
    also = dest.parent / "NightTrace.kt"
    if trace:
        shutil.copy2(HERE / "NightTrace.kt", also)
    tmp = pathlib.Path(tempfile.mkdtemp(prefix="hands-"))
    (tmp / "in.json").write_text(json.dumps(scripts), encoding="utf-8")
    try:
        code, out, err = checks._run([str(work / "gradlew"), "-p", str(work), ":app:testDebugUnitTest", "--tests", "com.emilioeh.cudo.NightHandsTest",
                                      "-I", str(HERE / "night.init.gradle"), *(["-I", str(HERE / "trace.init.gradle")] if trace else []), f"-PnightIn={tmp / 'in.json'}", f"-PnightOut={tmp / 'out.json'}", *(["-PnightAi=true"] if AI else []),
                                      "--console=plain", *checks.SMALL_GRADLE], timeout, env=checks._android_env())
        if (tmp / "out.json").is_file():
            return json.loads((tmp / "out.json").read_text(encoding="utf-8")), None
        if code == -1:
            return [], "The app took too long and was stopped."
        return [], "It does not compile:\n" + checks.shorten_compile_errors(out + "\n" + err, work)
    finally:
        dest.unlink(missing_ok=True)
        also.unlink(missing_ok=True)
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
            mx, my = shot.get("middle") or (shot["width"] / 2, shot["height"] / 2)
            for it in b.get("items", [])[:20]:
                w, h = it.get("w", 0) * z, it.get("h", 0) * z
                x = (it.get("x", 0) - c.get("centerX", 0)) * z + mx  # x and y are its middle
                y = (it.get("y", 0) - c.get("centerY", 0)) * z + my
                name = it.get("title") or it.get("text") or ""
                rows.append(f'  {it.get("kind")} {it.get("id")}' + (f' "{name[:30]}"' if name else "") + f" at {x:.0f},{y:.0f} ({w:.0f}x{h:.0f})")
            return rows
    return []


def about(shot):
    """What lies on the board, in one line, and what belongs together."""
    for path, text in (shot.get("saved") or {}).items():
        if path.endswith("board.json"):
            try:
                items = json.loads(text).get("items", [])
            except json.JSONDecodeError:
                continue
            groups = {}
            for it in items:
                if it.get("group"):
                    groups.setdefault(it["group"], []).append(str(it.get("id"))[:6])
            names = ", ".join(f"{str(it.get('id'))[:6]} is a {str(it.get('kind')).lower()}" for it in items[:12])
            return f"On the board: {names}." + "".join(f" {' and '.join(g)} are a group." for g in groups.values() if len(g) > 1)
    return ""


def _rects(shot):
    """The same as numbers: (id, left, top, right, bottom)."""
    out = []
    for row in _board(shot):
        m = re.match(r"\s*\w+ ([\w-]+).* at (-?\d+),(-?\d+) \((\d+)x(\d+)\)$", row)
        if m:
            x, y, w, h = map(int, m.groups()[1:])
            out.append((m.group(1)[:6], x - w / 2, y - h / 2, x + w / 2, y + h / 2))
    return out


def _boxes(ups, flats, area, things, near=3.5):
    """Which lines are boxes around things on the board: ["around b1", "around b1 and b2 together"]."""
    hit = lambda at, where: any(abs(k - at) <= near for k in where)
    l0, t0, r0, b0 = area
    inside = [t for t in things if t[1] >= l0 - near and t[2] >= t0 - near and t[3] <= r0 + near and t[4] <= b0 + near]
    out = [t[0] for t in inside if hit(t[1], ups) and hit(t[3], ups) and hit(t[2], flats) and hit(t[4], flats)]
    if not out and len(inside) == 1 and (hit(inside[0][2], flats) and hit(inside[0][4], flats) or hit(inside[0][1], ups) and hit(inside[0][3], ups)):
        out = [inside[0][0]]
    if len(ups) >= 2 and len(flats) >= 2:
        l, r, t, b = min(ups), max(ups), min(flats), max(flats)
        held = [x for x in inside if x[1] > l + near and x[3] < r - near and x[2] > t + near and x[4] < b - near]
        if len(held) > 1:
            out.append(" and ".join(x[0] for x in held) + " together")
        elif held and held[0][0] not in out:
            out.append(held[0][0])
    return ["around " + o for o in out]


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


PLAIN = ("kind", "text", "title", "x", "y", "w", "h", "fontSize", "group")


def saved_changes(a, b):
    x, y = _facts(a), _facts(b)
    out, whole = [], {}
    for k in sorted(set(x) | set(y)):
        m = re.match(r"(.*)\[([^\[\]]+)\]\.([^\[\]]+)$", k)
        thing = m and m.group(1) + "[" + m.group(2)
        if thing and (k in x) != (k in y) and not any(o.startswith(thing + "]") for o in (x if k in y else y)):
            whole.setdefault((thing, k in y), {})[m.group(3)] = (y if k in y else x)[k]
        elif k not in x:
            out.append(f"{k} = {_r(y[k])} (new)")
        elif k not in y:
            out.append(f"{k} is gone")
        elif x[k] != y[k]:
            out.append(f"{k}: {_r(x[k])} -> {_r(y[k])}")
    rows = []
    for (thing, new), facts in whole.items():
        name = re.sub(r"([0-9a-f]{6})[0-9a-f]{2}-[0-9a-f-]{20,}$", r"\1", thing) + "]"
        told = ", ".join(f"{k}={_r(facts[k])}" for k in PLAIN if facts.get(k) not in (None, "", 0)) or ", ".join(f"{k}={_r(v)}" for k, v in list(facts.items())[:4])
        rows.append((told, f"{name} is new: {told}" if new else f"{name} is gone"))
    out += [r for _, r in sorted(rows, key=lambda r: r[0])]  # not by their ids, those are made up anew each time
    return [re.sub(r"\[([0-9a-f]{6})[0-9a-f]{2}-[0-9a-f-]{20,}\]", r"[\1]", o) for o in out]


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
    if x == y:
        return []
    lines = {json.dumps({k: n[k] for k in ("text", "desc", "value", "selected", "x", "y", "w", "h")}) for n in a["screen"]}
    moved = [n for n in b["screen"] if json.dumps({k: n[k] for k in ("text", "desc", "value", "selected", "x", "y", "w", "h")}) not in lines]
    now = {json.dumps({k: n[k] for k in ("text", "desc", "value", "selected", "x", "y", "w", "h")}) for n in b["screen"]}
    moved += [n for n in a["screen"] if json.dumps({k: n[k] for k in ("text", "desc", "value", "selected", "x", "y", "w", "h")}) not in now]
    skip = [(n["x"] - 14, n["y"] - 14, n["x"] + n["w"] + 14, n["y"] + n["h"] + 14) for n in moved if n["w"] * n["h"] < w * h * 0.4]
    diff = set()
    for py in range(h):
        row = py * w * 3
        if x[row:row + w * 3] == y[row:row + w * 3]:
            continue
        for px in range(w):
            j = row + px * 3
            if x[j:j + 3] != y[j:j + 3] and abs(x[j] - y[j]) + abs(x[j + 1] - y[j + 1]) + abs(x[j + 2] - y[j + 2]) > 40:
                if not any(l <= px <= r and t <= py <= u for l, t, r, u in skip):
                    diff.add((px, py))
    if len(diff) > w * h * 0.6:
        return ["almost the whole picture is different"]
    out, boxes, paint = [], {"new": [], "gone": []}, {}
    parts = _parts(diff, 2)
    if len(parts) > 60:  # dashed and dotted lines fall apart into many pieces
        parts = _parts(diff, 5)
    for got in parts:
        if len(got) < 6:
            continue
        l, t = min(p[0] for p in got), min(p[1] for p in got)
        ww, hh = max(p[0] for p in got) - l + 1, max(p[1] for p in got) - t + 1
        col = collections.Counter(tuple(y[(q[1] * w + q[0]) * 3:(q[1] * w + q[0]) * 3 + 3]) for q in got).most_common(1)[0][0]
        what = "a dot" if ww <= 18 and hh <= 18 else "a line" if min(ww, hh) <= 5 else "an outline" if len(got) < ww * hh * 0.3 else "an area"
        inside = ""
        if what == "an outline":
            # Which lines it is made of: tells one box around two things from a box around each.
            for way, side, shot in (("new", y, b), ("gone", x, a)):
                on = _line_points(got, side, w, h)
                ups, flats = _firsts(collections.Counter(p[0] for p in on), hh), _firsts(collections.Counter(p[1] for p in on), ww)
                found = _boxes(ups, flats, (l, t, l + ww, t + hh), _rects(shot))
                boxes[way] += found
                for n in found:
                    paint[way, n] = _color(collections.Counter(tuple(side[(q[1] * w + q[0]) * 3:(q[1] * w + q[0]) * 3 + 3]) for q in on).most_common(1)[0][0])
            cols, rows = collections.Counter(p[0] for p in got), collections.Counter(p[1] for p in got)
            inside = _lines(cols, hh, "upright lines at x") + _lines(rows, ww, "flat lines at y")
        out.append((len(got), f"{what} from {l},{t} to {l + ww - 1},{t + hh - 1}, now {_color(col)}{inside}"))
    # A box at the same place on both sides: one covers the other, so only its look is different.
    both = [n for n in dict.fromkeys(boxes["new"]) if n in boxes["gone"]]
    told = [f"{'a box is drawn' if way == 'new' else 'no box any more'} {n}" for way in ("new", "gone") for n in dict.fromkeys(boxes[way]) if n not in both]
    told += [f"the box {n} is {paint['new', n]} now, it was {paint['gone', n]}" for n in both]
    if told:
        return told
    if len(out) > 60:
        return ["many things moved or were redrawn"]
    out.sort(key=lambda o: -o[0])
    return [o[1] for o in out[:most] if o[0] >= 25 or o is out[0]]


def _parts(diff, reach):
    """Points that lie close together, group by group."""
    left, out = set(diff), []
    while left:
        todo, got = [left.pop()], []
        while todo:
            px, py = todo.pop()
            got.append((px, py))
            for dx in range(-reach, reach + 1):
                for dy in range(-reach, reach + 1):
                    q = (px + dx, py + dy)
                    if q in left:
                        left.discard(q)
                        todo.append(q)
        out.append(got)
    return out


def _line_points(got, side, w, h):
    """The points where this picture has a line: the color there is none that lies between the colors on both sides of it,
    as it would for the plain edge of a filled thing."""
    mine, out = set(got), []

    def beside(px, py, dx, dy):
        for far in range(1, 7):
            q = (px + dx * far, py + dy * far)
            if not (0 <= q[0] < w and 0 <= q[1] < h):
                return None
            if q not in mine:
                return side[(q[1] * w + q[0]) * 3:(q[1] * w + q[0]) * 3 + 3]
        return None

    for px, py in got:
        c, verdicts = side[(py * w + px) * 3:(py * w + px) * 3 + 3], []
        for dx, dy in ((1, 0), (0, 1)):
            m, n = beside(px, py, dx, dy), beside(px, py, -dx, -dy)
            if m and n:
                verdicts.append(any(not min(i, j) - 16 <= k <= max(i, j) + 16 for i, j, k in zip(m, n, c)))
        if verdicts and all(verdicts):
            out.append((px, py))
    return out


def _firsts(count, length):
    at = sorted(k for k, n in count.items() if n >= length * 0.3)
    return [k for i, k in enumerate(at) if i == 0 or k - at[i - 1] > 3]


def _lines(count, length, words):
    at = sorted(k for k, n in count.items() if n >= length * 0.4)
    firsts = [k for i, k in enumerate(at) if i == 0 or k - at[i - 1] > 3]
    return f", {words} {', '.join(map(str, firsts))}" if firsts else ""


HOW = "Each line: kind, words, the x,y of its middle, (width x height)."


def _start(first):
    board = _board(first)
    return [f"{first['note']} Screen {first['width']}x{first['height']}. {HOW}"] + [_line(n) for n in first["screen"]] + (["Things on the board:"] + board if board else [])


def _changed(before, new):
    """Told apart: what is new, what only moved, and what was there already but has another size now."""
    had, out = {}, []
    for n in before:
        had.setdefault((n["kind"], n["text"], n["desc"]), n)
    for n in new:
        o = had.get((n["kind"], n["text"], n["desc"])) if n["text"] or n["desc"] else None
        if o and o["w"] * o["h"] and not 0.75 <= n["w"] * n["h"] / (o["w"] * o["h"]) <= 1.33:
            out.append(f'"{n["desc"] or n["text"]}" gets {"smaller" if n["w"] * n["h"] < o["w"] * o["h"] else "bigger"} ({o["w"]}x{o["h"]} -> {n["w"]}x{n["h"]})')
        elif o and (o["value"], o.get("selected"), o.get("disabled")) == (n["value"], n.get("selected"), n.get("disabled")):
            out.append("moved: " + _line(n))
        else:
            out.append("+ " + _line(n))
    return out


def _step(prev, shot):
    """What one step changed, line by line."""
    out = []
    if not shot["ok"]:
        out.append("FAILED: " + (shot["note"].strip().splitlines() or [""])[0])
    if shot.get("crash"):
        return out
    a, b = [_line(n) for n in prev["screen"]], [_line(n) for n in shot["screen"]]
    new, gone = [l for l in b if l not in a], [n for n in prev["screen"] if _line(n) not in b]
    if len(new) > 25 or shot["width"] != prev["width"]:
        out += ["The screen now:"] + b[:60]
    elif new or gone:
        out += _changed(prev["screen"], [n for n in shot["screen"] if _line(n) in new])
        words = [n["text"] or n["desc"] or n["value"] or n["kind"] for n in gone]
        left = [w for w in words if not any(f'"{w}"' in l for l in new)]
        if left:
            out.append("No longer there: " + ", ".join(f'"{l}"' for l in left[:30]))
    else:
        out.append("No buttons or words changed" + ("." if shot["ok"] else ", because the step did not work."))
    if not shot["ok"]:
        out.append("On the screen: " + ", ".join(dict.fromkeys(f'"{n["desc"] or n["text"]}"' for n in shot["screen"] if n["desc"] or n["text"]))[:900])
    kept = saved_changes(prev, shot)
    if kept:
        out.append("Saved on the phone: " + "; ".join(kept[:14]) + (f"; and {len(kept) - 14} more" if len(kept) > 14 else ""))
        was = _board(prev)
        moved = [l.strip() for l in _board(shot) if l not in was]
        if moved:
            out.append("On the board now: " + "; ".join(moved[:6]))
    drawn = drawn_changes(prev, shot, most=3 if kept else 5)
    if drawn:
        out.append("The drawing changed: " + "; ".join(drawn))
    return out


def tell(steps, shots, limit=9000, start=True, skip=0, old=None):
    """What happened, in words: the first screen whole, then only what each step changed. The first [skip] steps were told before.
    With [old], the same steps in the app before the change, it also says where the two differ."""
    if not shots:
        return "Nothing came back."
    first = shots[0]
    if first.get("crash"):
        return first["note"]
    out = _start(first) if start else []
    before = old[0] if old and not old[0].get("crash") else None
    if before and start:
        a, b = _start(before), _start(first)
        if a != b:
            out += ["Different before the change: " + "; ".join(["there was " + l.strip() for l in a if l not in b][:8] + ["there was no " + l.strip() for l in b if l not in a][:8])]
    same = bool(before) and _start(before) == _start(first)
    prev, prev_old = first, before
    for i, shot in enumerate(shots[1:]):
        lines = _step(prev, shot) if i >= skip or not shot["ok"] else []
        was = old[i + 1] if before and i + 1 < len(old) else None
        if i >= skip or not shot["ok"]:
            out.append(f"\n{'An earlier step' if i < skip else 'Step ' + str(i - skip + 1)}: {step_words(steps[i]) if i < len(steps) else ''}")
            out += lines
            if was and prev_old:
                then = _step(prev_old, was)
                if not alike(then, lines):
                    same = False
                    out.append("BEFORE THE CHANGE this step did: " + ("; ".join(l for l in then if l not in lines) or "less: not " + "; ".join(l for l in lines if l not in then))[:900])
        elif before and not was:
            same = False
        if shot.get("crash"):
            break
        prev, prev_old = shot, was if was and not was.get("crash") else None
    if before and len(shots) > 1 + skip:
        if same and len(old) == len(shots):
            out.append("\nBefore the change, the app did exactly the same in all of these steps.")
        elif prev_old is None:
            out.append("\nBefore the change, the app could not do these steps up to the end.")
    text = "\n".join(out).strip()
    return text if len(text) <= limit else text[:limit - 200] + "\n... (cut)"


def _plain(lines):
    """Without made-up ids, so that two runs of the same steps can be compared."""
    return [re.sub(r"\[[0-9a-f]{6}\]|\b[0-9a-f]{8}-[0-9a-f-]{20,}\b|\b(?=[a-f]*[0-9])(?=[0-9]*[a-f])[0-9a-f]{6}\b(?=;|$| and| together)", "[id]", l) for l in lines]


def source(work):
    """A mark for the exact code of the app in a folder."""
    h, top = hashlib.sha256(), pathlib.Path(work)
    for f in sorted(top.glob("app/src/main/**/*")):
        if f.is_file():
            h.update(str(f.relative_to(top)).encode() + f.read_bytes())
    return h.hexdigest()


def alike(a, b):
    """The same lines, when a hair's breadth in a drawing is left aside."""
    a, b = _plain(a), _plain(b)
    if len(a) != len(b):
        return False
    for x, y in zip(a, b):
        if x == y:
            continue
        if not x.startswith("The drawing changed") or re.sub(r"\d+", "#", x) != re.sub(r"\d+", "#", y):
            return False
        if any(abs(int(m) - int(n)) > 3 for m, n in zip(re.findall(r"\d+", re.sub(r"#\w{6}", "", x)), re.findall(r"\d+", re.sub(r"#\w{6}", "", y)))):
            return False
    return True


class Phone:
    """The app in someone's hand: every use goes on where the last one stopped, until the app is changed or closed.
    Behind it the app starts fresh each time and does the earlier steps again. With [old], the app as it was before the
    change, every step is done there too and the differences are told."""

    past = {}  # what the old app did, by its folder and steps: it never changes

    def __init__(self, work, old=None):
        self.work, self.old, self.done, self.version, self.start = work, old, [], None, None
        self.differs = None  # did anything ever go differently than before the change, in this version?

    def _old(self, steps):
        key = (str(self.old), json.dumps(steps))
        if key not in self.past:
            got, wrong = play(self.old, [steps])
            self.past[key] = None if wrong or not got else got[0]
        return self.past[key]

    def use(self, steps, version="", fresh=False, limit=9000):
        """Returns (words, build error or None)."""
        words = ""
        if version != self.version:
            words = "This is the app with your last change, freshly opened.\n" if self.version is not None and self.done else ""
            self.done, self.version, self.differs = [], version, None
        elif fresh:
            self.done, words = [], "Freshly opened.\n"
        before = list(self.done)
        got, wrong = play(self.work, [before + steps])
        if wrong:
            return "", wrong
        shots = got[0] if got else []
        old = self._old(before + steps) if self.old and shots else None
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
        told = tell(before + steps, shots, limit, start=show, skip=len(before), old=old)
        if old:
            self.differs = bool(self.differs) or "before the change" in told.lower().replace("before the change, the app did exactly the same", "")
        return (words + "\n" + told).strip(), None
