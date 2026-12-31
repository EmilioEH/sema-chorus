"""Sema plans for itself: the bigger model of the phone reads the place in the app and splits the change into small steps, the way somebody
else's plan does (jobs.py). The faster one writes them (planned.py)."""
import re

from . import draft, glossary, model as M

ASK = """Emilio wrote about his Android app:
{request}
{facts}
{where}

You plan this change. A small helper writes the code, one step at a time. It sees only the lines of its step and what you say about it. It writes good code when it is told exactly what to do, and it can't decide anything or find anything.

First decide, for yourself: What does he see and do today, and what then? Which lines do that today? What is the smallest change that gives him what he wrote, everywhere he meets it, and leaves the rest as it is? Is there a way back, and is it remembered, if he wants that?

Then write the plan as JSON:
"sees": what he sees and can do when it is done. One or two sentences.
"steps": 1 to 4 steps, as few as it takes, in an order in which the app builds after each one. Every step changes code. Leave out what only checks or keeps something, code does that afterwards. Names that a later step uses are made in an earlier one.
  "goal": what is different after this step. One sentence.
  "file": as it is written above.
  "first", "last": the lines that the helper writes anew, both included, by the numbers above. A whole piece of code that stands by itself, like a whole if, loop or call, 3 to 40 lines.
  "change": what to do there, 2 to 6 short sentences. The real names from the code, the new names, the exact values. Say what stays. Say it as a change to these lines, don't write the finished code."""

SCHEMA = {"type": "object", "additionalProperties": False, "required": ["sees", "steps"], "properties": {
    "sees": {"type": "string", "minLength": 15, "maxLength": 500},
    "steps": {"type": "array", "maxItems": 4, "items": {"type": "object", "additionalProperties": False, "required": ["goal", "file", "first", "last", "change"], "properties": {
        "goal": {"type": "string", "minLength": 10, "maxLength": 300}, "file": {"type": "string", "maxLength": 120}, "first": {"type": "integer"}, "last": {"type": "integer"},
        "change": {"type": "string", "minLength": 20, "maxLength": 1200}}}}}}


LOOK = """Emilio wrote about his Android app:
{request}
{facts}
{where}

Soon you plan this change. First make sure that you have seen enough. Follow the way in the code, from what he does to what he sees then. Which functions, classes or values on that way are used above without their own code being shown, or you can't tell who calls them or who sets them?

Fill in "names": the ones that the change can depend on, at most 5, the most important first, written as in the code. None, if everything is there."""

LOOK_SCHEMA = {"type": "object", "additionalProperties": False, "required": ["names"], "properties": {"names": {"type": "array", "maxItems": 5, "items": {"type": "string", "pattern": "^[A-Za-z][A-Za-z0-9_.]{1,60}$"}}}}


def shown(repo, names, brief, most=9000):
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
        for f in repo.kotlin(True):
            for d in [d for d in repo.decls(f) if d["name"] == name and d["kind"] in ("fun", "val", "var", "class", "object", "interface")][:2]:
                put(f, d["start"], min(d["end"], d["start"] + 45), "")
        uses = [(f, n) for f in repo.kotlin(True) for n, r in enumerate(repo.ws.read(f).split("\n"), 1)
                if re.search(rf"\b{name}\b", r) and not re.match(r"\s*(import|package|//|\*|/\*)", r) and not re.search(rf"\b(fun|val|var|class|object|interface) (\w+\.)?{name}\b", r) and (f, n) not in seen and (f, n) not in had]
        near = {f for f, _ in seen}  # first where it is set, then the files that this is about
        uses.sort(key=lambda u: (not re.search(rf"\b{name} = ", repo.ws.read(u[0]).split("\n")[u[1] - 1]), u[0] not in near))
        for f, n in uses[:4]:
            put(f, n - 2, n + 2, f"{name} is used in ")
    text = "\n".join(out)
    return text[:text.rfind("\n", 0, most)] if len(text) > most else text


def wrong_with(d, t):
    """What code can say about a plan before anybody works on it."""
    out = []
    idle = [s for s in d.get("steps") or [] if re.search(r"\bno (?:code )?changes? (?:is |are )?(?:needed|required|necessary)|\bnothing (?:has )?to change", s.get("change", ""), re.I)]
    if len(idle) < len(d.get("steps") or []):
        d["steps"] = [s for s in d["steps"] if s not in idle]  # a step that says there is nothing to do
    for i, s in enumerate(d.get("steps") or [], 1):
        named = re.search(r"[\w./-]+\.\w+", s.get("file", ""))  # it likes to add the lines: "BoardCanvas.kt, lines 119-128"
        p, bad = t._path(named[0] if named else "")
        if bad or t.ws.clean(p) is None:
            out.append(f"Step {i}: there is no file {s.get('file')!r}.")
            continue
        s["file"] = p
        n = t.ws.read(p).count("\n") + 1
        if not 1 <= s["first"] <= s["last"] <= n:
            out.append(f"Step {i}: {p} has {n} lines, there are no lines {s['first']} to {s['last']}.")
        elif s["last"] - s["first"] > 80:
            out.append(f"Step {i}: {s['last'] - s['first'] + 1} lines are too many for one step, take only the piece that changes.")
    return out


def make(t, task, brief, llm, lessons=(), think=3000, memory=None):
    """Returns a job like jobs.py wants it, only without tests, or None. memory: keeps what was looked up for the next plan."""
    where, memory = "".join(brief), {} if memory is None else memory
    if "more" not in memory:
        r = llm.chat([{"role": "user", "content": LOOK.format(request=task["request"], facts=t.facts(), where=where)}], schema=LOOK_SCHEMA, max_tokens=150, think=600, role="look", temperature=0.4, effort="low")
        names = (M.load(r["content"]) or {}).get("names") or []
        memory["more"] = shown(t.repo, names, where)
    if memory["more"]:
        where += "\n\nMore code that this has to do with:\n" + memory["more"]
    ask = ASK.format(request=task["request"], facts=t.facts(), where=where)
    if lessons:
        ask += "\n\nEarlier plans were carried out. Someone used the app then and said:\n" + "\n".join("- " + p for p in lessons[-5:]) + "\nThink of that in your plan."
    note = ""
    for _ in range(5):
        r = llm.chat([{"role": "user", "content": ask + note}], schema=SCHEMA, max_tokens=2500, think=think, role="plan", temperature=0.6, effort="low")
        d = M.load(r["content"])
        if not isinstance(d, dict):
            note = "\n\n" + draft.AGAIN
        elif not d.get("steps"):
            note = f"\n\nYou already thought about it:\n{r['thoughts'][-3000:]}\n\nThat is enough thinking. Write the steps now."
        else:
            bad = wrong_with(d, t)
            if not bad:
                return {"wish": task["request"], "sees": d["sees"], "steps": [{"goal": s["goal"], "file": s["file"], "lines": f"{s['first']}-{s['last']}", "change": s["change"]} for s in d["steps"]]}
            note = "\n\nThis was your plan:\n" + r["content"] + "\n\nOnly this is wrong with it, put it right and keep the rest:\n" + "\n".join(bad)
            think = min(think, 800)
    return None
