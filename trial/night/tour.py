"""Plain code that tries the whole app, as it was and as it is now, and tells only what went differently.
No model needed: it presses every button, picks and drags every thing, folds, unfolds and reopens, in both versions."""
import base64
import collections
import pathlib
import re
import zlib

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


_before = {}  # what each way did in the old app, by its exact code


WRAPS = "Words that don't fit on one line go on to the next one, so a narrower text gets more lines and a wider one fewer. That is how text works and no mistake."

NO_AI = "The test phone has no AI model on it: whatever the app's own AI would write or choose never comes there, in both apps. That alone is no mistake, the rest has to be right."

WITH_AI = "The app's own AI is played by a stand-in here: it answers at once, each time with other made-up names, like \"Garden plans\" or \"Trip notes\". What counts is when it gets asked and where its answer goes, not the words."


def _limits(work):
    """What this way of trying an app can't show, said out loud when it matters for this app."""
    text = "\n".join(f.read_text(errors="ignore") for f in pathlib.Path(work).glob("app/build.gradle*"))
    if app.AI:
        return WITH_AI
    return NO_AI if re.search(r"litertlm|tasks-genai|mlkit:genai|aicore|generativeai", text) else ""


class Tour:
    """Runs the same steps in both versions and keeps where they part."""

    def __init__(self, new, old):
        self.was, self.limits = app.source(old), _limits(new)
        self.new, self.old, self.seen, self.rows, self.count, self.raw = new, old, set(), [], 0, []

    def go(self, scripts):
        """Returns [(steps, new shots, old shots)] and notes every difference. Raises ValueError when the new app does not build."""
        scripts = [s for s in scripts if repr(s) not in self.seen]
        self.seen |= {repr(s) for s in scripts}
        if not scripts:
            return []
        a, wrong = app.play(self.new, scripts, timeout=900)
        if wrong:
            raise ValueError(wrong)
        # The old app never changes during a job, so each way is tried in it only once.
        todo = [s for s in scripts if (self.was, repr(s)) not in _before]
        if todo:
            b, wrong = app.play(self.old, todo, timeout=900)
            if not wrong:
                _before.update({(self.was, repr(s)): y for s, y in zip(todo, b)})
        self.count += len(scripts)
        out = [(s, x, _before.get((self.was, repr(s)), [])) for s, x in zip(scripts, a)]
        self.raw += out
        for steps, x, y in out:
            self.rows += differences(steps, x, y)
        return out


class Walk(Tour):
    """The tour of one app alone, as it is before the change, with the lines of its code that ran at each touch."""

    def go(self, scripts):
        scripts = [s for s in scripts if repr(s) not in self.seen]
        self.seen |= {repr(s) for s in scripts}
        if not scripts:
            return []
        got, wrong = app.play(self.old, scripts, timeout=1200, trace=True)
        if wrong and not got:
            raise ValueError(wrong)
        _before.update({(self.was, repr(s)): y for s, y in zip(scripts, got)})
        self.count += len(got)
        out = [(s, y, y) for s, y in zip(scripts, got)]
        self.raw += out
        return out


def _drawn(old, new):
    """What is drawn differently in the two apps after the same steps: (lines for the new app, lines for the old app)."""
    now, before = [], []
    for l in app.drawn_changes(old, new):
        if l.startswith("a box is drawn "):
            now.append(l), before.append("no box " + l[15:])
        elif l.startswith("no box any more "):
            now.append("no box " + l[16:]), before.append("a box is drawn " + l[16:])
        elif m := re.fullmatch(r"the box (.+) is (.+) now, it was (.+)", l):
            now.append(f"a box is drawn {m[1]} ({m[2]})"), before.append(f"a box is drawn {m[1]} ({m[3]})")
        else:
            now.append(l.replace(", now ", ", here "))
    return now, before


def _boxes_in(lines):
    return {b for l in lines if l.startswith("The drawing") for b in re.findall(r"a box is drawn (around [^;]+)", l)}


def differences(steps, new, old):
    """[(steps up to there, what it does now, what it did before)] for every step that goes differently.
    The drawing is compared between the two apps after the same steps, and each difference in it is told once in a way."""
    if not new or not old:
        return []
    if any('called "Sample Board"' in k[0]["note"] for k in (new, old) if k[0].get("crash")):
        return []  # the test phone was too slow to show the list of boards, that says nothing about the app
    if new[0].get("crash") or old[0].get("crash"):
        return [] if old[0].get("crash") else [([], [new[0]["note"]], ["It opened."])]
    rows, told = [], set()

    def compare(i, x, y):
        now, before = _drawn(old[i], new[i])
        if set(app._plain(now + before)) <= told:
            now, before = [], []
        told.update(app._plain(now + before))
        # What both draw is worth saying next to what only one of them draws.
        common = _boxes_in(x) & _boxes_in(y)
        if i and any("box" in l for l in now + before):  # also what they drew at an earlier step and still do
            still = lambda k: {l.removeprefix("a box is drawn ") for l in app.drawn_changes(k[0], k[i]) if l.startswith("a box is drawn ")}
            common |= still(new) & still(old)
        common -= {l[l.index("around"):] for l in now + before if "box" in l}
        x, y = ([l for l in k if not l.startswith("The drawing")] for k in (x, y))
        same = app.alike(x, y)
        if same and not now and not before:
            return
        xs, ys = app._plain(x), app._plain(y)
        both = ["Drawn in both: a box " + ", a box ".join(sorted(common))] if common and now else []
        rows.append((steps[:i], ([] if same else [l.strip() for l, p in zip(x, xs) if p not in ys]) + ["The drawing: " + "; ".join(now)] * bool(now) + both,
                     ([] if same else [l.strip() for l, p in zip(y, ys) if p not in xs]) + ["The drawing: " + "; ".join(before)] * bool(before) + both))

    compare(0, app._start(new[0]), app._start(old[0]))
    for i in range(1, len(new)):
        if new[i]["ok"] and (i >= len(old) or not old[i]["ok"]):
            # The old app can't go this way at all: tell the whole way in the new one.
            rows.append((steps[:i - 1], _way(steps, new, i), [CANT]))
            break
        if i >= len(old):
            break
        compare(i, app._step(new[i - 1], new[i]), app._step(old[i - 1], old[i]))
        if not new[i]["ok"]:
            break
    return rows


STAYS = "it stays like that, so it was remembered"


def _look(shot, sizes=False):
    """What is on the screen, without where."""
    return sorted(PLACE.sub("", app._line(n)) + (f" {n['w']}x{n['h']}" if sizes else "") for n in shot["screen"])


def _way(steps, new, i):
    """The rest of a way that only the new app can go, one line for each step, with what counts said plainly:
    does it stay like that, and does it come back."""
    way, j, first = [], i, app.step_words(steps[i - 1])
    back = f"everything is back as it was before {first}"
    while j < len(new):
        s, was, now = steps[j - 1], new[j - 1], new[j]
        if s["do"] == "reopen" and j + 1 < len(new) and new[j + 1]["ok"]:
            now, j = new[j + 1], j + 1  # closing the app and opening the same board again are one thing
            said = "closing the app and opening this board again"
        else:
            said = {"unfold": "opening the phone to its big screen", "fold": "closing the phone to its small screen"}.get(s["do"]) or app.step_words(s)
        if not now["ok"]:
            if len(way) > 1 and "NOT" in way[-1]:
                break  # the way ended there already
            way.append(f"{said}: " + " | ".join(app._step(was, now)))
            break
        exact = s["do"] not in ("unfold", "fold")  # another screen gives everything another size
        same = _look(now, exact) == (_look(new[i - 1], exact))
        if s["do"] in ("reopen", "unfold", "fold"):
            if _look(was, exact) == _look(now, exact):
                got = STAYS if s["do"] == "reopen" else "it stays like that"
            elif way and same:
                got = f"it does NOT stay like that, {back}"
            elif s["do"] == "reopen":
                got = "it does NOT stay like that: " + " | ".join(app._step({**was, "picture": ""}, now))
            else:
                got = _names(was, now)
        elif way and same:
            if s == steps[i - 1] and s["do"] == "tap":
                got = f'the second tap works as the way back, all looks as it did before the first tap. But the button reads "{s["target"]}" before both taps'
            else:
                got = f"this works as the way back, it undoes {first}"
        else:
            got = app._step(was, now)
            got = " | ".join([l for l in got if not l.startswith("moved: ")] or got)
            hid = _hidden_by(was, now)[1] if s["do"] == "tap" and not any(n.get("over") for n in now["screen"]) else []
            if hid:
                size = max((k for _, k in hid), key=lambda k: k[4])
                got += f" | Something new, {size[2] - size[0]} by {size[3] - size[1]} big, about {size[4]}% of the screen, lies over {', '.join(n for n, _ in hid)} now. He can't see or tap that any more"
        if not (way and (way[-1].endswith(back) or "as the way back" in way[-1]) and got in (STAYS, "it stays like that")):  # nothing new after all is back
            way.append(f"{said}: {got}")
        j += 1
    return way


def _names(was, now):
    a, b = {_name(n) for n in was["screen"]}, {_name(n) for n in now["screen"]}
    return "; ".join(["new: " + ", ".join(f'"{n}"' for n in sorted(b - a))] * bool(b - a) + ["no longer there: " + ", ".join(f'"{n}"' for n in sorted(a - b))] * bool(a - b)) or "it stays like that"


def run(new, old, more=True, t=None, only=None):
    """The whole tour. Returns the Tour, with .rows and .count. only: just these ways, what gets another size there, and what is new."""
    t = t or Tour(new, old)
    first = t.go([[], [{"do": "unfold"}]])
    shots = [x[-1] for _, x, _ in first if x and not x[-1].get("crash")] + [y[-1] for _, _, y in first if y and not y[-1].get("crash")]
    if not shots:
        return t
    things = list(dict.fromkeys(i for s in shots for i in _things(s)))[:8]
    buttons = list(dict.fromkeys(b for s in shots for b in _buttons(s)))
    scripts = [[{"do": "tap", "target": b}] for b in buttons]
    for i in things:
        pick = {"do": "tap", "target": i}
        scripts += [[pick, {"do": "drag", "target": i, "from": "bottom right", "dx": 40, "dy": 0}],
                    [pick, {"do": "drag", "target": i, "from": "bottom right", "dx": -30, "dy": 0}],
                    [pick, {"do": "drag", "target": i, "from": "bottom right", "dx": 40, "dy": 40}],
                    [pick, {"do": "drag", "target": i, "dx": 30, "dy": 30}], [{"do": "double_tap", "target": i}], [{"do": "long_press", "target": i}]]
    done = t.go(scripts if only is None else only)
    if not more:
        return t
    # A thing whose size works differently now: also made very wide on the big screen, and very narrow, each with a small step after it.
    pulled = list(dict.fromkeys(steps[1]["target"] for steps, now, before in t.rows
                                if len(steps) == 2 and steps[1]["do"] == "drag" and steps[1].get("from") == "bottom right" and any(re.search(r"\[" + re.escape(str(steps[1]["target"])) + r"\]\.(w|h|fontSize)\b", l) for l in now + before)))
    pull = lambda i, dx: {"do": "drag", "target": i, "from": "bottom right", "dx": dx, "dy": 0}
    for i in pulled[:2]:
        t.go([[{"do": "unfold"}, {"do": "tap", "target": i}, pull(i, 200), pull(i, 40)], [{"do": "tap", "target": i}, pull(i, -110), pull(i, -40)]])
    if only is None:
        done += _panels_and_boxes(t, shots, things, first, done)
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
        again = [steps[-1]["target"]] if steps[-1]["target"] in _buttons(x[-1]) and (_look(x[-2], True) != _look(x[-1], True) or app.saved_changes(x[-2], x[-1])) else []
        for b in ([b for b in _buttons(x[-1]) if b not in before] + again)[:3]:
            last.append(steps + OPEN + [{"do": "tap", "target": b}])
    t.go(last[:16])
    return t


def _panels_and_boxes(t, shots, things, first, done):
    """Every button that comes up for a picked thing, and every box to write in."""
    more = []
    # What can be done with a picked thing: every button that comes up for it, and then a tap on another thing.
    known, panel = {b for s in shots for b in _buttons(s)}, []
    kinds = {}
    for i in things:
        kinds.setdefault(re.sub(r"\d+", "", i), i)
    for i in kinds.values():
        x = next((x for steps, x, _ in done if x and len(steps) == 2 and steps[0] == {"do": "tap", "target": i} and steps[1].get("dy") == 0), None)
        other = next((k for k in reversed(things) if k != i), None)
        for b in [b for b in (_buttons(x[1]) if x and len(x) > 1 else []) if b not in known][:12]:
            known.add(b)
            panel.append([{"do": "tap", "target": i}, {"do": "tap", "target": b}] + ([{"do": "tap", "target": other}] if other else []))
    more += t.go(panel[:24])
    # Every box to write in: cleared, and filled in, and then confirmed.
    typed, fields = [], set()
    for steps, x, y in first + done + more:
        for shots in (x, y):
            for k in range(1, len(shots or [])):
                now = shots[k]
                if now.get("crash") or not now["ok"]:
                    break
                had = {_name(n) for n in shots[k - 1]["screen"] if n["kind"] == "input"}
                for n in now["screen"]:
                    key = (_name(n) or n.get("value", ""), n.get("over", False))
                    if n["kind"] != "input" or _name(n) in had or key in fields or (n.get("value") or "").strip("%").isdigit():
                        continue
                    fields.add(key)
                    # A window has a button to confirm: the last one that isn't for leaving it. Elsewhere a tap on the board does it.
                    sure = [b for b in (_name(m) for m in now["screen"] if m["kind"] == "button" and m.get("over")) if b and not re.search(r"cancel|close|dismiss|back", b, re.I)] if n.get("over") else []
                    end = {"do": "tap", "target": sure[-1]} if sure else {"do": "tap", "target": things[-1]} if things else {"do": "back"}
                    typed += [steps[:k] + [{"do": "type", "target": key[0], "text": w}, end] for w in ("", "Quite another name")]
    return more + t.go(typed[:16])


def _items(lines):
    """Saved values one by one, everything else as it is."""
    out = []
    for l in lines:
        if l.startswith("Saved on the phone: "):
            out += ["saved " + re.sub(r"^[\w.-]+: ", "", i) for i in l[20:].split("; ")]
        elif l.startswith("No longer there: "):
            out += [f'gone: "{n}"' for n in re.findall(r'"([^"]*)"', l)]
        elif not l.startswith("On the board now: "):
            out.append(l)
    return out


def _sizes(lines):
    """Width, height and place of one thing as one fact: "size of p1: 90x60 -> 130x87, same proportions"."""
    got, rest = {}, []
    for l in lines:
        m = re.match(r"saved items\[([^\]]+)\]\.([wh]|x|y): (-?[\d.]+) -> (-?[\d.]+)$", l)
        if m:
            got.setdefault(m.group(1), {})[m.group(2)] = (float(m.group(3)), float(m.group(4)))
        else:
            rest.append(l)
    def turned(k, pair):
        up, down = ("wider", "narrower") if k == "w" else ("taller", "less tall")
        return f"{up if pair[1] > pair[0] else down} ({pair[0]:g} -> {pair[1]:.0f})"

    out = []
    for i, g in got.items():
        sides = [turned(k, g[k]) for k in "wh" if k in g and round(g[k][0]) != round(g[k][1])]
        if sides:
            same = "w" in g and "h" in g and g["w"][0] and g["h"][0] and abs(g["w"][1] / g["w"][0] - g["h"][1] / g["h"][0]) < 0.08 * max(g["w"][1] / g["w"][0], g["h"][1] / g["h"][0])
            out.append(f"saved size of {i}: it gets " + " and ".join(sides) + (", same proportions" if same else ", proportions changed"))
        elif "x" in g or "y" in g:
            out.append(f"saved place of {i}: moved by {', '.join(f'{b - a:.0f} {n}' for (a, b), n in ((g.get('x', (0, 0)), 'across'), (g.get('y', (0, 0)), 'down')) if round(b - a))}")
    return out + rest


def _pair(now, before):
    """The two sides with only what tells them apart, in the same order of facts."""
    a, b = _sizes(_items(now)), _sizes(_items(before))
    if not any(l.endswith("same proportions") for l in a + b):
        a, b = ([l.removesuffix(", proportions changed") for l in k] for k in (a, b))
    both = [l for l in a if l in b]
    a, b = [l for l in a if l not in both], [l for l in b if l not in both]
    shifted = any(re.match(r"saved (size|width|height|place) of|saved \S*\.(x|y|w|h|zoom|centerX|centerY|fontSize)\b", l) for l in a + b)
    if shifted or any(l.startswith("saved ") for l in a + b):  # numbers say more than a rough report of the drawing
        a, b = ([l for l in k if not l.startswith("The drawing") or "box" in l and not shifted] for k in (a, b))
    for x, y in ((a, b), (b, a)):
        for l in x:
            m = re.match(r"saved (.+?): (.+) -> ", l)
            if m and not any(k.startswith(f"saved {m.group(1)}") for k in y):
                y.append(f"{m.group(1)} stays " + ("the same" if m.group(2).startswith("it gets") else m.group(2)))
    return _lines(a), _lines(b), [l for l in both if l.startswith(("saved ", "Drawn in both"))]


def _boxes_said(a, b, both):
    """Which boxes each app draws, instead of what one has more than the other: that is read right far more often."""
    common = [x for l in both if l.startswith("Drawn in both: ") for x in l.removeprefix("Drawn in both: ").removeprefix("a box ").split(", a box ")]
    sides = []
    for k in (a, b):
        drawn = [l for l in k if l.startswith("The drawing: ")]
        bits = [x for l in drawn for x in l.removeprefix("The drawing: ").split("; ")]
        if not bits or any(not x.startswith(("a box is drawn ", "no box ")) for x in bits):
            return a, b, both
        here = [x.removeprefix("a box is drawn ") for x in bits if x.startswith("a box is drawn ")]
        here = list(dict.fromkeys(here + common))
        sides.append([l for l in k if l not in drawn] + ["it draws " + (f"only one box, {here[0]}" if len(here) == 1 else f"{len(here)} boxes: " + "; ".join(here) if here else "no box around anything")])
    return sides[0], sides[1], [l for l in both if not l.startswith("Drawn in both: ")]


def _lines(side):
    """A text that wraps gets the height its lines need. Said out loud, or that height looks like a mistake."""
    fonts = {m.group(1): float(m.group(2)) for l in side for m in [re.match(r"(?:saved )?items\[([^\]]+)\]\.fontSize(?:: [\d.]+ ->| stays) ([\d.]+)$", l)] if m}
    out = []
    for l in side:
        m = re.match(r"saved size of ([^:]+): .*\bt(?:aller|all) \([\d.]+ -> (\d+)\)", l)
        if m and fonts.get(m.group(1)):
            n = int(m.group(2)) / (1.18 * fonts[m.group(1)])
            if round(n) and abs(n - round(n)) < (0.08 if n < 3 else 0.45):  # many lines round off differently
                lines = "one line" if round(n) == 1 else f"{round(n)} lines"
                l = re.sub(r"(?: and)? (?:taller|less tall) \([\d.]+ -> \d+\)", "", l) + f", as tall as its words need ({lines})"
                l = l.replace("it gets, as", "it gets as")
        m = re.match(r"saved items\[([^\]]+)\]\.(?:fontSize|textSize): ([\d.]+) -> ([\d.]+)$", l)
        if m:
            l = f"the letters of {m.group(1)} get {'bigger' if float(m.group(3)) > float(m.group(2)) else 'smaller'} ({m.group(2)} -> {m.group(3)})"
        l = re.sub(r"^items\[([^\]]+)\]\.(?:fontSize|textSize) stays ([\d.]+)$", r"the letters of \1 stay the same size (\2)", l)
        out.append(l)
    return out


PLACE = re.compile(r" at -?\d+,-?\d+ \(\d+x\d+\)")
ENTRY = re.compile(r'^(?:\+ |moved: )?\[(?:button|text|input)\] |^gone: ')


def _short(a, b, known):
    """Without what is only a little further along or was told before. known: names that one side has more, moved ones."""
    p, q = [PLACE.sub("", l) for l in a], [PLACE.sub("", l) for l in b]
    moved = [l for l in p if l in q and ENTRY.search(l)]
    a, b = [l for l in p if l not in moved], [l for l in q if l not in moved]
    out = []
    for side, k in (("new", a), ("old", b)):
        keep = []
        for l in k:
            key = (side, ENTRY.sub("", l))
            if ENTRY.search(l) and key in known and not l.startswith("[input]"):
                continue
            keep.append(l)
        out.append(keep)
    news = [ENTRY.sub("", m) for m in moved if ("moved", ENTRY.sub("", m)) not in known]
    known.update(("moved", n) for n in news)
    return out[0], out[1], news


def _board_line(t):
    """What lies on the board at the start."""
    return next((l for l in (app.about(k[0]) for _, x, y in getattr(t, "raw", []) for k in (y, x) if k and not k[0].get("crash")) if l), "")


def _apart(a, b):
    """Where the picture of the same moment differs in two shots: a list of areas (left, top, right, bottom), and how much of each spot."""
    if not a.get("picture") or not b.get("picture") or a["width"] != b["width"]:
        return [], set()
    w, h = b["width"], b["height"]
    x, y = zlib.decompress(base64.b64decode(a["picture"])), zlib.decompress(base64.b64decode(b["picture"]))
    cells = {}
    for py in range(0, h, 2):
        row = py * w * 3
        if x[row:row + w * 3] == y[row:row + w * 3]:
            continue
        for px in range(0, w, 2):
            j = row + px * 3
            if abs(x[j] - y[j]) + abs(x[j + 1] - y[j + 1]) + abs(x[j + 2] - y[j + 2]) > 40:
                cells[(px // 8, py // 8)] = cells.get((px // 8, py // 8), 0) + 1
    left, areas = {c for c, n in cells.items() if n >= 2}, []
    while left:
        todo, got = [left.pop()], []
        while todo:
            cx, cy = todo.pop()
            got.append((cx, cy))
            for near in [(cx + dx, cy + dy) for dx in (-2, -1, 0, 1, 2) for dy in (-2, -1, 0, 1, 2)]:
                if near in left:
                    left.remove(near)
                    todo.append(near)
        if len(got) >= 6:
            areas.append((min(c[0] for c in got) * 8, min(c[1] for c in got) * 8, max(c[0] for c in got) * 8 + 8, max(c[1] for c in got) * 8 + 8))
    return areas, {c for c, n in cells.items() if n >= 6}


def _pixels(shot):
    data, w, h = zlib.decompress(base64.b64decode(shot["picture"])), shot["width"], shot["height"]
    return lambda x, y: data[(y * w + x) * 3:(y * w + x) * 3 + 3]


def _under(shot, get, rect):
    """The color of the surface that lies over this spot, when the spot and what is around it are one plain color."""
    w, h, (_, l, u, r, d) = shot["width"], shot["height"], rect
    l, u, r, d = int(l), int(u), int(r), int(d)
    seen = collections.Counter(get(x, y) for y in range(max(0, u + 2), min(h, d - 1), 4) for x in range(max(0, l + 2), min(w, r - 1), 4))
    ring = collections.Counter(get(x, y) for y in range(max(0, u - 9), min(h, d + 10), 3) for x in range(max(0, l - 9), min(w, r + 10), 3) if not (l - 6 < x < r + 6 and u - 6 < y < d + 6))
    if sum(seen.values()) < 12 or sum(ring.values()) < 12:
        return None
    (c, n), (k, m) = seen.most_common(1)[0], ring.most_common(1)[0]
    return c if c == k and n > 0.8 * sum(seen.values()) and m > 0.6 * sum(ring.values()) else None


def _hidden_by(before, after):
    """The things on the board that something new lies on: [(id, area of the new thing)], and all areas that look different."""
    if not before.get("picture") or not after.get("picture") or before["width"] != after["width"]:
        return [], []
    areas, hid, a, b = _apart(before, after)[0], [], _pixels(before), _pixels(after)
    was, w, h = {r[0]: r for r in app._rects(before)}, after["width"], after["height"]
    for r in app._rects(after):
        color = _under(after, b, r) if was.get(r[0]) == r and not _under(before, a, r) else None
        if color:
            # How far that surface goes, from the middle of the thing.
            todo, got = [(int((r[1] + r[3]) / 2) // 6, int((r[2] + r[4]) / 2) // 6)], set()
            while todo:
                x, y = todo.pop()
                if (x, y) in got or not (0 <= x * 6 < w and 0 <= y * 6 < h) or b(x * 6, y * 6) != color:
                    continue
                got.add((x, y))
                todo += [(x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1)]
            if got:
                hid.append((r[0], (min(g[0] for g in got) * 6, min(g[1] for g in got) * 6, max(g[0] for g in got) * 6 + 6, max(g[1] for g in got) * 6 + 6, round(100 * len(got) * 36 / (w * h)))))
    return areas, hid


def _covered(t):
    """For the board as it opens, on the small and on the big screen: the areas that look different, and the things that something new lies on."""
    out = {}
    for steps, new, old in getattr(t, "raw", []):
        if steps and steps != [{"do": "unfold"}] or not new or not old or new[-1].get("crash") or old[-1].get("crash") or len(new) != len(old):
            continue
        out["big" if steps else "small"] = _hidden_by(old[-1], new[-1])
    return out


def _only_new(t):
    """The rows without what only follows from something that is there from the start: it is told once, at the top."""
    look = _covered(t)
    if not any(areas for areas, _ in look.values()):
        return t.rows, []
    rows, top = [], []
    for steps, now, before in t.rows:
        areas, hid = look.get("big" if any(s["do"] == "unfold" for s in steps) else "small", ([], []))
        names = {n for n, _ in hid}
        touched = [s.get("target") for s in steps if str(s.get("target"))[:6] in names]
        if touched and before != [CANT]:
            continue

        def keep(lines):
            out = []
            for l in lines:
                if l.startswith("The drawing: "):
                    bits = [b for b in l.removeprefix("The drawing: ").split("; ") if not hid and not _within(b, areas)]
                    if not bits:
                        continue
                    l = "The drawing: " + "; ".join(bits)
                out.append(l)
            return out if any(not l.startswith("Drawn in both") for l in out) else []

        a, b = (now, before) if before == [CANT] else (keep(now), keep(before))
        if a or b:
            rows.append((steps, a, b))
    for size, (areas, hid) in look.items():
        for name, (l, u, r, d, much) in hid:
            top.append(f"opening the board{' on the big screen' if size == 'big' else ''}\n   OLD app: {name} is in plain view\n   NEW app: something new lies over {name}. It takes up {r - l} by {d - u}, about {much}% of the screen. "
                       f"He can't see {name} there any more, and he can't tap or drag it")
    return rows, top


def _cut(t):
    """New words that don't fit in their place: he reads only a piece of them."""
    known, out = set(), {}
    for _, _, old in getattr(t, "raw", []):
        known |= {c["text"] for s in old for c in s.get("cut") or []}
    for steps, new, _ in getattr(t, "raw", []):
        for i, s in enumerate(new):
            for c in s.get("cut") or []:
                if c["text"] not in known:
                    way = steps[:i]
                    if c["text"] not in out or len(way) < len(out[c["text"]][0]):
                        out[c["text"]] = (way, c["seen"])
    return [f"{' > '.join(app.step_words(s) for s in way) or 'opening the board'}\n   NEW app: the words \"{text}\" don't fit in their place. " + (f"They break apart into \"{seen}\"" if " / " in seen else f"He only reads \"{seen}\", the rest is cut off")
            for text, (way, seen) in list(out.items())[:4]]


def _jump(steps, lines):
    """A size that runs far past the finger is a mistake no small model should have to spot in a number."""
    far = max([abs(s.get("dx") or 0) for s in steps if s.get("do") == "drag"] + [abs(s.get("dy") or 0) for s in steps if s.get("do") == "drag"], default=0)
    if not far:
        return lines
    say = lambda m: m.group(0) + (f", far too much: the finger moved only {far}. A drag comes as many small moves, and the code runs again at each one with the thing as big as it is by then. So a size worked out from the finger is right, and a size multiplied with the last one grows each time" if abs(float(m.group(2)) - float(m.group(1))) > 5 * far + 40 else "")
    return [re.sub(r"\((-?[\d.]+) -> (-?[\d.]+)\)", say, l) if " gets " in l else l for l in lines]


def _within(bit, areas):
    if areas and bit.startswith("many things moved"):
        return True
    m = re.search(r" from (\d+),(\d+) to (\d+),(\d+)", bit)
    if not m:
        return False
    l, u, r, d = map(int, m.groups())
    return any(a[0] - 12 <= l and a[1] - 12 <= u and r <= a[2] + 12 and d <= a[3] + 12 for a in areas)


def words(t, limit=6500):
    """The differences as short text, each kind of difference once."""
    t_rows, top = _only_new(t)
    top += _cut(t)
    if not t_rows and not top:
        return f"Code tried {t.count} ways to use the app, pressing every button and dragging every thing. In all of them the app did exactly the same as before the change."
    out, said = [f"Code tried {t.count} ways to use the app, each one in the OLD app (before the change) and in the NEW app (after the change). Everything went the same except the differences below." + "\n" * bool(_board_line(t)) + _board_line(t) + "\n" * bool(getattr(t, "limits", "")) + getattr(t, "limits", "")], {}
    known, ways_new = set(), {}
    for steps, now, before in t_rows:
        if before == [CANT]:
            now = [PLACE.sub("", l) for l in now]
            tails = ways_new.setdefault((repr(steps), now[0]), [])
            tail = "; then ".join(l if len(l) <= 420 else l[:420] + "..." for l in now[1:])
            if tail and tail not in tails:
                tails.append(tail)
    pressed = {re.sub(r'^\w+ \(target="(.*?)"\): .*', r"\1", first, flags=re.S) for _, first in ways_new}
    for steps, now, before in t_rows:
        if before == [CANT]:
            first = PLACE.sub("", now[0])
            tails = ways_new.pop((repr(steps), first), None)
            if tails is None:
                continue
            # One line for each thing that can follow. A longer way is only told when its end says something new.
            told = [k for k in tails if "; then " not in k]
            for k in tails:
                bits = k.split("; then ")
                if len(bits) > 1:
                    told += [b for b in bits[:1] if b not in told]
                    if any(b not in told for b in bits[1:]):
                        told.append(k)
            tails = sorted(dict.fromkeys(told), key=lambda k: (not k.startswith("closing the app"), not k.startswith("opening the phone")))
            name = re.match(r'\w+ \(target="(.*?)"\): ', first)
            what = "\n   OLD app: " + (f'there is no "{name.group(1)}"' if name else CANT) + "\n   NEW app: " + first + "".join("\n     - after that, " + k for k in tails)
        else:
            a, b, both = _pair(now, before)
            a = _jump(steps, a)
            a, b, moved = _short(a, b, known)
            idle = [bool(k) and all(l.startswith("No buttons or words changed") or re.search(r" stays \S+$", l) for l in k) for k in (a, b)]
            if idle == [True, False] and b:
                a = ["nothing happens here any more"]
            elif idle == [False, True] and a:
                b = ["nothing happened here"]
            if not steps:  # what is always there more or less is told once, not again on every way
                known.update((side, ENTRY.sub("", l)) for side, k in (("new", a), ("old", b)) for l in k if ENTRY.search(l))
            if not steps and not b and a and all(ENTRY.search(l) and any(f'"{k}"' in l for k in pressed) for l in a):
                continue  # a new button, and what it does is told below
            if not a and not b:
                if not moved or steps:
                    continue
                a = ["moved or resized: " + ", ".join(moved)[:200]]
            a, b, both = _boxes_said(a, b, both)
            what = "\n   OLD app: " + ("; ".join(b)[:600] or "nothing of what the new app did") + "\n   NEW app: " + ("; ".join(a)[:600] or "nothing of what the old app did")
            if both:
                what += "\n   in both: " + "; ".join(l.removeprefix("Drawn in both: ") for l in both)[:300]
        said.setdefault(what, []).append(" > ".join(app.step_words(s) for s in steps) or "opening the board")
    out += [f"{n}. {l}" for n, l in enumerate(top, 1)]
    for n, (what, ways) in enumerate(said.items(), len(top)):
        ways = list(dict.fromkeys(ways))
        out.append(f"{n + 1}. {ways[0]}" + (f" (and {len(ways) - 1} other ways)" if len(ways) > 1 else "") + what)
    if any("as tall as its words need" in l for l in out):
        out[0] += "\n" + WRAPS
    text = "\n".join(out)
    return text if len(text) <= limit else text[:limit - 100] + "\n... (more differences of this kind)"
