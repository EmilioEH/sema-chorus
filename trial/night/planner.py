"""Sema plans for itself: the bigger model of the phone reads the place in the app and splits the change into small steps, the way somebody
else's plan does (jobs.py). The faster one writes them (planned.py)."""
import json
import re

from . import draft, glossary, guide, model as M

ASK = """Emilio wrote about his Android app:
{request}
{facts}
{where}

You plan this change. A small helper writes the code, one step at a time. It sees only the lines of its step and what you say about it. It writes good code when it is told exactly what to do, and it can't decide anything or find anything.

First decide, for yourself: What does he see and do today, and what then? Which lines do that today? What is the smallest change that gives him what he wrote, everywhere he meets it, and leaves the rest as it is? Undo, saving and the like work already for all there is. Only when something new can be switched on or off: how does he get back, and is it remembered, if he wants that?

Then write the plan as JSON:
"today": the way through the code today, from his touch to what he sees: which function calls which, and the line that decides it, with its number. Two or three short sentences, only what stands above.
{missing}"sees": what he sees and can do when it is done. One or two sentences.
"steps": 1 to 6 steps, as few as it takes, often one is enough, in an order in which the app builds after each one. Every step changes code. Leave out what only checks or keeps something, code does that afterwards. Names that a later step uses are made in an earlier one.
  "goal": what is different after this step. One sentence.
  "file": as it is written above.
  "first", "last": the lines that the helper writes anew, both included, by the numbers above. A whole piece of code that stands by itself, like a whole if, loop or call, 3 to 40 lines. The fewer, the surer. Two places far apart are two steps, even in the same file.
  "change": what to do there, 2 to 6 short sentences. The real names from the code, the new names, the exact values. For something new to tap also the words on it or its contentDescription, which say what a tap does there. Say what stays. Decide everything, never leave it open with "or" or "if needed": the helper takes the wrong one. Say it as a change to these lines, don't write the finished code. When something looks quite different in a new state, don't wrap the old code: put the new look in front of it, as "if (state) {{ the new look; return }}", so that the old code stays as it is.

This is how good a plan has to be. It is from another app, for the wish "I want to turn the ticking off":
{example}"""

# Made up, for the form only: one place for each step, every name and value decided, the state and where it is remembered before the button that uses it.
EXAMPLE = {
    "today": "TimerScreen (TimerScreen.kt) starts ticker.play() in the LaunchedEffect at line 88 whenever running is true. Nothing asks whether he wants to hear it. TimerBar draws the buttons and gets only onPause and onStop.",
    "sees": "A speaker button in the bar of the timer turns the ticking off and on. It stays that way after the app was closed.",
    "steps": [
        {"goal": "The screen knows whether the ticking is off, and remembers it.", "file": "app/src/main/java/com/example/timer/ui/TimerScreen.kt", "first": 41, "last": 43,
         "change": "Keep the three lines that are there. Below val prefs add var tickOff, a remembered mutableStateOf that starts with prefs.getBoolean(\"tick_off\", false)."},
        {"goal": "No ticking when it is off.", "file": "app/src/main/java/com/example/timer/ui/TimerScreen.kt", "first": 88, "last": 92,
         "change": "Add tickOff as a second key of the LaunchedEffect. Call ticker.play() only when running is true and tickOff is false, else ticker.stop(). The rest stays."},
        {"goal": "TimerBar has a speaker button.", "file": "app/src/main/java/com/example/timer/ui/TimerBar.kt", "first": 20, "last": 47,
         "change": "Add two parameters behind onStop: tickOff: Boolean = false and onTick: () -> Unit = {}. Behind the stop button, in the same Row, add an IconButton that calls onTick. Its Icon is Icons.Default.VolumeOff when tickOff is true, else Icons.Default.VolumeUp, with the contentDescription \"Turn ticking on\" or \"Turn ticking off\". All that is there stays."},
        {"goal": "The bar gets both.", "file": "app/src/main/java/com/example/timer/ui/TimerScreen.kt", "first": 131, "last": 135,
         "change": "Hand tickOff = tickOff to TimerBar. Hand it onTick, which turns tickOff around and saves it with prefs.edit().putBoolean(\"tick_off\", tickOff).apply(). onPause and onStop stay."}]}

SCHEMA = {"type": "object", "additionalProperties": False, "required": ["today", "sees", "steps"], "properties": {
    "today": {"type": "string", "minLength": 40, "maxLength": 700},
    "sees": {"type": "string", "minLength": 15, "maxLength": 500},
    "steps": {"type": "array", "maxItems": 6, "items": {"type": "object", "additionalProperties": False, "required": ["goal", "file", "first", "last", "change"], "properties": {
        "goal": {"type": "string", "minLength": 10, "maxLength": 300}, "file": {"type": "string", "maxLength": 120}, "first": {"type": "integer"}, "last": {"type": "integer"},
        "change": {"type": "string", "minLength": 20, "maxLength": 1200}}}}}}


# Only when code can look things up for it: then a planner that misses something says so instead of taking the next best place.
MISSING = """"missing": code that you need and that doesn't stand above: names like BoardEditor.addItem, lines like "Fonts.kt 100-160", or words to search for. Then leave "steps" empty: it is shown to you, and you plan after that. Empty when what has to change stands above.
"""
SCHEMA_MISSING = {**SCHEMA, "required": ["today", "missing", "sees", "steps"], "properties": {"today": SCHEMA["properties"]["today"], "missing": {"type": "array", "maxItems": 4, "items": {"type": "string", "maxLength": 80}},
                                                                                             **{k: SCHEMA["properties"][k] for k in ("sees", "steps")}}}


def _made(repo):
    made = {}
    for f in repo.kotlin(True):
        for d in repo.decls(f):
            if d["kind"] in ("fun", "val", "var"):
                made.setdefault(d["name"], []).append((f, d))
    return made


def rare(repo, code, here, most):
    """The app's own names in this code that aren't explained in here, the rarest first. here and code may have line numbers in front."""
    made, bare = _made(repo), lambda x: re.sub(r"^\s*\d+>?\t", "", x, flags=re.M)
    code, here, text = bare(code), bare(here), "\n".join(repo.ws.read(f) for f in repo.kotlin(True))
    words = [w for w in dict.fromkeys(re.findall(r"(?<![@/.\w-])[A-Za-z]\w{3,}|(?<=\w\.)[A-Za-z]\w{3,}", re.sub(r'"[^"]*"|//.*|^\S*\.kt, lines.*$|^\w+ is used in .*$|^\s*/?\*.*$|^import .*$', "", code, flags=re.M)))
             if w in made and len(made[w]) <= 4 and not re.search(rf"\b(fun|class|object|interface) (\w+\.)?{w}\b", here)]
    often = {w: len(re.findall(rf"\b{w}\b", text)) for w in words}
    return sorted([w for w in words if often[w] <= 60], key=lambda w: often[w])[:most]


def wanted(repo, brief, most=5):
    """The names on the lines that do it whose own code isn't in front of the plan yet, the rarest first."""
    here = "\n".join(re.findall(r"^\s*\d+>?\t.*$", brief, re.M))
    out = rare(repo, "\n".join(re.findall(r"^\s*\d+>\t.*$", brief, re.M)) or here, here, most)
    helpers = re.search(r"^- the app's own AI is asked by: (.*)$", brief, re.M)
    if helpers:  # what decides when it is asked, and what about, belongs to it
        names, made = [n.split(" (")[0].split(".")[-1] for n in helpers[1].split("; ")][1:], _made(repo)
        for n in reversed(names):  # the outermost one that isn't a whole screen
            f, d = next(((f, d) for f, d in made.get(n, []) if f.rsplit("/", 1)[-1] in helpers[1] and d["end"] - d["start"] < 60), (None, None))
            if f:
                out += [n] + [w for w in rare(repo, "\n".join(repo.ws.read(f).split("\n")[d["start"] - 1:d["end"]]), here, 9) if w not in names][:3]
                break
    return list(dict.fromkeys(out))


def shown(repo, names, brief, most=6000, uses=3):
    """The code of these names and the places that use them, without what the plan has in front of it already."""
    seen = {(f, int(n)) for f, body in re.findall(r"([\w./-]+\.kt), lines? [\d-]+[^\n]*\n((?:\s*\d+>?\t.*\n?)+)", brief) for n in re.findall(r"^\s*(\d+)>?\t", body, re.M)}
    out, had = [], set()

    def put(f, lo, hi, what):
        rows = repo.ws.read(f).split("\n")
        at = [n for n in range(lo, min(hi, len(rows)) + 1) if (f, n) not in seen and (f, n) not in had]
        if at:
            had.update((f, n) for n in at)
            out.append(f"{what}{f}, lines {at[0]}-{at[-1]}:\n" + "\n".join(f"{n:5}\t{rows[n - 1]}" for n in at))

    for name in dict.fromkeys(n.split(".")[-1] for n in names):
        made = [(f, d) for f in repo.kotlin(True) for d in [d for d in repo.decls(f) if d["name"] == name and d["kind"] in ("fun", "val", "var", "class", "object", "interface")][:2]]
        handed = any(d["kind"] == "val" for _, d in made) and any(re.search(rf"\b{name} = (\{{|\w+::)", repo.ws.read(f)) for f in repo.kotlin(True))
        if handed:
            made = [(f, d) for f, d in made if d["kind"] != "fun"]  # something handed in under that name: other functions called the same only lead astray
        for f, d in made:
            put(f, d["start"], min(d["end"], d["start"] + 45), "")
        spots = [(f, n) for f in repo.kotlin(True) for n, r in enumerate(repo.ws.read(f).split("\n"), 1)
                if re.search(rf"\b{name}\b", r) and not re.match(r"\s*(import|package|//|\*|/\*)", r) and not re.search(rf"\b(fun|val|var|class|object|interface) (\w+\.)?{name}\b", r) and (f, n) not in seen and (f, n) not in had
                 and (not handed or re.search(rf"\.{name}\b|\b{name} = ", r))]
        near = {f for f, _ in seen}  # first where it is set, then the files that this is about
        spots.sort(key=lambda u: (not re.search(rf"\b{name} = ", repo.ws.read(u[0]).split("\n")[u[1] - 1]), u[0] not in near))
        for f, n in spots[:uses]:
            put(f, n - 2, n + 2, f"{name} is used in ")
    text = "\n".join(out)
    return text[:text.rfind("\n", 0, most)] if len(text) > most else text


OPEN = re.compile(r"[^.;]*\b(?:or (?:use|add|create|make|inline|similar|something|whatever)|if (?:needed|necessary|possible)|as needed|something like|some kind of|or so|or equivalent)\b[^.;]*", re.I)


MUSING = re.compile(r"\b(?:Actually|Wait|Alternatively|Hmm|On second thought)\b|\bBest:|\bWe (?:need|must|could|should|cannot|can't|can|have)\b|\bLet's\b")


def muddled(d, bad):
    """A plan that is still thinking aloud in its steps, or has most steps wrong, isn't worth mending step by step."""
    musing = [s for s in d["steps"] if MUSING.search(s.get("change", ""))]
    return len(musing) >= 1 and len(d["steps"]) > 2 or len({i for i, _ in bad}) >= 3


def wrong_with(d, t, soft=True):
    """What code can say about a plan before anybody works on it: [(number of the step, what is wrong)]. soft: also what is only likely to go wrong."""
    out = []
    idle = [s for s in d.get("steps") or [] if re.search(r"\bno (?:code )?changes? (?:is |are )?(?:needed|required|necessary)|\bnothing (?:has )?to change", s.get("change", ""), re.I)]
    if len(idle) < len(d.get("steps") or []):
        d["steps"] = [s for s in d["steps"] if s not in idle]  # a step that says there is nothing to do
    for i, s in enumerate(d.get("steps") or [], 1):
        named = re.search(r"[\w./-]+\.\w+", s.get("file", ""))  # it likes to add the lines: "BoardCanvas.kt, lines 119-128"
        p, bad = t._path(named[0] if named else "")
        if bad or t.ws.clean(p) is None:
            out.append((i, f"Step {i}: there is no file {s.get('file')!r}."))
            continue
        s["file"] = p
        n = t.ws.read(p).count("\n") + 1
        if not 1 <= s["first"] <= s["last"] <= n:
            out.append((i, f"Step {i}: {p} has {n} lines, there are no lines {s['first']} to {s['last']}."))
        elif s["last"] - s["first"] > 120:
            out.append((i, f"Step {i}: {s['last'] - s['first'] + 1} lines are too many for one step."))
        elif not soft:
            continue
        elif far := [n for a, b in re.findall(r"\blines? (\d+)(?:\s*(?:-|to|and)\s*(\d+))?", ". ".join(x for x in re.split(r"(?<=[.;]) ", s.get("change", "")) if not re.search(r"\b(keep|stays?|remains?|unchanged|untouched|as it is|like|same as|see)\b", x, re.I))) for n in (int(a), int(b or a)) if not s["first"] - 15 <= n <= s["last"] + 15]:
            out.append((i, f"Step {i}: it speaks about line {far[0]}, but the helper sees only lines {s['first']} to {s['last']} there. One step is one place. Make a step of its own for the other place, or say in words what has to be known about it."))
        elif same := next((j for j, o in enumerate(d["steps"][:i - 1], 1) if o["file"] == s["file"] and o["first"] <= s["last"] and s["first"] <= o["last"]), 0):
            out.append((i, f"Step {i} is about the same lines as step {same}. Say only what step {same} doesn't do, at lines that no other step has."))
        elif vague := OPEN.search(s.get("change", "")):
            out.append((i, f"Step {i} leaves something open: \"{vague[0].strip()}\". The helper can't decide. Say the one way, with the names and values."))
        elif s["last"] - s["first"] > 60:
            out.append((i, f"Step {i}: {s['last'] - s['first'] + 1} lines are too many for one step. Take only the lines that change. A new look for a new state goes in front, as if (state) {{ the new look; return }}, then the old lines stay out of it."))
    return out


def ordered(steps):
    """What is made comes before what uses it, otherwise the app doesn't build in between: a parameter "folded: Boolean" before "folded = isFolded"."""
    makes = [set(re.findall(r"\b([a-z]\w+): ?\(?[A-Z(]", s["change"]) + re.findall(r"\b(?:val|var|fun|class|object) (\w+)", s["change"])) for s in steps]
    needs = [{w for w in re.findall(r"\b[A-Za-z]\w+\b", s["change"])} - m for s, m in zip(steps, makes)]
    left, out = list(range(len(steps))), []
    while left:
        k = next((i for i in left if not any(makes[j] & needs[i] for j in left if j != i)), left[0])
        left.remove(k)
        out.append(steps[k])
    return out


AGAIN = """

This is your plan:
{plan}

Everything in it stays but step {i}. {said}
Write only step {i} anew, in "steps". If it is about two places, make two steps of it. The other steps are there already, don't repeat them."""

STEPS = {"type": "object", "additionalProperties": False, "required": ["steps"], "properties": {"steps": {**SCHEMA["properties"]["steps"], "minItems": 1, "maxItems": 3}}}


def in_front(s):
    """A long piece that has to be wrapped in "if folded ... else ..." is too much to write anew. The new look can stand in front of it instead."""
    new = re.search(r"\b[Ii]f (?:`?)(\w+)(?:`?)(?: is| ==)? true,? ((?:show|draw|render|put|display)[^.;]*(?:\.\w[^.;]*)*)", s["change"])
    old = re.search(r"\b(?:false|else|otherwise|not \w+)\b[^.;]*\b(?:original|existing|old|as (?:it is|before|now))\b", s["change"], re.I)
    if s["last"] - s["first"] < 45 or not new or not old:
        return s
    also = [x.strip() for x in re.split(r"(?<=[\w)\"][.;]) ", s["change"]) if not re.search(r"\b(wrap|condition|original|existing|old)\b", x, re.I) and new[2] not in x]
    return {**s, "insert": True, "last": s["first"], "goal": f"When {new[1]} is true there is a new look, in front of the old code.", "change": f"Your new lines are one block: if ({new[1]}) {{ ... return }}. "
                                               f"In there {new[2].strip()}. " + " ".join(also) + " What can be tapped in it has a contentDescription that says what the tap brings back. The last line of the block is return."}


def as_job(task, d):
    d["steps"] = [in_front(s) for s in d["steps"]]
    return {"wish": task["request"], "sees": d["sees"], "steps": [{"goal": s["goal"], "file": s["file"], "lines": f"{s['first']}-{s['last']}", "change": s["change"], **({"insert": True} if s.get("insert") else {})} for s in ordered(d["steps"])]}


def make(t, task, brief, llm, lessons=(), think=3000, memory=None, look=None):
    """Returns a job like jobs.py wants it, only without tests, or None. memory: keeps what was looked up for the next plan.
    look: a finder.Look, then it may ask for code it misses, twice."""
    where, memory = "".join(brief), {} if memory is None else memory
    if "more" not in memory:
        names = wanted(t.repo, where)
        memory["more"] = shown(t.repo, names, where)
        again = lambda w: len(re.findall(rf"\b{w}\b", memory["more"]))
        for w in sorted([w for w in rare(t.repo, memory["more"], where + memory["more"], 40) if w not in names and again(w) > 1], key=again, reverse=True)[:3]:  # one step further: what it says more than once
            memory["more"] += "\n" + shown(t.repo, [w], where + "\n" + memory["more"], 1500, uses=0)
    if memory["more"]:
        where += "\n\nMore code that this has to do with:\n" + memory["more"]

    def asking():
        text = ASK.format(example=json.dumps({"today": EXAMPLE["today"], "missing": [], **EXAMPLE} if look else EXAMPLE, ensure_ascii=False, indent=1), request=task["request"], facts=t.facts(),
                          where=where + memory.get("asked", ""), missing=MISSING if look else "") + guide.add("plan")
        if lessons:
            text += "\n\nEarlier plans were carried out. Someone used the app then and said:\n" + "\n".join("- " + p for p in lessons[-5:]) + "\nThink of that in your plan."
        return text

    if look:  # what the one who searched has read isn't in front of this one
        look.seen.clear()
        for f, body in re.findall(r"^(?:\w+ is used in )?(\S+\.kt), lines? [\d-]+:\n((?:(?!\S+\.kt, lines? ).*\n?)*)", where + memory.get("asked", ""), re.M):
            look.seen[f] |= {int(n) for n in re.findall(r"^\s*(\d+)>?\t", body, re.M)}
    ask, note, sent_back, anew, looks = asking(), "", False, False, 0
    for _ in range(7 if look else 5):
        r = llm.chat([{"role": "user", "content": ask + note}], schema=SCHEMA_MISSING if look else SCHEMA, max_tokens=3000, think=think, role="plan", temperature=0.6, effort="low")
        d = M.load(r["content"])
        if not isinstance(d, dict):
            note = "\n\n" + draft.AGAIN
        elif look and d.get("missing") and looks < 2:
            looks += 1
            told = [look.open(x) if re.search(r"\.|[a-z][A-Z]|^[A-Z]", x) else f"Found for {x}:\n" + look.found([x], 6) for x in d["missing"]]
            memory["asked"] = memory.get("asked", "") + "\n\nYou asked to see this too:\n" + "\n".join(told)[:9000]
            ask, note = asking(), "" if looks < 2 else "\n\nThere is nothing more to see now. Write the steps."
        elif not d.get("steps"):
            note = f"\n\nYou already thought about it:\n{r['thoughts'][-3000:]}\n\nThat is enough thinking. Write the steps now."
        else:
            bad = wrong_with(d, t, soft=not sent_back)
            if not anew and muddled(d, bad):
                anew = True
                note = ("\n\nYou made a plan already, but its steps still think aloud and overlap. What came of it: " + " / ".join(s["goal"] for s in d["steps"]) + "\nDecide everything before you write: who keeps the state, "
                        "who changes and saves it, and which name each thing has. Then write a new plan with as few steps as possible. Each thing is made in one step only, and a step only says what the new code is.")
                continue
            if not bad:
                return as_job(task, d)
            # Only the steps that are wrong are written again: asked for the whole plan, it forgets others.
            sent_back, steps = True, []
            for i, s in enumerate(d["steps"], 1):
                said = " ".join(b for k, b in bad if k == i)
                if said:
                    r = llm.chat([{"role": "user", "content": ask + AGAIN.format(plan=json.dumps(d, ensure_ascii=False, indent=1), i=i, said=said)}], schema=STEPS, max_tokens=1200, think=600, role="replan", temperature=0.6, effort="low")
                    new = M.load(r["content"])
                    steps += new["steps"] if isinstance(new, dict) and new.get("steps") else [s]
                else:
                    steps.append(s)
            d["steps"] = steps
            bad = wrong_with(d, t, soft=False)
            if not bad:
                return as_job(task, d)
            note = "\n\nAn earlier plan could not be used: " + " ".join(b for _, b in bad)
    return None
