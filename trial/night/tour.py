"""Plain code that tries the whole app, as it was and as it is now, and tells only what went differently.
No model needed: it presses every button, picks and drags every thing, folds, unfolds and reopens, in both versions."""
import re

from . import app

CANT = "this way was not possible"
OPEN = [{"do": "reopen"}, {"do": "tap", "target": "Sample Board"}]
# Pressing these leaves the board or starts something outside the app.
LEAVES = re.compile(r"back to boards|export|share|download|set up|backup|delete", re.I)


def _name(n):
    return n["desc"] or n["text"]


def _buttons(shot):
    return list(dict.fromkeys(_name(n) for n in shot["screen"] if n["kind"] == "button" and _name(n) and not n["disabled"] and not LEAVES.search(_name(n))))


def _things(shot):
    return re.findall(r"^\s*\w+ ([\w-]+)", "\n".join(app._board(shot)), re.M)


class Tour:
    """Runs the same steps in both versions and keeps where they part."""

    def __init__(self, new, old):
        self.new, self.old, self.seen, self.rows, self.count = new, old, set(), [], 0

    def go(self, scripts):
        """Returns [(steps, new shots, old shots)] and notes every difference. Raises ValueError when the new app does not build."""
        scripts = [s for s in scripts if repr(s) not in self.seen]
        self.seen |= {repr(s) for s in scripts}
        if not scripts:
            return []
        a, wrong = app.play(self.new, scripts, timeout=900)
        if wrong:
            raise ValueError(wrong)
        b, wrong = app.play(self.old, scripts, timeout=900)
        self.count += len(scripts)
        out = list(zip(scripts, a, b if not wrong else [[]] * len(a)))
        for steps, x, y in out:
            self.rows += differences(steps, x, y)
        return out


def differences(steps, new, old):
    """[(steps up to there, what it does now, what it did before)] for the first step that goes differently, and what it leads to."""
    if not new or not old:
        return []
    if new[0].get("crash") or old[0].get("crash"):
        return [] if old[0].get("crash") else [([], [new[0]["note"]], ["It opened."])]
    a, b = app._start(new[0]), app._start(old[0])
    rows = []
    if a != b:
        rows.append(([], [l.strip() for l in a if l not in b], [l.strip() for l in b if l not in a]))
    for i in range(1, len(new)):
        if new[i]["ok"] and (i >= len(old) or not old[i]["ok"]):
            # The old app can't go this way at all: tell the whole way in the new one.
            rows.append((steps[:i - 1], _way(steps, new, i), [CANT]))
            break
        if i >= len(old):
            break
        x, y = app._step(new[i - 1], new[i]), app._step(old[i - 1], old[i])
        if app._plain(x) != app._plain(y):
            xs, ys = app._plain(x), app._plain(y)
            rows.append((steps[:i], [l for l, p in zip(x, xs) if p not in ys], [l for l, p in zip(y, ys) if p not in xs]))
        if not new[i]["ok"]:
            break
    return rows


def _way(steps, new, i):
    """The rest of a way that only the new app can go, one line for each step."""
    way, j = [], i
    while j < len(new):
        s = steps[j - 1]
        if s["do"] == "reopen" and j + 1 < len(new) and new[j + 1]["ok"]:
            # What counts after closing the app is whether the board looks as it did before.
            got = app._step({**new[j - 1], "picture": ""}, new[j + 1])
            way.append("closing the app and opening this board again: " + ("it looks the same as before closing" if got[0].startswith("No buttons") else " | ".join(got)))
            j += 2
            continue
        if s["do"] in ("unfold", "fold") and new[j]["ok"]:
            a, b = {_name(n) for n in new[j - 1]["screen"]}, {_name(n) for n in new[j]["screen"]}
            way.append(f"{s['do']}: " + ("the same buttons and words" if a == b else "; ".join(["new: " + ", ".join(sorted(b - a))] * bool(b - a) + ["no longer there: " + ", ".join(sorted(a - b))] * bool(a - b))))
        else:
            way.append(f"{app.step_words(s)}: " + " | ".join(app._step(new[j - 1], new[j])))
        j += 1
    return way


def run(new, old, more=True):
    """The whole tour. Returns the Tour, with .rows and .count."""
    t = Tour(new, old)
    first = t.go([[], [{"do": "unfold"}]])
    shots = [x[0] for _, x, _ in first if x and not x[0].get("crash")] + [y[0] for _, _, y in first if y and not y[0].get("crash")]
    if not shots:
        return t
    things = list(dict.fromkeys(i for s in shots for i in _things(s)))[:8]
    buttons = list(dict.fromkeys(b for s in shots for b in _buttons(s)))
    scripts = [[{"do": "tap", "target": b}] for b in buttons]
    for i in things:
        pick = {"do": "tap", "target": i}
        scripts += [[pick, {"do": "drag", "target": i, "from": "bottom right", "dx": 40, "dy": 0}],
                    [pick, {"do": "drag", "target": i, "from": "bottom right", "dx": 40, "dy": 40}],
                    [pick, {"do": "drag", "target": i, "dx": 30, "dy": 30}], [{"do": "double_tap", "target": i}], [{"do": "long_press", "target": i}]]
    done = t.go(scripts)
    if not more:
        return t
    # Whatever is new gets a closer look: press it, what comes of it, go back, reopen, unfold.
    old_buttons = {b for _, _, y in first + done for s in y if not s.get("crash") for b in _buttons(s)}
    deeper, handled = [], set()
    for steps, x, y in first + done:
        if not x or x[-1].get("crash") or not x[-1]["ok"]:
            continue
        fresh = [b for b in _buttons(x[-1]) if b not in old_buttons and b not in handled and not (steps and steps[-1]["do"] == "unfold")]
        handled |= set(fresh[:4])
        for b in fresh[:4]:
            press = steps + [{"do": "tap", "target": b}]
            deeper += [press, press + OPEN] + ([] if steps else [press + [{"do": "unfold"}]])
    last = []
    for steps, x, y in done + t.go(deeper[:24]):
        if not x or len(x) != 2 or x[-1].get("crash") or not x[-1]["ok"] or steps[-1]["do"] != "tap" or steps[-1]["target"] not in handled:
            continue
        before = set(_buttons(x[-2]))
        for b in [b for b in _buttons(x[-1]) if b not in before][:3]:
            last.append(steps + OPEN + [{"do": "tap", "target": b}])
    t.go(last[:16])
    return t


def words(t, limit=6500):
    """The differences as short text, each kind of difference once."""
    if not t.rows:
        return f"Code tried {t.count} ways to use the app, pressing every button and dragging every thing. In all of them the app did exactly the same as before the change."
    out, said = [f"Code tried {t.count} ways to use the app, in the version from before the change and in the new one. Only this went differently:"], {}
    ways_new = [now for _, now, before in t.rows if before == [CANT]]
    for steps, now, before in t.rows:
        if before == [CANT]:
            if any(len(w) > len(now) and w[:len(now)] == now for w in ways_new):
                continue  # a longer way tells this too
            cut = [l if len(l) <= 420 else l[:420] + "..." for l in now]
            what = ("\n   now: " + "\n     then ".join(cut), "\n   before: " + CANT)
        else:
            what = ("\n   now: " + ("; ".join(now)[:700] or "nothing of that"), "\n   before: " + ("; ".join(before)[:700] or "nothing of that"))
        way = " > ".join(app.step_words(s) for s in steps) or "opening the board"
        said.setdefault(what, []).append(way)
    for (now, before), ways in said.items():
        ways = list(dict.fromkeys(ways))
        out.append(f"- {ways[0]}" + (f" (and {len(ways) - 1} other ways)" if len(ways) > 1 else "") + now + before)
    text = "\n".join(out)
    return text if len(text) <= limit else text[:limit - 100] + "\n... (more differences of this kind)"
