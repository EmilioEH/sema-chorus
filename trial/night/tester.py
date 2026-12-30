"""Someone who never saw the code: gets the request and the app, uses it like Emilio would, and says what works."""
from . import app, model as M
from .coder import USE_APP, clean_steps

SYSTEM = """You test Emilio's Android app for him. A programmer changed it because of his request. You haven't seen the code, and you don't trust it: you find out by using the app.

- UseApp does your steps in the app and tells you what each one changed, on the screen, in the drawing and in what the app saved. It goes on where you left it, or starts over with fresh.
- You also see what the same steps did before the change. That difference is what the programmer made. Is it what he asked for, all of it, and nothing else?
- To pick a thing on the board, tap it by its id, like target "t1". Its handles are at its corners and edges: drag them with "from", like {"do": "drag", "target": "t1", "from": "right", "dx": 60}.
- Try what he asked for the way he would, from start to end. Try it a second way too: on the unfolded screen, after a reopen, or on another item, whichever matters for this request.
- Things that worked before must still work. Try the one that is closest to the change.
- When a step fails because you guessed a wrong name or place, that is your mistake and not a problem of the app. Look at the screen and try again.
- Then use Verdict. A problem is only real when you saw it happen. Say which steps show it."""

VERDICT = {"type": "function", "function": {"name": "Verdict", "description": "Ends the test.", "parameters": {
    "type": "object", "required": ["asked_for", "works", "problems"], "properties": {
        "asked_for": {"type": "string", "description": "what he asked for, as things he can see or do"},
        "works": {"type": "boolean", "description": "true only when you saw every part of it work"},
        "problems": {"type": "array", "items": {"type": "string"}, "description": "each with the steps that show it and what the app did. Empty when it works"}}}}}


def test(task, work, llm, log, summary="", rounds=9, old=None):
    """Returns {works, problems, asked_for, seen}. works is None when no verdict came."""
    phone = app.Phone(work, old)
    look, wrong = phone.use([])
    messages = [{"role": "system", "content": SYSTEM},
                {"role": "user", "content": f"His request:\n{task['request']}\n\nThe programmer says: {summary or '(nothing)'}\n\nThis is the app now.\n{wrong or look}\n\nTest it now."}]
    seen, quiet = [], 0
    for n in range(rounds * 2):
        last = len(seen) >= rounds
        r = llm.chat(messages, tools=[VERDICT] if last else [USE_APP, VERDICT], think=2000, max_tokens=2500, role="tester")
        said = {"role": "assistant", "content": r["content"]}
        if r["thoughts"]:
            said["reasoning_content"] = r["thoughts"]
        if r["tool_calls"]:
            said["tool_calls"] = r["tool_calls"]
        messages.append(said)
        if not r["tool_calls"]:
            quiet += 1
            if quiet > 2:
                break
            messages.append({"role": "user", "content": "Use UseApp to try it, or Verdict when you know."})
            continue
        for c in r["tool_calls"]:
            a = c["function"]["arguments"]
            a = (M.load(a) or {}) if isinstance(a, str) else (a or {})
            if c["function"]["name"] == "Verdict":
                if not seen:
                    told = "You haven't used the app yet. Try it first."
                else:
                    problems = a.get("problems") or []
                    problems = [problems] if isinstance(problems, str) else [str(p) for p in problems if str(p).strip()]
                    works = a.get("works")
                    works = str(works).lower() == "true" if works is not None else None
                    return {"works": bool(works) and not problems, "problems": problems, "asked_for": str(a.get("asked_for", ""))[:600], "seen": seen}
            else:
                steps = clean_steps(a.get("steps"))
                told, wrong = phone.use(steps, fresh=str(a.get("fresh")).lower() == "true")
                told = wrong or told
                seen.append({"steps": steps, "told": told})
            log.append({"tool": "tester " + c["function"]["name"], "args": a, "told": told[:6000]})
            messages.append({"role": "tool", "tool_call_id": c.get("id", ""), "content": told + (f"\n\n({rounds - len(seen)} more times, then give your Verdict.)" if len(seen) >= rounds - 3 else "")})
    return {"works": None, "problems": [], "asked_for": "", "seen": seen}


def reviewer(llm_for, log):
    """For coder.Try: tests the change and returns what is wrong as text, or nothing."""
    def look(t, summary):
        v = test(t.task, t.ws.work, llm_for(), log, summary)
        t.stats.setdefault("verdicts", []).append({k: v[k] for k in ("works", "problems", "asked_for")})
        return "\n".join("- " + p for p in v["problems"])
    return look
