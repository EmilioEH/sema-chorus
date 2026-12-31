"""Whole changes, several of them, each tried at once in the app.

With the map a model starts at the right place, with the code in front of it. So it doesn't have to look around: it writes the whole
change in one go. Code puts it in, builds it, and does only the touch he talks about, in the old app and in the new one: half a minute
instead of five. The checker judges what it does. What goes wrong goes back to the model, twice at most. Then a fresh version, with
other dice."""
import re

from . import coder, model as M, tester, tour

SYSTEM = """You are Sema. You change Emilio's Android app for him, alone, on his phone. It is written in Kotlin with Jetpack Compose. He writes one short request in everyday words and can't answer questions now.
You get the place in the app he talks about and the code that runs there. You write the whole change as edits. Code puts them in, builds the app and tries it.

- Picture what he does and what he should see then. The simple, usual meaning of his words. Everything he didn't ask about stays as it is.
- Do it the way this app does such things: its colors, its shapes, its way to keep a setting.
- Small edits. old_string is one to a few whole lines, copied exactly from the code, without the line numbers. To add something, take only the one line before it as old_string, and give that same line and then the new lines as new_string. Never repeat lines that come after old_string.
- If he needs something to tap, it has to be there on the screen, with a label that says what the tap does. What goes away needs a way back.
- Imports are added for you, never write any."""

ASK = """His request:
{request}

{facts}{where}
Write the whole change now, as JSON:
"sees": what he does and what he sees then, when it is done. One or two sentences.
"look": only if you can't write it without seeing more code: up to three names of functions or classes. Else an empty list.
"edits": every edit the change needs, in order: "file" as it is written above, "old_string", "new_string". Empty only if you asked to look at something first."""

SCHEMA = {"type": "object", "additionalProperties": False, "required": ["sees", "look", "edits"], "properties": {
    "sees": {"type": "string", "minLength": 15, "maxLength": 400},
    "look": {"type": "array", "maxItems": 3, "items": {"type": "string", "maxLength": 60}},
    "edits": {"type": "array", "maxItems": 8, "items": {"type": "object", "additionalProperties": False, "required": ["file", "old_string", "new_string"], "properties": {
        "file": {"type": "string", "maxLength": 120}, "old_string": {"type": "string", "minLength": 3, "maxLength": 1500}, "new_string": {"type": "string", "maxLength": 4000}}}}}}

ODD = re.compile(r"far too much|The app crashed|FAILED|lies over|don't fit in their place|does NOT stay like that|nothing happens here any more|did exactly the same as before")


def look_up(repo, names, limit=70):
    """The code of a few names, wherever they are."""
    out = []
    for name in names[:3]:
        name = re.sub(r"[^\w.]", "", name.split("(")[0]).split(".")[-1]
        hits = [(f, d) for f in repo.kotlin(True) for d in repo.decls(f) if d["name"] == name]
        hits.sort(key=lambda x: x[1]["kind"] not in ("fun", "class", "object", "interface"))
        for f, d in hits[:2]:
            rows = repo.ws.read(f).split("\n")
            end = min(d["end"], d["start"] + limit)
            out.append(f"{f}, lines {d['start']}-{end}:\n" + "\n".join(f"{n:5}\t{rows[n - 1]}" for n in range(d["start"], end + 1)))
        if not hits:
            out.append(f"The app has nothing called {name}.")
    return "\n".join(out)


class Version:
    def __init__(self, n):
        self.n, self.files, self.told, self.odd, self.ok, self.sees, self.diff, self.rounds = n, None, "", True, False, "", "", 0
        self.yes, self.problems = False, []


def _try_out(t, old, ways, log):
    """Builds the change and does the touches. Returns (ok, what to tell the model, what was seen)."""
    said = t.builds()
    if t.built[1]:
        return False, said, ""
    loose = t.repo.loose_ends(t.change())
    if loose:
        return False, "It builds, but it is not finished: " + "; ".join(loose[:5]) + ".", ""
    try:
        r = tour.run(t.ws.work, old, only=ways)
    except ValueError as e:
        return False, "It does not build: " + str(e)[:1500], ""
    told = tour.words(r)
    log.append({"tool": "quick tour", "args": {"scripts": r.count, "differences": len(r.rows)}, "told": told})
    odd = ODD.search(told)
    return not odd and bool(r.rows), told + t.hints(told, len(r.rows)), told


def write(task, ws, start, llm_for, checker_for, brief, ways, old, log, out, most=5, fixes=2, facts=None):
    """Returns the best Version, with .yes when the checker said yes to it. out: a dict that keeps the count of things.
    Each version that does something is judged at once: what is wrong goes back while the change is fresh."""
    versions, judged = [], {}
    out["versions"] = []

    def judge(told):
        if told not in judged:
            judged[told] = tester.judge_each(task, told, checker_for())
        return judged[told]

    def look_closer(t, v):
        """What is wrong with a version that builds and does something: the touch itself, the app's own tests, then everything else in the app."""
        got = judge(v.told)
        if got["works"]:
            passed, report = t.check()
            if not passed:
                return report
            told, n = tester.look_around(ws.work, old, log)
            if n:
                v.told, got = told, judge(told)
        v.problems = got["problems"]
        if got["works"]:
            v.yes = True
            return ""
        return v.told + "\nSomeone looked at that and says it is not right yet:\n" + "\n".join("- " + p for p in v.problems)

    for n in range(most):
        v, me = Version(n + 1), llm_for()
        ws.restore(start)
        t = coder.Try(task, ws, me, log, brief=brief, old=old)
        messages = [{"role": "system", "content": SYSTEM},
                    {"role": "user", "content": ASK.format(request=task["request"], facts=t.facts(), where="".join(brief))}]
        looked, cut = 0, False
        while v.rounds <= fixes:
            r = me.chat(messages, schema=SCHEMA, max_tokens=3500, think=1500, role="draft", temperature=0.7, effort="low")
            d = M.load(r["content"])
            if not isinstance(d, dict):
                break
            messages.append({"role": "assistant", "content": r["content"]})
            if d.get("look") and not d.get("edits") and looked < 2:
                looked += 1
                messages.append({"role": "user", "content": look_up(t.repo, d["look"]) + "\n\nNow write the edits."})
                continue
            v.sees = d.get("sees") or v.sees
            if not d.get("edits") and r["thoughts"] and not cut:
                # The time to think ran out before the edits: go on from the notes instead of starting over.
                cut = True
                messages.append({"role": "user", "content": f"There is no edit in it. This is how far you had thought:\n{r['thoughts'][-2500:]}\n\nThat is enough thinking. Write the edits now."})
                continue
            refused = []
            for i, e in enumerate(d.get("edits") or [], 1):
                args = {"file_path": e.get("file", ""), "old_string": e.get("old_string", ""), "new_string": e.get("new_string", "")}
                told = t.t_edit(**args)
                log.append({"tool": "Edit", "args": args, "told": told[:3000]})
                if not told.startswith("Saved"):
                    refused.append(f"Edit {i} was not made. {told}")
            v.rounds += 1
            if not t.change():
                said = "\n".join(refused) or "There was no edit in it, so nothing changed."
            else:
                v.ok, said, v.told = (False, "", "") if refused else _try_out(t, old, ways, log)
                if v.ok:
                    said = look_closer(t, v)
                v.files, v.diff = ws.snapshot(), ws.diff()
                said = "\n".join(refused) or said
            if v.yes:
                break
            if v.ok:
                me = llm_for()  # the checker had its place
            messages.append({"role": "user", "content": f"Code put your edits in and tried them. This is still wrong:\n{said[:6000]}{t.changed_code()[:6000] if t.change() else ''}\n\nThe edits that were made are saved. Write only the edits that put it right, in the same form."})
        versions.append(v)
        out["versions"].append({"n": v.n, "yes": v.yes, "ok": v.ok, "rounds": v.rounds, "sees": v.sees, "told": v.told[:3000], "problems": v.problems, "diff": v.diff[:6000]})
        if v.yes:
            return v
    # None is right. Closest is one that does something in the app, best one that several came to on their own.
    good = [v for v in versions if v.ok]
    return max(good, key=lambda v: sum(w.told == v.told for w in good), default=None) or next((v for v in versions if v.files), None)
