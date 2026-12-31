"""Works through a job that somebody else planned (jobs.py): one small step after the other, then the tests of the job.

The planner said where and what. So a model writes one step at a time, with only the code of that place in front of it. Code builds after
every step. After the last one it uses the app the way the tests say. What fails goes back in plain words. When that doesn't help,
everything starts over with other dice."""
import re

from . import coder, draft, jobs, model as M

ASK = """{wish}

Somebody planned the work in {n} steps:
{plan}

Now write step {k}: {goal}
{change}

{where}{more}
Write this step now, as JSON:
"sees": what is different when this step is done. One sentence.
"look": only if you can't write it without seeing more code: up to three names of functions or classes. Else an empty list.
"edits": every edit this step needs: "file" as it is written above, "first_line", "first_text", "last_line", "last_text", "new_string". The texts are how those two lines start, up to the first quote mark in them. The numbers are the ones above, also after an earlier edit. Empty only if you asked to look at something first."""


REPAIR = """His wish: {wish}

The work was planned like this, and all of it is in:
{plan}

Code used the app and found:
{said}{code}

Look for the reason first. Then write only the edits that put it right, as JSON:
"sees": what will be different. One sentence.
"look": only if you can't write it without seeing more code: up to three names of functions or classes. Else an empty list.
"edits": "file" as it is written above, "first_line", "first_text", "last_line", "last_text", "new_string". The texts are how those two lines start, up to the first quote mark in them."""


def _spans(text):
    return [tuple(map(int, s.split("-"))) for s in re.findall(r"\d+-\d+", str(text))]


def moved(before, after, line):
    """Where a line of the first version of a file is now."""
    import difflib
    a, b = before.split("\n"), after.split("\n")
    for tag, i1, i2, j1, j2 in difflib.SequenceMatcher(None, a, b, autojunk=False).get_opcodes():
        if i1 < line <= i2:
            return j1 + (line - i1) if tag == "equal" else min(j2, j1 + (line - i1)) or 1
    return min(line, len(b))


def places(ws, start_text, step, room=6):
    """The lines of a step, where they are now: [(first, last)]."""
    text, out = ws.read(step["file"]), []
    for a, b in sorted(_spans(step["lines"])):
        lo = max(1, moved(start_text, text, a) - room, out[-1][1] + 1 if out else 1)
        hi = min(text.count("\n") + 1, moved(start_text, text, b) + room)
        if hi >= lo:
            out.append((lo, hi))
    return out


def code_of(ws, start_text, step, room=6):
    """The code a step is about, with the line numbers it has now."""
    rows = ws.read(step["file"]).split("\n")
    return "\n".join(f"{step['file']}, lines {lo}-{hi}:\n" + "\n".join(f"{n:5}\t{rows[n - 1]}" for n in range(lo, hi + 1)) for lo, hi in places(ws, start_text, step, room))


def one_step(t, llm_for, ask, log, fixes=4, within=None):
    """Lets the model write until it builds. Returns what is still wrong, or ''. ask() is the question with the code as it is now.
    Every answer is written from a clean page: with its own wrong answer in front of it, a small model writes the same thing again."""
    seen, wrong, looked, said, me = "", "", 0, "It never wrote an edit.", llm_for()
    for _ in range(fixes + 3):
        r = me.chat([{"role": "system", "content": draft.SYSTEM}, {"role": "user", "content": ask() + seen + wrong}],
                    schema=draft.SCHEMA, max_tokens=3500, think=900, role="step", temperature=0.7, effort="low")
        d = M.load(r["content"])
        if not isinstance(d, dict):
            wrong, said = "\n\n" + draft.AGAIN, "It wrote nothing that can be read."
        elif d.get("look") and not d.get("edits") and looked < 2:
            looked += 1
            seen += "\n\nYou asked to see this:\n" + draft.look_up(t.repo, d["look"]) + "\nNow write the edits."
            continue
        elif not d.get("edits"):
            wrong = f"\n\nYou already thought about it:\n{r['thoughts'][-2000:]}\n\nThat is enough thinking. Write the edits now." if r["thoughts"] else ""
        else:
            before = t.change()
            refused = draft.put_in(t, d["edits"], log, within and within())
            changed = t.change() != before
            if changed:
                said = t.builds()
                if not t.built[1]:
                    return ""
                wrong = f"\n\nPart of this is already in the code above, but the app does not build:\n{said[:3000]}\nWrite only the edits that put it right."
            else:
                said = "\n".join(refused) or "Nothing changed." + (" Only the lines you were shown belong to this step." if within else "")
                wrong = f"\n\nAn earlier answer could not be used:\n{said[:2500]}"
        fixes -= 1
        if fixes < 0:
            break
    return said


def work(job, task, ws, start, llm_for, old, log, out, most=3, repairs=4):
    """Returns True when every test of the job holds and the app's own tests too."""
    wrong = jobs.problems(job)
    if wrong:
        raise ValueError("The job can't be done like this: " + " ".join(wrong))
    plan = "\n".join(f"{i}. {s['goal']}" for i, s in enumerate(job["steps"], 1))
    out["rounds"], best = [], (-1, None)
    for n in range(most):
        ws.restore(start)
        first = {s["file"]: ws.read(s["file"]) for s in job["steps"]}
        rec = {"n": n + 1, "steps": [], "tests": []}
        out["rounds"].append(rec)
        t = coder.Try(task, ws, None, log, old=old)
        stuck = ""
        for k, s in enumerate(job["steps"], 1):
            more = "\n" + draft.look_up(t.repo, s["also"]) + "\n" if s.get("also") else ""
            stuck = one_step(t, llm_for, lambda: ASK.format(wish=f"His wish: {job['wish']}", n=len(job["steps"]), plan=plan, k=k, goal=s["goal"], change=s.get("change", ""),
                                                            where="The code there, as it is now:\n" + code_of(ws, first[s["file"]], s) + "\n", more=more),
                             log, within=lambda: {s["file"]: places(ws, first[s["file"]], s)})
            rec["steps"].append(stuck or "done")
            if stuck:
                break
        for r in range(repairs + 1):
            if stuck:
                break
            fine, all_, said = jobs.run(job, ws.work, old)
            if fine == all_:
                passed, report = t.check()
                if passed:
                    log.append({"tool": "job tests", "args": {"hold": fine, "of": all_}, "told": "all hold"})
                    rec["tests"].append([fine, all_, ""])
                    out["works"] = True
                    return True
                said = report[:3000]
            log.append({"tool": "job tests", "args": {"hold": fine, "of": all_}, "told": said})
            rec["tests"].append([fine, all_, said[:2000]])
            if fine > best[0]:
                best = (fine, ws.snapshot())
            if r == repairs:
                break
            if one_step(t, llm_for, lambda: REPAIR.format(wish=job["wish"], plan=plan, said=said[:5000], code=t.changed_code()[:9000]), log, fixes=3):
                ws.restore(best[1])  # a repair that doesn't build is thrown away
        rec["diff"] = ws.diff()[:9000]
    if best[1]:
        ws.restore(best[1])
    out["works"] = False
    return False
