"""Arm B: the team from the design document.

Architect (two plans when the job is big, the judge picks) -> one builder per
step, which may only touch the files it owns -> real checks -> two fix ideas
when stuck -> referee -> a reviewer with fresh eyes and one round of fixes.
One model plays every part, one after the other.
"""
import json
import re

from . import app_driver, prompts as P
from .actions import apply, has_app_actions, has_lookups, parse
from .checks import BuildGuard, signature, visible

MAX_CALLS = 15
MAX_CALLS_ANDROID = 18
MAX_PLAN_LOOKUPS = 6
MAX_FIX_ROUNDS = 5
EXTRA_FILES = 3
CONTEXT_CHARS = 38_000


class Board:
    """The team whiteboard: short posts, only ever added to."""

    def __init__(self):
        self.posts = []

    def post(self, who, kind, text):
        self.posts.append({"who": who, "kind": kind, "text": text})

    def text(self, last=12):
        return "\n".join(f"[{p['who']}] {p['text']}" for p in self.posts[-last:]) or "(empty)"


def load_json(text):
    text = re.sub(r"^\s*```\w*\n|\n?```\s*$", "", text.strip())
    try:
        return json.loads(text)
    except json.JSONDecodeError:
        return None


def _step_check(passed, report, later_files, has_later, clean_fn):
    """Treats missing files owned by later steps as expected while building an earlier step."""
    if passed:
        return True, report
    if report.startswith("There is no index.html yet") and has_later:
        return True, report
    if later_files and report.startswith("The page opened with problems:\n"):
        remaining = []
        for line in report.splitlines()[1:]:
            m = re.match(r"^- missing file:\s*/?([^\s?#]+)", line.strip())
            if m and clean_fn(m.group(1).lstrip("/")) in later_files:
                continue
            remaining.append(line)
        if not remaining:
            return True, "The page opened with no errors (files owned by later steps are not created yet)."
        return False, "The page opened with problems:\n" + "\n".join(remaining)
    return False, report


class Team:
    def __init__(self, task, ws, llm, keep_good, planner_llm=None, builder_llm=None, checker_llm=None):
        self.task, self.ws, self.llm, self.keep_good = task, ws, llm, keep_good
        self.planner_llm = planner_llm or llm
        self.builder_llm = builder_llm or llm
        self.checker_llm = checker_llm or llm
        self.board = Board()
        self.stats = {"steps": 0, "plans": 0, "fix_votes": 0, "scope_requests": 0, "scope_refused": 0,
                      "referee": [], "review_problems": 0, "steps_failed": 0, "build_reverts": 0}

    # ---- architect ----

    def _explore_for_plan(self):
        """Lets the Architect run read-only lookup tags on large Android repos before planning."""
        sys_msg = {"role": "system", "content": P.ARCHITECT.format(env=P.env(self.task)) + "\n\n" + P.LOOKUP_HELP}
        msgs = [sys_msg, {"role": "user", "content": (
            f"The request:\n{self.task['request']}\n\n{P.show_files(self.ws)}\n\n"
            "First inspect the files you need using lookup tags. When you have enough context to write the plan, reply with <done/>."
        )}]
        for _ in range(MAX_PLAN_LOOKUPS):
            text, _ = self.planner_llm.chat("architect explore", msgs, max_tokens=1000, think=0, temperature=0.3)
            actions, done, _ = parse(text)
            read_actions = [a for a in actions if a[0] in ("list", "search", "read")]
            if not read_actions:
                break
            notes, _ = apply(self.ws, read_actions)
            msgs.append({"role": "assistant", "content": text})
            msgs.append({"role": "user", "content": "\n\n".join(notes)[:12_000] + ("\n\nReady to plan?" if done else "")})
            if done:
                break
        return msgs

    def plan(self):
        if self.task["kind"] == "android":
            ask = self._explore_for_plan() + [{"role": "user", "content": "Write the plan now."}]
        else:
            ask = [{"role": "system", "content": P.ARCHITECT.format(env=P.env(self.task))},
                   {"role": "user", "content": P.ARCHITECT_ASK.format(
                       request=self.task["request"], files=P.show_files(self.ws), board="")}]
        a = self._one_plan(ask, "architect A", 0.5)
        big = a is not None and self.task["size"] != "small" and len(a["steps"]) > 1
        chosen = a
        if big or a is None:
            b = self._one_plan(ask, "architect B", 0.9)
            chosen = a or b
            if a and b:
                pa, pb = self.planner_llm.score_options("judge", P.JUDGE_PLAN.format(request=self.task["request"]),
                                                        [json.dumps(a, indent=1), json.dumps(b, indent=1)])
                chosen = a if pa >= pb else b
                self.board.post("Judge", "verdict", f"Plan {'A' if pa >= pb else 'B'} ({max(pa, pb):.0%} sure)")
        if chosen is None:
            chosen = {"contracts": "", "steps": [{
                "title": "The whole request", "files": self.ws.files() or ["index.html", "app.js", "style.css"],
                "what_to_do": self.task["request"], "done_when": ["Everything in the request works"]}]}
            self.board.post("Architect", "plan", "No usable plan was written, so it is one step.")
        self.stats["steps"] = len(chosen["steps"])
        def _fmt_files(flist):
            return ", ".join(flist[:8]) + (", ..." if len(flist) > 8 else "")
        self.board.post("Architect", "plan", "Steps: " + "; ".join(
            f"{i + 1}. {s['title']} ({_fmt_files(s['files'])})" for i, s in enumerate(chosen["steps"])))
        return chosen

    def _one_plan(self, ask, who, temperature):
        self.stats["plans"] += 1
        text, _ = self.planner_llm.chat(who, ask, max_tokens=1800, think=1500, temperature=temperature, schema=P.PLAN_SCHEMA)
        plan = load_json(text)
        if not isinstance(plan, dict) or not plan.get("steps"):
            return None
        for s in plan["steps"]:
            s["files"] = [f for f in (self.ws.clean(f) for f in s.get("files", [])) if f]
        plan["steps"] = [s for s in plan["steps"] if s["files"]][:8]
        return plan if plan["steps"] else None

    # ---- builder, tester, referee ----

    def build(self, plan, n):
        step = plan["steps"][n]
        owned, extra = set(step["files"]), []
        later_files = {
            cleaned
            for later in plan["steps"][n + 1:]
            for cleaned in (self.ws.clean(f) for f in later.get("files", []))
            if cleaned
        }
        has_later = n + 1 < len(plan["steps"])
        is_android = self.task["kind"] == "android"
        max_calls = MAX_CALLS_ANDROID if is_android else MAX_CALLS

        def scope(path):
            if path in extra:
                return True
            if len(extra) < EXTRA_FILES:
                extra.append(path)
                self.stats["scope_requests"] += 1
                self.board.post("Builder", "scope", f"Step {n + 1} also needs {path}")
                return True
            self.stats["scope_refused"] += 1
            return False

        before = self.ws.snapshot()
        guard = BuildGuard(self.ws, self.task)
        step_good = None
        done_when = "\n".join("- " + d for d in step["done_when"])
        system = {"role": "system", "content": P.system(P.BUILDER, self.task)}

        def fresh(note=""):
            return [system, {"role": "user", "content": P.BUILDER_ASK.format(
                request=self.task["request"], board=self.board.text(), n=n + 1, total=len(plan["steps"]),
                title=step["title"], what=step["what_to_do"], contracts=plan.get("contracts", ""),
                owned=", ".join(sorted(owned)), done_when=done_when, files=P.show_files(self.ws)) + note}]

        messages = fresh()
        calls = rounds = idle = fails = 0
        think = 1500
        polished, last_sig, passed, fine, report = False, None, None, False, ""
        while calls < max_calls:
            text, finish = self.builder_llm.chat(f"builder step {n + 1}", messages, think=think)
            think = 0
            calls += 1
            actions, done, problems = parse(text)
            notes, changed = apply(self.ws, actions, owned, scope)
            looked_up = has_lookups(actions)
            if finish == "length":
                problems.append(P.CUT)
            idle = 0 if (changed or looked_up) else idle + 1
            revert_note = ""
            should_check = changed or (passed is None and not is_android and not looked_up) or (done and passed is None)
            if should_check:
                passed, raw_report = visible(self.task, self.ws.work)
                self.keep_good(passed)
                fine, report = _step_check(passed, raw_report, later_files, has_later, self.ws.clean)
                if fine and changed:
                    step_good = self.ws.snapshot()
                if changed:
                    reverted, revert_note = guard.handle(fine, report)
                    if reverted:
                        self.stats["build_reverts"] += 1
                fails = 0 if fine else fails + 1
                if fails and fails % 2 == 0:
                    think = 1500
            messages.append({"role": "assistant", "content": text})

            if fine and (done or idle >= 2) and finish != "length":
                verdict = self._referee(step, before, report)
                if verdict in (1, 2) and not polished:
                    polished = True
                    if verdict == 2:
                        think = 1500
                        messages.append({"role": "user", "content":
                            "The referee thinks this step missed the mark or took the wrong approach. "
                            "Re-check every point in 'It is done when' against your files, fix what is wrong, "
                            "then write <done/>."})
                    else:
                        messages.append({"role": "user", "content": P.POLISH})
                    continue
                self.board.post("Tester", "checkpoint", f"Step {n + 1} works: {step['title']}")
                return True
            if not fine and changed:
                rounds += 1
                sig = signature(report)
                self.board.post("Tester", "defect", report[:200])
                if rounds > MAX_FIX_ROUNDS:
                    break
                if sig == last_sig:
                    vote_msg = [report] + ([revert_note] if revert_note else []) + [self._fix_vote(messages, report)]
                    messages.append({"role": "user", "content": "\n".join(notes + vote_msg)})
                    last_sig = None
                    continue
                last_sig = sig
            if idle >= 3:
                break
            extra_msg = ([report] + ([revert_note] if revert_note else [])) if (changed or done) else ([] if looked_up else [P.NOTHING])
            messages.append({"role": "user", "content": "\n".join(notes + problems + extra_msg)})
            if sum(len(m["content"]) for m in messages) > CONTEXT_CHARS:
                messages = fresh(f"\n\nYou already started. The files above are the work so far.\n"
                                 f"Result of running the project: {report}")
        # Do not leave broken edits behind for the next step to build on top of.
        self.ws.restore(step_good if step_good is not None else before)
        restored_ok, _ = visible(self.task, self.ws.work)
        self.keep_good(restored_ok)
        self.stats["steps_failed"] += 1
        self.board.post("Tester", "stuck", f"Step {n + 1} did not pass (reverted): {report[:180]}")
        return False

    def _fix_vote(self, messages, report):
        """Two ideas, the judge picks one."""
        self.stats["fix_votes"] += 1
        ask = messages + [{"role": "user", "content": report + "\n\n" + P.FIX_IDEA}]
        ideas = [self.builder_llm.chat(f"fix idea {name}", ask, max_tokens=700, think=1000, temperature=t)[0]
                 for name, t in (("A", 0.4), ("B", 1.0))]
        pa, pb = self.builder_llm.score_options("judge", P.JUDGE_FIX.format(problem=report), ideas)
        self.board.post("Judge", "verdict", f"Fix idea {'A' if pa >= pb else 'B'} ({max(pa, pb):.0%} sure)")
        return "The team picked this idea. Do it now:\n" + (ideas[0] if pa >= pb else ideas[1])

    def _referee(self, step, before, report):
        probs = self.checker_llm.score_options("referee", P.REFEREE.format(
            title=step["title"], done_when="\n".join("- " + d for d in step["done_when"]),
            diff=self.ws.diff(before)[:12000], check=report), P.REFEREE_OPTIONS)
        pick = max(range(3), key=lambda i: probs[i])
        self.stats["referee"].append(["complete", "polish", "stuck"][pick])
        return pick

    # ---- reviewer ----

    def review(self, plan):
        passed, report = visible(self.task, self.ws.work)
        before_review = self.ws.snapshot() if passed else None
        text, _ = self.checker_llm.chat("reviewer", [
            {"role": "system", "content": P.REVIEWER.format(env=P.env(self.task))},
            {"role": "user", "content": P.REVIEWER_ASK.format(
                request=self.task["request"], steps="\n".join("- " + s["title"] for s in plan["steps"]),
                check=report, files=P.show_files(self.ws))}],
            max_tokens=1200, think=1500, schema=P.REVIEW_SCHEMA)
        problems = (load_json(text) or {}).get("problems") or []
        self.stats["review_problems"] = len(problems)
        if not problems and passed:
            self.board.post("Reviewer", "verdict", "No problems found.")
            return
        listed = "\n".join(f"- {p.get('file', '')}: {p.get('problem', '')}" for p in problems)
        if not passed:
            listed += f"\n- {report}"
        self.board.post("Reviewer", "defect", listed[:600])
        messages = [{"role": "system", "content": P.system(P.SOLO, self.task)},
                    {"role": "user", "content": P.FIX_ALL_ASK.format(
                        request=self.task["request"], files=P.show_files(self.ws), problems=listed)}]
        think = 1500
        fails = 0
        guard = BuildGuard(self.ws, self.task)
        for _ in range(6):
            text, finish = self.builder_llm.chat("final fix", messages, think=think)
            think = 0
            actions, done, notes_p = parse(text)
            notes, changed = apply(self.ws, actions)
            revert_note = ""
            if changed:
                passed, report = visible(self.task, self.ws.work)
                self.keep_good(passed)
                reverted, revert_note = guard.handle(passed, report)
                if reverted:
                    self.stats["build_reverts"] += 1
                fails = 0 if passed else fails + 1
                if fails and fails % 2 == 0:
                    think = 1500
            if (done and passed and finish != "length") or not changed:
                break
            extra = [report] + ([revert_note] if revert_note else [])
            messages += [{"role": "assistant", "content": text},
                         {"role": "user", "content": "\n".join(notes + notes_p + extra)}]
        if not passed and before_review is not None:
            self.ws.restore(before_review)
            self.keep_good(True)
            self.board.post("Tester", "revert", "Final fix broke the working build; kept the pre-review version.")


    def app_check(self, checklist=None, max_actions=app_driver.MAX_APP_ACTIONS):
        """Steps 1-3 of the app-running checker: plan checklist from request alone, drive app, grade with evidence."""
        if checklist is None:
            plan_txt, _ = self.checker_llm.chat(
                "checker plan",
                [
                    {"role": "system", "content": P.APP_CHECK_PLAN_SYS},
                    {"role": "user", "content": P.APP_CHECK_PLAN_ASK.format(request=self.task["request"])},
                ],
                max_tokens=500, think=500, schema=P.CHECKLIST_SCHEMA,
            )
            parsed = (load_json(plan_txt) or {}).get("checks") or []
            checklist = [str(c).strip() for c in parsed if str(c).strip()][:6]
            if not checklist:
                checklist = [self.task["request"]]

        listed = "\n".join(f"{i + 1}. {c}" for i, c in enumerate(checklist))
        actions_used = 0
        startup_error = None
        messages = [{"role": "system", "content": P.APP_CHECK_USE_SYS.format(app_help=P.APP_HELP)}]
        session = None
        try:
            session = app_driver.open_session(self.task, self.ws.work, max_actions=max_actions)
            messages.append({
                "role": "user",
                "content": P.APP_CHECK_USE_ASK.format(checklist=listed, screen=session.last_screen),
            })
            while actions_used < max_actions:
                reply, _ = self.checker_llm.chat("checker use", messages, max_tokens=300, think=0, temperature=0.2)
                actions, done, _ = parse(reply)
                app_acts = [a[1] for a in actions if a[0] == "app"]
                if done and not app_acts:
                    break
                if not app_acts:
                    messages.append({"role": "assistant", "content": reply})
                    messages.append({"role": "user", "content": "Send ONE <app .../> tag to interact with the app, or <done/> to finish."})
                    if len(messages) > 6 and sum(len(m["content"]) for m in messages) > CONTEXT_CHARS:
                        break
                    continue
                feedback = session.act(app_acts[0])
                actions_used = session.actions_used
                messages.append({"role": "assistant", "content": reply})
                remaining = max_actions - actions_used
                suffix = f"\n\n({remaining} action(s) remaining.)" if remaining > 0 else "\n\nAction limit reached. Write your final results next."
                messages.append({"role": "user", "content": feedback + suffix})
                if done or remaining <= 0:
                    break
        except app_driver.AppSessionError as exc:
            startup_error = str(exc)
            messages.append({"role": "user", "content": startup_error})
        finally:
            if session is not None:
                session.close()

        messages.append({"role": "user", "content": P.APP_CHECK_REPORT_ASK.format(checklist=listed)})
        report_txt, _ = self.checker_llm.chat(
            "checker report", messages, max_tokens=900, think=500, schema=P.APP_CHECK_RESULTS_SCHEMA,
        )
        raw_results = (load_json(report_txt) or {}).get("results") or []
        results = []
        for idx, item in enumerate(raw_results):
            if not isinstance(item, dict):
                continue
            chk = str(item.get("check", "")).strip() or (checklist[idx] if idx < len(checklist) else "")
            status = str(item.get("status", "couldnt_check")).strip().lower()
            evidence = str(item.get("evidence", "")).strip()
            if status not in ("works", "broken", "couldnt_check"):
                status = "couldnt_check"
            if status == "broken" and len(evidence) < 5:
                status = "couldnt_check"
            results.append({"check": chk, "status": status, "evidence": evidence})
        if not results:
            reason = startup_error or "Checker returned no graded results."
            results = [{"check": c, "status": "couldnt_check", "evidence": reason[:200]} for c in checklist]

        works = sum(1 for r in results if r["status"] == "works")
        broken = sum(1 for r in results if r["status"] == "broken")
        couldnt = sum(1 for r in results if r["status"] == "couldnt_check")
        return {
            "checklist": checklist,
            "actions_used": actions_used,
            "startup_error": startup_error,
            "works": works,
            "broken": broken,
            "couldnt_check": couldnt,
            "results": results,
        }

    def review_with_app(self):
        """Steps 1-5 of the app-running checker: check live app + existing tests, send broken items back at most twice."""
        checklist = None
        total_actions = 0
        rounds = 0
        last_check = None
        for attempt in range(3):
            rounds = attempt + 1
            chk = self.app_check(checklist=checklist)
            checklist = chk["checklist"]
            total_actions += chk["actions_used"]
            passed, test_report = visible(self.task, self.ws.work)
            self.keep_good(passed)
            last_check = chk
            broken_items = [r for r in chk["results"] if r["status"] == "broken"]
            if not broken_items and passed:
                self.board.post("Reviewer", "verdict", f"App check round {rounds}: {chk['works']} works, {chk['couldnt_check']} couldn't check.")
                break
            lines = [f"- {r['check']}: {r['evidence']}" for r in broken_items]
            if not passed:
                lines.append(f"- Existing tests: {test_report}")
            listed = "\n".join(lines)
            self.board.post("Reviewer", "defect", listed[:600])
            if attempt >= 2:
                break
            before_fix = self.ws.snapshot() if passed else None
            messages = [
                {"role": "system", "content": P.system(P.BUILDER, self.task)},
                {"role": "user", "content": P.APP_FIX_ASK.format(
                    request=self.task["request"], files=P.show_files(self.ws), problems=listed)},
            ]
            think = 1500
            guard = BuildGuard(self.ws, self.task)
            for _ in range(6):
                text, finish = self.builder_llm.chat(f"app fix {rounds}", messages, think=think)
                think = 0
                actions, done, notes_p = parse(text)
                notes, changed = apply(self.ws, actions)
                looked_up = has_lookups(actions)
                revert_note = ""
                if changed:
                    passed, test_report = visible(self.task, self.ws.work)
                    self.keep_good(passed)
                    reverted, revert_note = guard.handle(passed, test_report)
                    if reverted:
                        self.stats["build_reverts"] += 1
                if (done and passed and finish != "length") or (not changed and not looked_up):
                    break
                extra = ([test_report] + ([revert_note] if revert_note else [])) if changed else ([] if looked_up else [P.NOTHING])
                messages += [
                    {"role": "assistant", "content": text},
                    {"role": "user", "content": "\n".join(notes + notes_p + extra)},
                ]
            if not passed and before_fix is not None:
                self.ws.restore(before_fix)
                self.keep_good(True)
                self.board.post("Tester", "revert", "App-check fix broke existing tests; reverted to previous working version.")

        self.stats["app_check"] = {
            "checklist": last_check["checklist"],
            "rounds": rounds,
            "actions_used": total_actions,
            "works": last_check["works"],
            "broken": last_check["broken"],
            "couldnt_check": last_check["couldnt_check"],
            "results": last_check["results"],
        }
        self.stats["review_problems"] = last_check["broken"]


def run(task, ws, llm, keep_good, stats, planner_llm=None, builder_llm=None, checker_llm=None):
    team = Team(task, ws, llm, keep_good, planner_llm=planner_llm, builder_llm=builder_llm, checker_llm=checker_llm)
    stats["team"] = team.stats
    stats["board"] = team.board.posts
    plan = team.plan()
    stats["plan"] = plan
    for n in range(len(plan["steps"])):
        team.build(plan, n)
    if task["kind"] == "android":
        team.review_with_app()
    else:
        team.review(plan)
    return "finished"
