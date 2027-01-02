"""The night shift itself: work out what he means, try, let someone else use the result, and try again until it holds.

Every step is a fresh, short conversation. Code decides when a step is over, never the model that did it.
"""
import json
import pathlib
import re
import time

from . import app, atlas, coder, draft, examples, guide, model as M, planned, tester
from .run import Live

SPEC_SCHEMA = {"type": "object", "additionalProperties": False, "required": ["now", "after", "same"], "properties": {
    "now": {"type": "string"},
    "after": {"type": "array", "minItems": 1, "maxItems": 6, "items": {"type": "string"}},
    "same": {"type": "array", "maxItems": 4, "items": {"type": "string"}}}}

SPEC_ASK = """Emilio wants a change to his Android app. He uses it on a foldable phone, folded and unfolded. He wrote:
{request}

This is what his app shows right now:
{screen}

Don't think about code. Think about him holding the phone. Work out what he means, the simple and usual way.
Answer as JSON:
- "now": one sentence on what happens today that he wants different.
- "after": the things he can see or do once it's done, each one short sentence that can be tried in the app: what he taps and what he then sees. Include how he gets back, and what is remembered, when his words ask for it. Leave out anything his words don't ask for.
- "same": what is closest to this and must keep working as it does now."""


def understand(task, work, llm):
    got, wrong = app.play(work, [[]])
    screen = wrong or app.tell([], got[0] if got else [])
    r = llm.chat([{"role": "user", "content": SPEC_ASK.format(request=task["request"], screen=screen)}], max_tokens=900, think=3000, schema=SPEC_SCHEMA, role="spec", temperature=0.6)
    d = M.load(r["content"])
    if not isinstance(d, dict) or not d.get("after"):
        return "", None
    text = "When it is done:\n" + "\n".join(f"- {a}" for a in d["after"])
    if d.get("same"):
        text += "\nStays as it is:\n" + "\n".join(f"- {a}" for a in d["same"])
    return text + "\n\n", d


def run(task, ws, start, server, names, seconds, seed, options, on_try=None):
    """Returns {tries, picked, spec, log}. Stops early when a try holds up twice."""
    t0, log = time.time(), Live(options.get("live"))
    guide.use(options.get("guide"))
    stop = t0 + seconds
    calls = 0

    def llm(name, tag=0, minutes=None):
        nonlocal calls
        calls += 1
        return M.Model(server.use(name), M_CFG[name], name, min(stop, time.time() + minutes * 60) if minutes else stop, log, seed=seed + 17 * calls + tag)

    M_CFG = server.models
    out = {"tries": [], "picked": None, "log": log}
    spec, notes = "", ""
    if options.get("spec"):
        spec, out["spec"] = understand(task, ws.work, llm(names[0]))
    if options.get("examples") and task.get("bare"):
        found = examples.similar(task["bare"], task["start_commit"], task["request"] + " " + spec)
        if found:
            notes = "Past changes to this app that may help. They show how this app does things:\n" + "\n\n".join(found) + "\n"
    brief, ways = ("", ""), []
    job = json.loads(pathlib.Path(options["job"]).read_text()) if options.get("job") else None  # the plan and the tests of somebody else (jobs.py)
    if job:
        task["takes_away"] = " ".join(x for text in [job["wish"], *(s["goal"] + ". " + s.get("change", "") for s in job["steps"])] for x in re.split(r"(?<=[.;])\s+", text)
                                      if re.search(r"\b(?:take out|take away|remove|delete|drop|get rid of|gone|no longer|not needed|isn't needed)\b", x, re.I))
    if options.get("atlas") and options.get("old") and not job:
        # Code uses the app as it is and draws a map of it, a model points at the place he means, and the coder starts there.
        chart = atlas.draw(ws.work, options["old"], log, options.get("chart"))
        if chart:
            out["picked_ways"] = d = {"ways": [], "part": ""} if options.get("find") else options.get("ways") or atlas.pick(chart, task["request"], llm(options.get("checker") or names[0]))
            brief, ways = atlas.brief(chart, d), atlas.scripts(chart, d)
    look = None
    if options.get("find") and not job:  # a search through all the code finds the place, the map only says how to get there in the app
        from . import finder
        from .repo import Project
        ws.original = dict(start)
        places, look, today = finder.find(Project(ws), task["request"], llm(options.get("checker") or names[0]), log)
        out["found"] = places
        if places:
            near = atlas.touching(chart, places) if options.get("atlas") and options.get("old") and chart else []
            brief, ways = finder.brief(Project(ws), places, today), atlas.scripts(chart, {"ways": near}) if near else []
        elif options.get("atlas") and options.get("old") and chart:
            d = atlas.pick(chart, task["request"], llm(options.get("checker") or names[0]))
            brief, ways = atlas.brief(chart, d), atlas.scripts(chart, d)
    past = examples.Past(task["bare"], task["start_commit"]) if options.get("past") and task.get("bare") else None
    failed = []
    best = None
    for n in range(options.get("tries", 40)):
        if stop - time.time() < 25 * 60 and out["tries"]:
            break
        maker = names[n % len(names)]
        checker = options.get("checker") or names[(n + 1) % len(names)]
        ws.restore(start)
        ws.original = dict(start)
        said = notes
        if failed:
            said += "Earlier tries at this did not work. Don't make the same mistakes:\n" + "\n".join(failed[-3:]) + "\n"
        rec = {"maker": maker, "checker": checker, "n": n + 1, "at": round(time.time() - t0)}
        me = llm(maker, minutes=options.get("try_minutes", 120))
        t = coder.Try(task, ws, me, log, spec=spec, notes=said, limit=options.get("limit", 26_000), past=past, old=options.get("old"), brief=brief)
        try:
            if options.get("resume") and n == 0:  # go on from the edits of an earlier log, to test what comes after them
                note = ""
                for l in json.loads(pathlib.Path(options["resume"]).read_text()):
                    if l.get("tool") in ("Edit", "Write"):
                        t.do(l["tool"], l["args"])
                    if l.get("role") == "note":
                        note = coder.note_text(M.load(l["said"]))
                rec["end"] = "went on from " + options["resume"]
                if options.get("go_on"):
                    t.extra = "\n\nYou already worked on this.\nYour note:\n" + note + "\n\nYour change so far:\n" + t.change() + "\n\nThe last check said: " + t.t_check() + t.changed_code()
                    t.stats["restarts"] += 1
                    rec["end"] = t.run()
            elif job:
                fine = planned.work(job, task, ws, start, [lambda m=m: llm(m, minutes=60) for m in dict.fromkeys([maker, checker])], options["old"], log, rec, most=options.get("over", 6))
                t.summary = job["wish"]
                rec["end"] = "every test of the job holds" if fine else "some tests of the job fail"
            elif options.get("drafts") and brief[0]:
                if options.get("plan"):
                    v = draft.by_plan(task, ws, start, [lambda: llm(maker, minutes=60), lambda: llm(checker, minutes=60)], lambda: llm(checker), brief, ways, options["old"], log, rec, most=options["drafts"], look=look,
                                      given=json.loads(pathlib.Path(options["given"]).read_text()) if options.get("given") else None)
                else:
                    v = draft.write(task, ws, start, lambda: llm(maker, minutes=60), lambda: llm(checker), brief, ways, options["old"], log, rec, most=options["drafts"])
                ws.restore(v.files if v else start)
                rec["draft"] = {"n": v.n, "yes": v.yes, "ok": v.ok} if v else None
                me = llm(maker, minutes=options.get("try_minutes", 120))
                t = coder.Try(task, ws, me, log, spec=spec, notes=said, limit=options.get("limit", 26_000), past=past, old=options.get("old"), brief=brief)
                passed, report = t.check() if v else (False, "")
                if v and v.yes and passed:
                    t.summary, rec["end"] = v.sees, "a version that works"
                elif options.get("plan"):  # the closest one, said as it is: hours of small edits never got one right
                    t.summary, rec["end"] = v.sees if v else "", "no version was right, this is the closest one"
                else:
                    if v:
                        t.extra = ("\n\nYou already worked on this.\n\nYour change so far:\n" + t.change()[:9000] + "\n\nThe last check said: " + report[:2500]
                                   + ("\nWhat he would notice:\n" + v.told[:4000] if v.told else "") + ("\nWhat is wrong with that:\n" + "\n".join("- " + p for p in getattr(v, "problems", [])) if not v.yes else "") + t.changed_code())
                        t.stats["restarts"] += 1
                    rec["end"] = t.run()
            else:
                rec["end"] = t.run()
        except M.OutOfTime:
            rec["end"] = "out of time"
        except Exception as e:
            rec["end"] = f"the rig broke: {type(e).__name__}: {e}"[:300]
        rec["fell_back"] = coder.keep_best(t)
        rec["files"] = ws.snapshot()
        rec["diff"] = ws.diff()
        rec["summary"], rec["stats"] = getattr(t, "summary", ""), t.stats
        rec["verdicts"] = []
        if rec["diff"] and rec["fell_back"] != "does not work":
            # Somebody else tests it. What they find goes back once or twice, while the change is still fresh.
            rounds = 1 if options.get("plan") else options.get("rounds", 3)
            for round_ in range(rounds):
                try:
                    found = tester.look_around(ws.work, options.get("old"), log)
                    v = tester.test({**task, "request": task["request"] + ("\n\n" + spec if spec else "")}, ws.work, llm(checker), log, rec["summary"], old=options.get("old"), found=found, diff=ws.diff() if options.get("find") else "")
                except M.OutOfTime:
                    break
                rec["verdicts"].append({k: v[k] for k in ("works", "problems", "asked_for")} | {"by": checker, "round": round_})
                if v["works"] or stop - time.time() < 20 * 60 or round_ + 1 >= rounds or not v["problems"]:
                    break
                fix = coder.Try(task, ws, llm(maker, minutes=60), log, spec=spec, limit=options.get("limit", 26_000), past=past, old=options.get("old"), max_turns=45, brief=(brief[0], ""),
                                notes=said + f"You already made this change:\n{ws.diff()[:9000]}\n\nSomeone used the app and found:\n" + "\n".join("- " + p for p in v["problems"]) + "\nFix that. Look for the real cause first.\n")
                before = ws.snapshot()
                fix.extra = fix.changed_code()
                try:
                    fix.run()
                except M.OutOfTime:
                    pass
                except Exception as e:
                    rec["fix_error"] = str(e)[:300]
                if coder.keep_best(fix) == "does not work":
                    ws.restore(before)
                    break
                rec["files"], rec["diff"] = ws.snapshot(), ws.diff()
        last = rec["verdicts"][-1] if rec["verdicts"] else None
        good = bool(last and last["works"])
        if good and not options.get("checker") and stop - time.time() > 15 * 60:
            # A second look by the other pair of eyes, because one yes is easily wrong.
            try:
                v = tester.test({**task, "request": task["request"] + ("\n\n" + spec if spec else "")}, ws.work, llm(maker if maker != checker else names[0], 5), log, rec["summary"], old=options.get("old"), found=found, diff=ws.diff() if options.get("find") else "")
                rec["verdicts"].append({k: v[k] for k in ("works", "problems", "asked_for")} | {"by": maker, "round": "second look"})
            except M.OutOfTime:
                pass
        yes = sum(1 for v in rec["verdicts"][-2:] if v["works"])
        if good and options.get("checker"):
            yes = 2  # a checker of its own already answered every question at least twice
        if job and rec.get("works"):
            yes = 2  # the tests that came with the plan decide
        rec["rank"] = [yes, 0 if not rec["diff"] or rec["fell_back"] == "does not work" else 1, -len((last or {}).get("problems") or [])]
        rec["seconds"] = round(time.time() - t0 - rec["at"])
        out["tries"].append(rec)
        if best is None or rec["rank"] > best["rank"]:
            best = rec
            out["picked"] = rec["n"]
        if on_try:
            on_try(out)
        if yes >= 2 and not options.get("keep_going"):
            break
        problems = [p for v in rec["verdicts"] for p in v["problems"]][-3:]
        failed.append(f"- One try: {(rec['summary'] or 'it never got finished')[:200]}. What was wrong: {'; '.join(problems)[:500] or rec['end']}")
    return out


def dump(x):
    return json.dumps(x, indent=1)
