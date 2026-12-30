"""Opens the app and uses it: a list of steps in, plain words about what showed out. Every run starts fresh."""
import json
import pathlib
import re
import shutil
import tempfile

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
    parts = [f"[{n['kind']}]"]
    if n["text"]:
        parts.append(f'"{n["text"]}"')
    if n["desc"] and n["desc"] != n["text"]:
        parts.append(f'"{n["desc"]}"')
    if n["kind"] == "input":
        parts.append(f'holds "{n["value"]}"')
    parts += [w for w in ("selected", "disabled") if n.get(w)]
    return " ".join(parts) + f" ({n['x']},{n['y']} {n['w']}x{n['h']})"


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
                x = (it.get("x", 0) - c.get("centerX", 0)) * z + shot["width"] / 2 - w / 2  # x and y are its middle
                y = (it.get("y", 0) - c.get("centerY", 0)) * z + shot["height"] / 2 - h / 2
                name = it.get("title") or it.get("text") or ""
                rows.append(f'  {it.get("kind")} {it.get("id")}' + (f' "{name[:30]}"' if name else "") + f" ({x:.0f},{y:.0f} {w:.0f}x{h:.0f})")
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


def tell(steps, shots, limit=9000):
    """What happened, in words: the first screen whole, then only what each step changed."""
    if not shots:
        return "Nothing came back."
    first = shots[0]
    if first.get("crash"):
        return first["note"]
    out = [f"{first['note']} Screen {first['width']}x{first['height']}. Each line: kind, words, (left,top widthxheight)."]
    out += [_line(n) for n in first["screen"]]
    board = _board(first)
    if board:
        out += ["Things on the board (a tap on one needs x and y):"] + board
    prev = first
    for i, shot in enumerate(shots[1:]):
        out.append(f"\nStep {i + 1}: {step_words(steps[i]) if i < len(steps) else ''}")
        if not shot["ok"]:
            out.append("FAILED: " + shot["note"])
        if shot.get("crash"):
            break
        a, b = [_line(n) for n in prev["screen"]], [_line(n) for n in shot["screen"]]
        new, gone = [l for l in b if l not in a], [l for l in a if l not in b]
        if len(new) > 25 or shot["width"] != prev["width"]:
            out += ["The screen now:"] + b[:60]
        elif new or gone:
            out += ["+ " + l for l in new] + ["- " + l for l in gone[:25]]
        else:
            out.append("Nothing on the screen changed" + ("." if shot["ok"] else ", because the step did not work."))
        kept = saved_changes(prev, shot)
        if kept:
            out.append("Saved on the phone: " + "; ".join(kept[:14]) + (f"; and {len(kept) - 14} more" if len(kept) > 14 else ""))
        prev = shot
    text = "\n".join(out)
    return text if len(text) <= limit else text[:limit - 200] + "\n... (cut)"
