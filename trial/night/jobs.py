"""A job that somebody else planned for Sema: the wish, small steps, and tests that were written before the work starts.

The tests are not code. Each one says what to do in the app and what has to be true then, and plain code uses the app and looks.
So anybody can write them, Sema can run them and can't change them, and what fails is told in plain words."""
import json
import pathlib
import re

from . import app, tour

DOES = {"tap", "double_tap", "long_press", "drag", "type", "scroll", "back", "reopen", "fold", "unfold", "wait"}
SAYS = {"see", "gone", "saved", "box_around", "no_box_around", "like_before"}


def problems(job):
    """What is wrong with the job itself, before anybody works on it."""
    out = []
    for key in ("wish", "steps", "tests"):
        if not job.get(key):
            out.append(f"The job has no {key}.")
    for i, s in enumerate(job.get("steps") or [], 1):
        for key in ("goal", "file", "lines"):
            if not s.get(key):
                out.append(f"Step {i} has no {key}.")
        if s.get("lines") and not re.fullmatch(r"\d+(-\d+)?(, ?\d+(-\d+)?)*", str(s["lines"])):
            out.append(f"Step {i}: lines should read like 120-148, 163.")
    for i, t in enumerate(job.get("tests") or [], 1):
        for s in t.get("do") or []:
            if s.get("do") not in DOES:
                out.append(f"Test {i}: there is no {s.get('do')!r}. There is {', '.join(sorted(DOES))}.")
        if not t.get("then"):
            out.append(f"Test {i} says nothing about what should be true.")
        for e in t.get("then") or []:
            if len(SAYS & set(e)) != 1:
                out.append(f"Test {i}: every line of then needs exactly one of {', '.join(sorted(SAYS))}.")
    return out


def _find(shot, label):
    """The things on the screen with that label or those words. "Fold map" also finds "Fold map, tap to hide it"."""
    want = label.lower().strip()
    names = lambda n: [str(n.get(k) or "").lower().strip() for k in ("desc", "text", "value")]
    whole = [n for n in shot.get("screen", []) if want in names(n)]
    words = re.compile(r"(?<!\w)" + re.escape(want) + r"(?!\w)")  # "Fold map" isn't in "Unfold map"
    return whole or [n for n in shot.get("screen", []) if any(words.search(x) for x in names(n))]


def _ways(test):
    """The steps of a test. Closing the app also opens the same board again, because the app itself starts with the list of boards."""
    out, do = [], test.get("do") or []
    for i, s in enumerate(do):
        out.append(s)
        if s.get("do") == "reopen" and (i + 1 == len(do) or do[i + 1].get("target") != "Sample Board"):
            out.append(tour.OPEN[1])
    return out


def _value(shot, name):
    """What the app saved under a name like "t1.fontSize", or the name of a setting. None when there is nothing."""
    facts = app._facts(shot)
    thing, _, field = name.rpartition(".")
    for k, v in facts.items():
        m = re.match(r".*\[([^\[\]]+)\]\.([^\[\]]+)$", k)
        if thing and m and m.group(1).startswith(thing) and m.group(2) == field:
            return v
    return next((v for k, v in facts.items() if k.split(": ", 1)[1] == name), None)


def _number(v):
    try:
        return float(v)
    except (TypeError, ValueError):
        return None


def _boxes(shots):
    """The boxes that are drawn at the end and weren't when it started. After unfolding the picture has another size, so the start is the first look of that size."""
    first = next(s for s in shots if s.get("width") == shots[-1].get("width"))
    return [l.removeprefix("a box is drawn around ") for l in app.drawn_changes(first, shots[-1]) if l.startswith("a box is drawn around ")]


def _unlike(new, old):
    """What the same steps do differently than in the old app: what they save, what they draw, and which of the old buttons and words
    come or go. Something new on the screen, or an old button that moved or shrank to make room for it, is not a difference."""
    if new[0].get("crash") or old[0].get("crash"):
        return [] if old[0].get("crash") else [new[0]["note"]]
    out = []
    saved = lambda k: [l for l in app._plain(app.saved_changes(k[0], k[-1])) if not re.fullmatch(r"[^\[\]]+ \(new\)", l)]
    x, y = saved(new), saved(old)
    if x != y:
        out.append(f"it saves {'; '.join(l for l in x if l not in y) or 'less'} and before it saved {'; '.join(l for l in y if l not in x) or 'less'}")
    now, before = tour._drawn(old[-1], new[-1])
    if set(app._plain(now)) - set(app._plain(tour._drawn(old[0], new[0])[0])):
        out.append("the drawing is different: " + "; ".join(now) + (". Before: " + "; ".join(before) if before else ""))
    words = lambda s: {n.get("desc") or n.get("text") for n in s.get("screen", [])} - {None, ""}
    known = words(old[0]) | words(old[-1])
    for word in sorted(known):
        here, there = word in words(new[-1]), word in words(old[-1])
        if here != there:
            out.append(f"{word!r} is {'on' if here else 'not on'} the screen, and before it was{'' if there else ' not'}")
    return out[:4]


def check(e, new, old):
    """One line of a test. Returns None when it holds, or what is wrong, in words he would use."""
    end, before = new[-1], new[-2] if len(new) > 1 else new[0]
    if "see" in e:
        hits = _find(end, e["see"])
        if not hits:
            near = [n.get("desc") or n.get("text") for n in end.get("screen", []) if (n.get("desc") or n.get("text")) and n.get("desc") != "Board"]
            return f"{e['see']!r} isn't on the screen. There is: {', '.join(dict.fromkeys(near[:12])) or 'nothing with a label'}"
        n = min(hits, key=lambda n: n["w"] * n["h"])
        for side, name in (("w", "wide"), ("h", "tall")):
            if e.get(f"max_{side}") is not None and n[side] > e[f"max_{side}"]:
                return f"{e['see']!r} is {n[side]} {name}, it should be {e[f'max_{side}']} at most"
            if e.get(f"min_{side}") is not None and n[side] < e[f"min_{side}"]:
                return f"{e['see']!r} is {n[side]} {name}, it should be {e[f'min_{side}']} at least"
        if n["x"] < -2 or n["y"] < -2 or n["x"] + n["w"] > end["width"] + 2 or n["y"] + n["h"] > end["height"] + 2:
            return f"{e['see']!r} sticks out of the screen"
        for other in e.get("clear_of") or []:
            for o in _find(end, other):
                if n["x"] + 2 < o["x"] + o["w"] and o["x"] + 2 < n["x"] + n["w"] and n["y"] + 2 < o["y"] + o["h"] and o["y"] + 2 < n["y"] + n["h"]:  # neighbors may share an edge
                    return f"{e['see']!r} lies over {other!r}"
        for key, field, flip in (("enabled", "disabled", True), ("selected", "selected", False)):
            if e.get(key) is not None and bool(n.get(field)) != (not e[key] if flip else e[key]):
                return f"{e['see']!r} is {'' if not e[key] else 'not '}{key}"
        return None
    if "gone" in e:
        return f"{e['gone']!r} is still there" if _find(end, e["gone"]) else None
    if "saved" in e:
        now, was, name = _value(end, e["saved"]), _value(before, e["saved"]), e["saved"]
        if "is" in e:
            same = now == e["is"] or _number(now) is not None and _number(e["is"]) is not None and abs(_number(now) - _number(e["is"])) < 0.51 or str(now).lower() == str(e["is"]).lower()
            return None if same else f"{name} is {now}, it should be {e['is']}"
        a, b = _number(was), _number(now)
        if a is None or b is None:
            return f"the app saved nothing for {name}, so it did not change"
        way = e.get("now", "the same")
        fine = {"the same": abs(a - b) < 0.51, "more": b > a + 0.5, "less": b < a - 0.5}.get(way)
        return None if fine else f"{name} went from {a:g} to {b:g}, it should be {way}" + (" as before" if way == "the same" else " than before")
    if "box_around" in e or "no_box_around" in e:
        drawn, want = _boxes(new), e.get("box_around", e.get("no_box_around"))
        want = [want] if isinstance(want, str) else want
        name = want[0] if len(want) == 1 else " and ".join(want) + " together"
        there = any(d == name or set(re.findall(r"\w+", d)) - {"and", "together"} == set(want) for d in drawn)
        if there == ("box_around" in e):
            return None
        return f"there is {'no' if not there else 'a'} box around {name}. Boxes are around: {'; '.join(drawn) or 'nothing'}"
    if "like_before" in e:
        bad = _unlike(new, old)
        return None if not bad else "this should go like in the old app, but " + "; ".join(bad)[:500]
    return "this line of the test can't be read"


def _always(text, new, shots, old):
    """Words of the old app that don't fit are only a fault when there was more room for them after the same steps. With a panel closed they may
    stand in another place and never have fitted there."""
    wide = lambda ss: [n["w"] for s in ss for n in s.get("screen") or [] if text in (n.get("text"), n.get("desc"))]
    here, there = wide(new[-1:]), wide(shots[-1:])
    if here and there:
        return min(here) >= min(there)
    return any(json.dumps(text, ensure_ascii=False) in f.read_text(errors="replace") for f in pathlib.Path(old).glob("app/src/main/**/*.kt"))


def run(job, new, old):
    """Uses both apps the way the tests say. Returns (how many hold, how many there are, what is wrong as text)."""
    tests = job["tests"]
    got, wrong = app.play(new, [_ways(t) for t in tests], timeout=900)
    if wrong and not got:
        return 0, len(tests), "It does not build: " + wrong[:1500]
    need = [i for i, t in enumerate(tests) if any("like_before" in e for e in t["then"]) or i < len(got) and got[i][-1].get("cut")]
    was = dict(zip(need, app.play(old, [_ways(tests[i]) for i in need], timeout=900)[0])) if need else {}
    out, fine = [], 0
    for i, (t, shots) in enumerate(zip(tests, got)):
        way = " > ".join(app.step_words(s) for s in t.get("do") or []) or "open the board"
        lost = next((s for s in shots if s.get("crash") or not s.get("ok", True)), None)
        bad = [lost["note"]] if lost else [w for e in t["then"] if (w := check(e, shots, was.get(i, shots)))]
        if not lost:
            bad += [f"the words {c['text']!r} don't fit, he only reads {c['seen']!r}" for c in shots[-1].get("cut") or []
                    if c["text"] not in {b["text"] for o in was.get(i) or [] for b in o.get("cut") or []} and not _always(c["text"], shots, was.get(i) or [], old)][:2]  # not his change when it was so before
        if bad:
            out.append(f"- {t.get('name') or way}\n  How: {way}\n" + "\n".join(f"  Wrong: {b}" for b in bad))
        else:
            fine += 1
    return fine, len(tests), "\n".join(out)


def _labels(shot):
    out = {}
    for n in shot.get("screen", []):
        if n.get("desc") and n["desc"] != "Board":
            out[n["desc"]] = out.get(n["desc"], 0) + 1
    return out


def closer(job, new, old):
    """When every test holds: what whoever wrote them may not have thought of. What should go like before has to do so the other way around too,
    a drag has to change something by more than a hair, and nothing that was there once is there twice. Returns what is odd as text, or ''.
    These are only signs: a version that is right by the tests stays right."""
    turned, moved, slipped = [], [], []
    for t in job["tests"]:
        drags = [s for s in t.get("do") or [] if s.get("do") == "drag"]
        if len(drags) == 1 and any("like_before" in e for e in t["then"]):
            turned.append({**t, "name": f"{t.get('name') or 'The same'} (the other way around)", "do": [{**s, "dx": -s.get("dx", 0), "dy": -s.get("dy", 0)} if s is drags[0] else s for s in t["do"]], "then": [{"like_before": True}]})
        if drags and t["do"][-1] is drags[-1] and any(e.get("now") in ("more", "less") for e in t["then"]):
            moved.append(t)
            d = drags[-1]
            dx, dy = d.get("dx", 0), d.get("dy", 0)
            if bool(dx) != bool(dy):  # no finger goes perfectly straight
                slip = {**d, "dx": dx or round(abs(dy) / 3), "dy": dy or round(abs(dx) / 3)}
                then = [e for e in t["then"] if "saved" in e and (f := e["saved"].rsplit(".", 1)[-1]) not in (("y", "h") if dx else ("x", "w"))]
                slipped.append({**t, "name": f"{t.get('name') or 'The same'} (with a finger that slips a little)", "do": t["do"][:-1] + [slip], "then": then})
    got, wrong = app.play(new, [[]] + [_ways(t) for t in turned + moved + slipped], timeout=900)
    was, _ = app.play(old, [[]] + [_ways(t) for t in turned], timeout=900)
    if wrong or len(got) != 1 + len(turned) + len(moved) + len(slipped) or len(was) != 1 + len(turned):
        return ""
    out, before, now = [], _labels(was[0][0]), _labels(got[0][0])
    twice = [k for k, n in before.items() if n == 1 and now.get(k, 0) > 1]
    if twice:
        out.append("- When the app opens\n" + "\n".join(f"  Wrong: {k!r} is on the screen {now[k]} times, and before it was there once" for k in twice[:4]))
    say = lambda t, bad: out.append(f"- {t.get('name') or 'A test'}\n  How: {' > '.join(app.step_words(s) for s in t['do'])}\n" + "\n".join(f"  Wrong: {b}" for b in bad))
    for t, shots, o in zip(turned, got[1:], was[1:]):
        if all(x.get("ok", True) for x in o) and (bad := [b for e in t["then"] if (b := check(e, shots, o))]):
            say(t, bad)
    for t, shots in zip(slipped, got[1 + len(turned) + len(moved):]):
        if bad := [b for e in t["then"] if (b := check(e, shots, shots))]:
            say(t, bad)
    for t, shots in zip(moved, got[1 + len(turned):]):
        bad, d = [], t["do"][-1]
        for e in t["then"]:
            far = abs(d.get("dx" if e.get("saved", "").rsplit(".", 1)[-1] in ("x", "w") else "dy", 0)) if e.get("saved", "").rsplit(".", 1)[-1] in ("x", "y", "w", "h") else 0
            if e.get("now") in ("more", "less") and far >= 20 and len(shots) > 1:
                a, b = _number(_value(shots[-2], e["saved"])), _number(_value(shots[-1], e["saved"]))
                if a is not None and b is not None and abs(a - b) < far / 5:
                    bad.append(f"{e['saved']} went only from {a:g} to {b:g}, and the finger went {far:g} far")
        if bad:
            say(t, bad)
    return "\n".join(out)
