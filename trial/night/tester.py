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


PART = """Emilio asked for a change to his Android app. He wrote:
{request}

This is about one part of it: {part}

A programmer made the change. Code used the old app and the new app in every way. This went differently, everything else is the same in both:
{told}
{code}
Is this part there in the new app, as he would mean it? Fill in, short:
"shows": Emilio tries this part in the new app. What happens, from first to last? One or two sentences in your own words, only from the facts above. Say it when something doesn't stay or doesn't come back.
"verdict": what follows from that. "it works" if the new app does what he means by this part. "it fails" if it doesn't, doesn't stay, or does only half of it. "not seen" if no fact above is about it."""

# A line, a color, a space or the order of a list has no words of its own, so the facts can't name it. Then the code has to say it.
CODE = """
This is the change in the code. Lines, colors, spaces and the order in a list have no words on them: when they come, go or change, the facts above don't name them, at most something next to them moved. That alone is no mistake. For such things go by the code. - is what stood there before, + is what stands there now:
{diff}
"""


SAME = "(Nothing that code can see went differently. It used the app in ways that come to this place, but what is drawn by hand may look different without it knowing.)"


def code_of(diff, most=3500):
    """A change without what nobody sees in the app: comments and imports."""
    rows = [l for l in (diff or "").split("\n") if not re.match(r"[-+ ]\s*(import |//|\*|/\*)|--- |@@|[-+]\s*$", l)]
    text = "\n".join(rows)
    return CODE.format(diff=text[:most]) if re.search(r"^[-+]", text, re.M) else ""

PART_SCHEMA = {"type": "object", "additionalProperties": False, "required": ["shows", "verdict"], "properties": {
    "shows": {"type": "string", "minLength": 15, "maxLength": 350}, "verdict": {"type": "string", "enum": ["it works", "it fails", "not seen"]}}}

ONE = """Emilio asked for a change to his app. He wrote:
{request}

A programmer made the change. The same steps were done in the old app and in the new app. In one way they went differently:
{row}
{board}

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
    return [r.strip("\n") for r in re.split(r"^(?=\d+\. )", told, flags=re.M)[1:]]


def sentences(request):
    """His own words, one sentence at a time. A greeting or a word on its own is left out."""
    parts = [p.strip() for p in re.split(r"(?<=[.?!])\s+|\n+", request) if len(p.split()) > 2]
    return parts[:6] or [request.strip()]


def _most(ask, good, llm, votes, looks=None, **kw):
    """Asks until most answers agree, twice at least when votes is 3. Returns an answer that stands. looks: answers from before."""
    looks = [] if looks is None else looks
    while len(looks) < votes:
        looks.append(M.load(llm.chat([{"role": "user", "content": ask}], max_tokens=400, role="judge", temperature=0.3, effort="low", **kw)["content"]) or {})
        fine = sum(good(d) for d in looks)
        if max(fine, len(looks) - fine) > votes // 2:
            break
    stands = fine > len(looks) // 2
    return next((d for d in looks if good(d) == stands), looks[0])


_judged = {}  # the last verdict, by the exact words it was about


def judge_each(task, told, llm, most=10, think=0, votes=3, diff=""):
    """The verdict in small steps: each thing he wants, against everything that was seen, and each difference alone for what got lost.
    The very same facts are not judged twice, that only costs time and lets a chance no throw away a right version."""
    key = (task["request"], told, diff)
    if key not in _judged:
        v = _judge_each(task, told, llm, most, think, votes, code_of(diff))
        _judged.clear()
        _judged[key] = v
    return _judged[key]


def _judge_each(task, told, llm, most, think, votes, code=""):
    board = " ".join(re.findall(r"[\w-]+(?: and [\w-]+)+ are a group\.", next((l for l in told.splitlines() if l.startswith("On the board: ")), "")))
    board = "\n".join([board] * bool(board) + [l for l in told.splitlines() if l == tour.NO_AI or l == tour.WRAPS])
    wanted, bad, parts, rows = [], [], [], []

    def part_of(part, votes, looks):
        return _most(PART.format(request=task["request"], part=part, told=("\n".join(rows_of(told)) or told.startswith("(") and told or "(Nothing. No way that code tried comes to this place in the app, so only the change itself can tell.)") + "\n" + board, code=code), lambda d: d.get("verdict") != "it fails", llm, votes, looks, think=think, schema=PART_SCHEMA)

    def one(row, votes, looks):
        return _most(ONE.format(request=task["request"], board=board, row=re.sub(r"^\d+\. ", "", row)), lambda d: d.get("kind") in ("asked", "harmless"), llm, votes, looks, think=think, schema=ONE_SCHEMA)

    for part in sentences(task["request"]):
        looks = []
        parts.append([part, looks, part_of(part, votes, looks)])
    for row in rows_of(told)[:most]:
        if "OLD app: there is no " in row:
            continue  # new things take nothing away
        looks = []
        rows.append([row, looks, one(row, votes, looks)])
    # When the two kinds of answers don't fit together, the ones that said no are asked again, more often.
    no, off = [p for p in parts if p[2].get("verdict") == "it fails"], [r for r in rows if r[2].get("kind") in ("wrong", "lost")]
    if no and rows and not off and any(r[2].get("kind") == "asked" for r in rows):
        for p in no:
            p[2] = part_of(p[0], votes * 2 + 1, p[1])
    elif off and not no and all(p[2].get("verdict") == "it works" for p in parts):
        for r in off:
            r[2] = one(r[0], votes * 2 + 1, r[1])
    for part, _, d in parts:
        wanted.append({"thing": part, "shown": {"it works": "yes", "it fails": "no"}.get(d.get("verdict"), d.get("verdict")), "proof": d.get("shows", "")})
        if d.get("verdict") == "it fails":
            bad.append(f"He wants: {part} The app shows: {d.get('shows', '')}")
    for row, _, d in rows:
        wanted.append({"thing": row.splitlines()[0], "shown": d.get("kind"), "proof": d.get("shows", "")})
        if d.get("kind") in ("wrong", "lost"):
            what = "He didn't ask for this, and it was better before" if d["kind"] == "lost" else f"He wants: {d.get('wants', '')}"
            bad.append(f"{what}. Seen: {re.sub(r'^[0-9]+[.] ', '', row)[:600]}")
    return {"works": not bad and all(w["shown"] not in ("not seen", None) for w in wanted), "problems": bad, "wanted": wanted}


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


def test(task, work, llm, log, summary="", rounds=4, old=None, found=None, diff=""):
    """Returns {works, problems, asked_for, seen}. works is None when no verdict came.
    First plain code tries everything, and the model judges each difference. It uses the app itself only when none of them is what he asked for."""
    told, n = found if found else look_around(work, old, log)
    seen, v = [], None
    if n:
        seen = [{"steps": [], "told": told}]
        v = judge_each(task, told, llm, diff=diff)
    if not v or not (v["works"] or v["problems"]):
        more, differs = use(task, work, llm, log, rounds, old, hint=told + "\n\n" if told else "")
        if old and not n and differs is False and diff:
            v = judge_each(task, "", llm, diff=diff)
            return {"works": v["works"], "problems": v["problems"], "asked_for": "only read, nobody came to this place in the app", "seen": more}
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
