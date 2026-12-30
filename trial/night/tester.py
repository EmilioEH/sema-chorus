"""Someone who never saw the code: uses the app like Emilio would, with the app from before the change beside it.
Then a fresh look at what was seen, and nothing else, decides whether it is what he asked for."""
from . import app, model as M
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

Someone used the changed app. After each step you see what it did, and what the same step did before the change when that was different.

{seen}

Decide if this is what he asked for.
1. "wanted": take his words apart. Each thing he wants to see or do, in one short sentence. Only what his words ask for, in the simple and usual meaning.
2. For each: "shown": "yes" if a step above shows it working, "no" if a step shows it doesn't, "not tried" if no step shows it. "proof": which step and what it showed, copied from above.
3. "broken": things that worked before the change and don't any more, seen in a step above. Not things that he asked to be different.
Reports of the drawing are rough: small differences in dots and areas mean nothing."""

SCHEMA = {"type": "object", "additionalProperties": False, "required": ["wanted", "broken"], "properties": {
    "wanted": {"type": "array", "minItems": 1, "maxItems": 5, "items": {"type": "object", "additionalProperties": False, "required": ["thing", "proof", "shown"], "properties": {
        "thing": {"type": "string", "maxLength": 200}, "proof": {"type": "string", "maxLength": 400}, "shown": {"type": "string", "enum": ["yes", "no", "not tried"]}}}},
    "broken": {"type": "array", "maxItems": 4, "items": {"type": "string", "maxLength": 300}}}}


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
    text = "\n\n".join(f"USE {i} of the app\n{s['told']}" for i, s in enumerate(seen))
    r = llm.chat([{"role": "user", "content": JUDGE.format(request=task["request"], seen=text[-15000:])}], think=2500, max_tokens=1500, schema=SCHEMA, role="judge", temperature=0.5)
    d = M.load(r["content"])
    if not isinstance(d, dict) or not d.get("wanted"):
        return {"works": None, "problems": [], "wanted": []}
    problems = [f"{w['thing']} It was tried and doesn't work: {w['proof']}" for w in d["wanted"] if w["shown"] == "no"] + [f"This worked before and doesn't now: {b}" for b in d.get("broken") or []]
    return {"works": not problems and all(w["shown"] == "yes" for w in d["wanted"]), "problems": problems, "wanted": d["wanted"]}


def test(task, work, llm, log, summary="", rounds=6, old=None):
    """Returns {works, problems, asked_for, seen}. works is None when no verdict came."""
    seen, differs = use(task, work, llm, log, rounds, old)
    if old and differs is False:
        return {"works": False, "problems": ["Whatever was tried, the app did exactly the same as before the change. He can't see any difference."], "asked_for": "", "seen": seen}
    v = judge(task, seen, llm)
    missing = [w["thing"] for w in v["wanted"] if w["shown"] == "not tried"]
    if missing and not v["problems"]:
        # One more round, only for what nobody tried yet.
        more, _ = use(task, work, llm, log, 3, old, hint="Someone already tried the rest. Only this is left to try:\n" + "\n".join("- " + m for m in missing) + "\n\n")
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
