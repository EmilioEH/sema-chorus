"""Someone who never saw the code: uses the app like Emilio would, with the app from before the change beside it.
Then a fresh look at what was seen, and nothing else, decides whether it is what he asked for."""
import re

from . import app, model as M, tour
from .coder import USE_APP, clean_steps

SYSTEM = """Emilio asked for a change to his Android app. A programmer has already made it, and it is in the app you are holding. You try it out with UseApp. Somebody else judges from what you saw, so you only have to do the right steps.

How UseApp works:
- It does your steps and tells what each one changed: on the screen, in the drawing and in what the app saved. It also tells what the same step did before the change. It goes on where you left it.
- Pick a thing on the board with a tap on its id: {"do": "tap", "target": "t1"}. A picked thing has handles at its corners and edges. Drag one like this: {"do": "drag", "target": "t1", "from": "bottom right", "dx": 60, "dy": 0}. A drag needs dx or dy: how far.
- Press a button by its words: {"do": "tap", "target": "Undo"}.

What to try, in this order:
1. Exactly what he asked for, the way he would do it, all steps in one use.
2. The rest of his request, if it has more than one part. If something should be remembered, use reopen and look again.
3. The same on something it must not change, like another kind of thing.
Then use Done. If a step fails because of a wrong name or place, look at the screen and try it another way. Think little, act."""

DONE = {"type": "function", "function": {"name": "Done", "description": "Everything that matters was tried.", "parameters": {
    "type": "object", "properties": {"left_out": {"type": "string", "description": "what you could not try"}}}}}

JUDGE = """Emilio asked for a change to his app. He wrote:
{request}

The changed app was tried out, next to the app as it was before. This is what was seen:

{seen}

Decide if this is what he asked for.
1. "wanted": take his words apart. Each thing he wants to see or do, in one short sentence. Only what his words ask for, in the simple and usual meaning.
2. For each: "shown": "yes" if a step above shows it working, "no" if a step shows it doesn't, "not tried" if no step shows it. "proof": which step and what it showed, copied from above.
3. "broken": only if something else, that he did not ask about, worked in the old app and doesn't work in the new app: the number of the way that shows it, and what is lost. Usually this is empty. A difference that comes with what he asked for is not broken.
Reports of the drawing are rough: small differences in dots and areas mean nothing."""

SCHEMA = {"type": "object", "additionalProperties": False, "required": ["wanted", "broken"], "properties": {
    "wanted": {"type": "array", "minItems": 1, "maxItems": 5, "items": {"type": "object", "additionalProperties": False, "required": ["thing", "proof", "shown"], "properties": {
        "thing": {"type": "string", "maxLength": 200}, "proof": {"type": "string", "maxLength": 400}, "shown": {"type": "string", "enum": ["yes", "no", "not tried"]}}}},
    "broken": {"type": "array", "maxItems": 3, "items": {"type": "object", "additionalProperties": False, "required": ["way", "lost"], "properties": {
        "way": {"type": "integer"}, "lost": {"type": "string", "minLength": 10, "maxLength": 300}}}}}}


def use(task, work, llm, log, rounds=6, old=None, hint=""):
    """Lets the model use the app. Returns [{steps, told}] and whether anything went differently than before the change."""
    phone = app.Phone(work, old)
    look, wrong = phone.use([])
    seen, quiet = [{"steps": [], "told": wrong or look}], 0
    messages = [{"role": "system", "content": SYSTEM},
                {"role": "user", "content": f"His request:\n{task['request']}\n\nThe app with the change shows:\n{wrong or look}\n\n{hint}Start with what he asked for."}]
    extra = 0  # uses that failed, or while nothing went differently yet, don't count
    while len(seen) - extra <= rounds and len(seen) < rounds + 6 and quiet < 3:
        r = llm.chat(messages, tools=[USE_APP, DONE], think=900, max_tokens=1200, role="tester", effort="low")
        said = {"role": "assistant", "content": r["content"]}
        if r["thoughts"]:
            said["reasoning_content"] = r["thoughts"]
        if r["tool_calls"]:
            said["tool_calls"] = r["tool_calls"]
        messages.append(said)
        if not r["tool_calls"]:
            quiet += 1
            messages.append({"role": "user", "content": "Use UseApp to try it, or Done when everything was tried."})
            continue
        for c in r["tool_calls"]:
            a = c["function"]["arguments"]
            a = (M.load(a) or {}) if isinstance(a, str) else (a or {})
            if c["function"]["name"] == "Done":
                if old and phone.differs is False and len(seen) < rounds + 3 and quiet < 2:
                    quiet += 1
                    told = "Everything you did went exactly as it did before the change. Try once more, where he would notice what he asked for."
                elif len(seen) > 1:
                    return seen, phone.differs
                else:
                    told = "You haven't used the app yet. Try it first."
            else:
                steps = clean_steps(a.get("steps"))
                told, wrong = phone.use(steps, fresh=str(a.get("fresh")).lower() == "true")
                told = wrong or told
                seen.append({"steps": steps, "told": told})
                extra += "FAILED" in told
            log.append({"tool": "tester " + c["function"]["name"], "args": a, "told": told[:6000]})
            messages.append({"role": "tool", "tool_call_id": c.get("id", ""), "content": told})
    return seen, phone.differs


def judge(task, seen, llm):
    """A fresh look at what was seen. Returns {works, problems, wanted}."""
    text = "\n\n".join(f"USE {i} of the app\n{s['told']}" if s["steps"] else s["told"] for i, s in enumerate(seen))
    r = llm.chat([{"role": "user", "content": JUDGE.format(request=task["request"], seen=text[-15000:])}], think=1500, max_tokens=1200, schema=SCHEMA, role="judge", temperature=0.5, effort="low")
    d = M.load(r["content"])
    if not isinstance(d, dict) or not d.get("wanted"):
        return {"works": None, "problems": [], "wanted": []}
    problems = [f"{w['thing']} It was tried and doesn't work: {w['proof']}" for w in d["wanted"] if w["shown"] == "no"] + [f"This worked before and doesn't now: {b['lost']} (way {b['way']})" for b in d.get("broken") or [] if isinstance(b, dict) and len(b.get("lost", "").strip()) >= 10]
    return {"works": not problems and all(w["shown"] == "yes" for w in d["wanted"]), "problems": problems, "wanted": d["wanted"]}


PARTS = """Emilio asked for a change to his Android app. He wrote:
{request}

Take his words apart: what will he try, and what must he then see in the new app? One short sentence for each thing, 1 to 4 things. Only what his words ask for, in the simple and usual meaning. Add nothing."""

PARTS_SCHEMA = {"type": "object", "additionalProperties": False, "required": ["things"], "properties": {
    "things": {"type": "array", "minItems": 1, "maxItems": 4, "items": {"type": "string", "minLength": 8, "maxLength": 200}}}}

ONE = """Emilio asked for a change to his app. He wrote:
{request}

A programmer made the change. The same steps were done in the old app and in the new app. {board}
In one way they went differently:
{row}

"-" in front of something means it is gone, "+" means it came. Everything that isn't named here is the same in both apps.
Fill in, in this order, short:
"wants": what he wants to see at this point, going by his words alone. Write "nothing special" if his words say nothing about this point.
"shows": what the new app shows here now, only facts from above. What is in both apps is in the new one too.
"kind":
- "asked": his words are about this point, and the new app shows exactly what he wants.
- "wrong": his words are about this point, but the new app doesn't show what he wants, or only half of it.
- "lost": his words are not about this point, and something from the old app is missing in the new app.
- "harmless": his words are not about this point, and nothing is missing."""

ONE_SCHEMA = {"type": "object", "additionalProperties": False, "required": ["wants", "shows", "kind"], "properties": {
    "wants": {"type": "string", "minLength": 10, "maxLength": 250}, "shows": {"type": "string", "minLength": 10, "maxLength": 250}, "kind": {"type": "string", "enum": ["asked", "wrong", "lost", "harmless"]}}}


def rows_of(told):
    """The numbered differences of a tour, one by one."""
    return [r.strip() for r in re.split(r"^(?=\d+\. )", told, flags=re.M)[1:]]


def judge_each(task, told, llm, most=10, think=0, votes=3):
    """The same verdict in small steps: every difference is looked at alone. A complaint counts when most looks agree on it."""
    said, board = [], next((l for l in told.splitlines() if l.startswith("On the board: ")), "")
    for row in rows_of(told)[:most]:
        ask = [{"role": "user", "content": ONE.format(request=task["request"], board=board, row=re.sub(r"^\d+\. ", "", row))}]
        looks = []
        while len(looks) < votes:
            d = M.load(llm.chat(ask, think=think, max_tokens=400, schema=ONE_SCHEMA, role="judge", temperature=0.3, effort="low")["content"]) or {}
            looks.append((d.get("kind"), f"He wants: {d.get('wants', '')} The app shows: {d.get('shows', '')}"))
            good = sum(k in ("asked", "harmless") for k, _ in looks)
            if len(looks) == 1 and good or max(good, len(looks) - good) > votes // 2:
                break
        bad = good <= len(looks) // 2
        kind, why = next(((k, w) for k, w in looks if (k in ("wrong", "lost")) == bad), looks[0])
        said.append((row, kind, why))
    bad = [f"{why} (seen here: {row.splitlines()[0][3:]})" for row, kind, why in said if kind in ("wrong", "lost")]
    return {"works": not bad and any(kind == "asked" for _, kind, _ in said), "problems": bad, "wanted": [{"thing": row.splitlines()[0], "shown": kind, "proof": why} for row, kind, why in said]}


_found = {}  # what the last tour told, by the exact code it was about


def look_around(work, old, log=None):
    """What plain code finds by trying everything in both versions, as text. Empty when it can't be done."""
    if not old:
        return "", 0
    key = (str(work), app.source(work))
    if key in _found:
        return _found[key]
    try:
        t = tour.run(work, old)
    except ValueError as e:
        return "The app does not build: " + str(e)[:500], 0
    told = tour.words(t)
    _found.clear()
    _found[key] = (told, len(t.rows))
    if log is not None:
        log.append({"tool": "tour", "args": {"scripts": t.count, "differences": len(t.rows)}, "told": told})
    return told, len(t.rows)


def test(task, work, llm, log, summary="", rounds=4, old=None, found=None):
    """Returns {works, problems, asked_for, seen}. works is None when no verdict came.
    First plain code tries everything, and the model judges each difference. It uses the app itself only when none of them is what he asked for."""
    told, n = found if found else look_around(work, old, log)
    seen, v = [], None
    if n:
        seen = [{"steps": [], "told": told}]
        v = judge_each(task, told, llm)
    if not v or not (v["works"] or v["problems"]):
        more, differs = use(task, work, llm, log, rounds, old, hint=told + "\n\n" if told else "")
        if old and not n and differs is False:
            return {"works": False, "problems": ["Whatever was tried, the app did exactly the same as before the change. He can't see any difference."], "asked_for": "", "seen": more}
        seen += more[1:]
        v = judge(task, seen, llm)
    return {"works": v["works"], "problems": v["problems"], "asked_for": "; ".join(f"{w['thing']} ({w['shown']})" for w in v["wanted"])[:900], "seen": seen}


def reviewer(llm_for, log, old=None):
    """For coder.Try: tests the change and returns what is wrong as text, or nothing."""
    def look(t, summary):
        v = test(t.task, t.ws.work, llm_for(), log, summary, old=old)
        t.stats.setdefault("verdicts", []).append({k: v[k] for k in ("works", "problems", "asked_for")})
        return "\n".join("- " + p for p in v["problems"])
    return look
