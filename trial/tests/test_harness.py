"""Fast tests: no model, no browser, no Kotlin compiler."""
import pathlib
import sys
import tempfile
import unittest
from unittest import mock

ROOT = pathlib.Path(__file__).resolve().parent.parent
sys.path[:0] = [str(ROOT), str(ROOT / "tools")]

import fake_server  # noqa: E402
import plan  # noqa: E402
from sema_trial import checks, report, run  # noqa: E402
from sema_trial.actions import apply, parse  # noqa: E402
from sema_trial.llm import LLM, Budget, BudgetExhausted, letter_probs  # noqa: E402
from sema_trial.workspace import Workspace  # noqa: E402


def fake_visible(task, work):
    """Stands in for the browser: a page is broken when a file holds the clumsy mistake."""
    files = [p for p in pathlib.Path(work).rglob("*") if p.is_file()]
    if task["kind"] == "web" and not (pathlib.Path(work) / "index.html").exists():
        return False, "There is no index.html yet, so the page could not be opened."
    bad = [p.name for p in files if any(x in p.read_text() for x in ("this is not code (", "nope("))]
    return (False, f"The page opened with problems:\n- error in {bad[0]}") if bad else (True, "The page opened with no errors.")


def fake_hidden(task, work):
    want = pathlib.Path(task["dir"]) / "solution"
    same = all((pathlib.Path(work) / p.relative_to(want)).exists() and
               (pathlib.Path(work) / p.relative_to(want)).read_text().strip() == p.read_text().strip()
               for p in want.rglob("*") if p.is_file())
    return {"passed": task["hidden_checks"] if same else 0, "total": task["hidden_checks"], "results": []}


class Runs(unittest.TestCase):
    def go(self, mode, arm, task="web-habit-week", tokens=None, **kw):
        brain = fake_server.Brain(mode, tokens)
        server, url = fake_server.make_server(brain)
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        with tempfile.TemporaryDirectory() as tmp, mock.patch.object(checks, "hidden", fake_hidden), \
                mock.patch("sema_trial.solo.visible", fake_visible), mock.patch("sema_trial.chorus.visible", fake_visible):
            r = run.run_one(task, arm, 1, url, "fake", tmp + "/out", tmp + "/work", **kw)
        r["requests"] = brain.requests
        return r

    def test_a_perfect_model_solves_every_task_in_both_arms(self):
        for task in run.all_tasks():
            for arm in ("solo", "chorus"):
                with self.subTest(task=task, arm=arm):
                    r = self.go("oracle", arm, task)
                    self.assertTrue(r["solved"], r["end"])
                    self.assertEqual("finished", r["end"])

    def test_a_clumsy_model_recovers(self):
        for arm in ("solo", "chorus"):
            r = self.go("clumsy", arm)
            self.assertTrue(r["solved"], (arm, r["end"]))

    def test_a_silent_model_stops_and_scores_zero(self):
        for arm in ("solo", "chorus"):
            r = self.go("silent", arm)
            self.assertEqual(0, r["passed"])
            self.assertLess(r["budget"]["calls"], 20)

    def test_budget_is_never_passed(self):
        for arm in ("solo", "chorus"):
            r = self.go("silent", arm, tokens=900, scale=0.1)
            self.assertLessEqual(r["budget"]["written"], r["budget"]["max_written"])
            self.assertTrue(r["valid"])
        solo, team = (self.go("oracle", a)["budget"] for a in ("solo", "chorus"))
        self.assertEqual((solo["max_written"], solo["max_read"]), (team["max_written"], team["max_read"]))

    def test_builder_cannot_leave_its_files(self):
        r = self.go("greedy", "chorus")
        self.assertNotIn(".github/workflows/x.yml", r["files"])
        self.assertGreater(r["team"]["scope_refused"], 0)
        # Three extra files per step, two steps, the same five names wanted each time.
        self.assertLessEqual(len([f for f in r["files"] if f.startswith("extra")]), 5)

    def test_agents_never_see_the_scoring_tests(self):
        for arm in ("solo", "chorus"):
            seen = "\n".join(m["content"] for q in self.go("clumsy", arm)["requests"] for m in q["messages"])
            for word in ("scenario", "hidden", "bad backup changes nothing"):
                self.assertNotIn(word, seen)

    def test_big_jobs_get_two_plans_and_a_judge(self):
        r = self.go("oracle", "chorus")
        self.assertEqual(2, r["team"]["plans"])
        self.assertTrue(any(p["who"] == "Judge" for p in r["board"]))

    def test_going_back_to_the_last_version_that_ran(self):
        # The model breaks everything after a good version and then runs out of budget.
        good, bad = fake_server.Brain("oracle"), fake_server.Brain("clumsy")
        class Worse(fake_server.Brain):
            n = 0
            def answer(self, body):
                self.requests.append(body)
                self.n += 1
                if self.n == 1:
                    return good.answer(body)[0].replace("<done/>", ""), None
                return '<edit path="app.js">\n<find>draw();\n</find>\n<replace>this is not code (</replace>\n</edit>' \
                       if self.n == 2 else "hm", None
        server, url = fake_server.make_server(Worse())
        self.addCleanup(server.server_close); self.addCleanup(server.shutdown)
        with tempfile.TemporaryDirectory() as tmp, mock.patch.object(checks, "hidden", fake_hidden), \
                mock.patch("sema_trial.solo.visible", fake_visible):
            r = run.run_one("web-recipe-scale", "solo", 1, url, "fake", tmp, tmp + "/w")
        self.assertNotIn("this is not code", r["files"]["app.js"])

    def _run_brain(self, brain, task="web-recipe-scale", arm="chorus"):
        server, url = fake_server.make_server(brain)
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        with tempfile.TemporaryDirectory() as tmp, mock.patch.object(checks, "hidden", fake_hidden), \
                mock.patch("sema_trial.solo.visible", fake_visible), mock.patch("sema_trial.chorus.visible", fake_visible):
            r = run.run_one(task, arm, 1, url, "fake", tmp + "/out", tmp + "/work")
        r["requests"] = brain.requests
        return r

    def test_small_jobs_use_single_plan_while_big_jobs_use_two(self):
        small = self.go("oracle", "chorus", "web-tip-split")
        medium = self.go("oracle", "chorus", "web-recipe-scale")
        self.assertEqual(1, small["team"]["plans"])
        self.assertEqual(2, medium["team"]["plans"])
        self.assertTrue(any(p["who"] == "Judge" for p in medium["board"]))

    def test_chorus_builder_gets_thinking_on_start_and_when_stuck(self):
        base = fake_server.Brain("oracle")

        class StuckTwice(fake_server.Brain):
            builder_calls = 0

            def answer(self, body):
                self.requests.append(body)
                sys_msg = body["messages"][0]["content"]
                if "You are the builder in a small team." in sys_msg:
                    self.builder_calls += 1
                    if self.builder_calls <= 2:
                        return f'<write path="app.js">\nthis is not code ( // attempt {self.builder_calls}\n</write>\n', None
                    if self.builder_calls == 3:
                        return '<write path="app.js">\n// valid stub\n</write>\n<done/>', None
                return base.answer(body)

        r = self._run_brain(StuckTwice(), task="web-grocery-groups")
        b_reqs = [q for q in r["requests"] if "You are the builder in a small team." in q["messages"][0]["content"]]
        self.assertGreaterEqual(len(b_reqs), 3)
        self.assertTrue(b_reqs[0]["chat_template_kwargs"]["enable_thinking"])
        self.assertFalse(b_reqs[1]["chat_template_kwargs"]["enable_thinking"])
        self.assertTrue(b_reqs[2]["chat_template_kwargs"]["enable_thinking"])

    def test_chorus_fix_vote_has_room_and_thinking(self):
        base = fake_server.Brain("oracle")

        class TriggerVote(fake_server.Brain):
            builder_calls = 0

            def answer(self, body):
                self.requests.append(body)
                sys_msg = body["messages"][0]["content"]
                last = body["messages"][-1]["content"]
                if "Do not write any tags yet." in last:
                    return "Rewrite app.js cleanly without syntax errors. GOOD", None
                if "You are the builder in a small team." in sys_msg:
                    self.builder_calls += 1
                    if self.builder_calls <= 2:
                        return f'<write path="app.js">\nthis is not code ( // try {self.builder_calls}\n</write>\n', None
                return base.answer(body)

        r = self._run_brain(TriggerVote(), task="web-grocery-groups")
        ideas = [q for q in r["requests"] if "Do not write any tags yet." in q["messages"][-1]["content"]]
        self.assertEqual(2, len(ideas))
        for q in ideas:
            self.assertTrue(q["chat_template_kwargs"]["enable_thinking"])
            self.assertGreaterEqual(q["max_tokens"], 1700)

    def test_chorus_reverts_broken_step_before_next_step(self):
        base = fake_server.Brain("oracle")

        class BrokenStep1(fake_server.Brain):
            step2_saw = ""
            n = 0

            def answer(self, body):
                self.requests.append(body)
                sys_msg = body["messages"][0]["content"]
                full = "\n".join(m["content"] for m in body["messages"])
                if "You are the builder in a small team." in sys_msg:
                    if "Your step (1 of 2):" in full:
                        self.n += 1
                        return f'<write path="app.js">\nthis is not code ( // bad {self.n}\n</write>\n', None
                    if "Your step (2 of 2):" in full and not self.step2_saw:
                        self.step2_saw = full
                return base.answer(body)

        brain = BrokenStep1()
        r = self._run_brain(brain, task="web-grocery-groups")
        self.assertEqual(1, r["team"]["steps_failed"])
        self.assertTrue(any("reverted" in p["text"] for p in r["board"]))
        self.assertNotIn("this is not code (", brain.step2_saw)
        self.assertNotIn("this is not code (", r["files"]["app.js"])

    def test_chorus_review_does_not_regress_working_build(self):
        import json as _json
        base = fake_server.Brain("oracle")

        class RegressingFix(fake_server.Brain):
            def answer(self, body):
                self.requests.append(body)
                schema = (body.get("response_format") or {}).get("json_schema", {}).get("schema", {})
                if "problems" in schema.get("properties", {}):
                    return _json.dumps({"problems": [{"file": "app.js", "problem": "minor style tweak"}]}), None
                if len(body["messages"]) > 1 and "The reviewer found these problems:" in body["messages"][1]["content"]:
                    return '<write path="app.js">\nthis is not code (\n</write>\n<done/>', None
                return base.answer(body)

        r = self._run_brain(RegressingFix(), task="web-recipe-scale")
        self.assertTrue(r["solved"], r["end"])
        self.assertNotIn("this is not code (", r["files"]["app.js"])
        self.assertTrue(any(p["kind"] == "revert" for p in r["board"]))


class Parts(unittest.TestCase):
    def test_parse(self):
        a, done, problems = parse('Sure.\n<write path="a.js">\nlet x = 1;\n</write>\n<edit path="b.js">\n<find>\nold\n</find>\n'
                                  '<replace>\nnew\n</replace>\n</edit><delete path="c.js"/>\n<done/>')
        self.assertEqual([("write", "a.js", "let x = 1;\n"), ("edit", "b.js", "old", "new"), ("delete", "c.js")], a)
        self.assertTrue(done)
        self.assertEqual([], problems)

    def test_parse_fenced_and_cut_off(self):
        a, _, _ = parse('<write path="a.js">\n```js\nlet x;\n```\n</write>')
        self.assertEqual("let x;\n", a[0][2])
        a, done, problems = parse('<write path="a.js">\nlet x')
        self.assertEqual(([], False, 1), (a, done, len(problems)))

    def test_done_inside_a_file_does_not_count(self):
        self.assertFalse(parse('<write path="a.html">\n<done/>\n</write>')[1])

    def test_workspace(self):
        with tempfile.TemporaryDirectory() as tmp:
            start = pathlib.Path(tmp, "s"); start.mkdir()
            (start / "a.txt").write_text("one\ntwo\none\n")
            ws = Workspace(start, tmp + "/w")
            self.assertIn("appears 2 times", ws.edit("a.txt", "one", "x"))
            self.assertIn("not in the file", ws.edit("a.txt", "zzz", "x"))
            self.assertIn("edited", ws.edit("a.txt", "two", "2"))
            for bad in ("/etc/x", "../x", ".git/config", ".github/x", "gradlew", "a/../../x", ""):
                self.assertIsNone(ws.clean(bad), bad)
            self.assertEqual("src/a.kt", ws.clean("./src/a.kt"))
            notes, changed = apply(ws, [("write", "b.txt", "x\n")], allowed={"a.txt"})
            self.assertEqual(0, changed)
            self.assertIn("does not own", notes[0])
            self.assertIn("+2", ws.diff())

    def test_letter_probs(self):
        def reply(pairs):
            return {"choices": [{"logprobs": {"content": [{"top_logprobs": [{"token": t, "logprob": p} for t, p in pairs]}]}}]}
        p = letter_probs(reply([("A", -1.0), (" A", -2.0), ("b", -1.0), ("x", -0.1)]), ["A", "B"])
        self.assertAlmostEqual(1.0, sum(p))
        self.assertGreater(p[0], p[1])
        self.assertEqual([0.5, 0.5], letter_probs(reply([("x", -1)]), ["A", "B"]))

    def test_swapping_cancels_a_habit(self):
        llm = LLM("http://x", Budget(1000, 100000))
        always_a = {"choices": [{"message": {"content": "A"}, "logprobs": {"content": [{"top_logprobs": [
            {"token": "A", "logprob": -0.1}, {"token": "B", "logprob": -2.3}]}]}}], "usage": {}}
        llm._post = lambda body: always_a
        a, b = llm.score_options("judge", "q", ["one", "two"])
        self.assertAlmostEqual(a, b)

    def test_budget_stops(self):
        b = Budget(100, 1000)
        b.charge(90, 10, 0)
        with self.assertRaises(BudgetExhausted):
            b.check()

    def test_same_error_same_signature(self):
        self.assertEqual(checks.signature("line 12: oops"), checks.signature("line 7: oops"))

    def test_read_checks(self):
        r = checks.parse_checks("x\n@@OK|one\n@@FAIL|two|expected <1>\n")
        self.assertEqual([True, False], [x["ok"] for x in r])


class Reports(unittest.TestCase):
    def rows(self, diff):
        return [{"task": f"t{t}", "seed": s, "arm": a, "model": "m", "valid": True, "kind": "web", "size": "small",
                 "score": 0.4 + (diff if a == "chorus" else 0) + 0.01 * t, "solved": False, "end": "finished", "passed": 1, "total": 2,
                 "budget": {"written": 1000, "read": 5000, "cached": 0, "calls": 5, "seconds": 9}}
                for t in range(6) for s in (1, 2) for a in ("solo", "chorus")]

    def test_verdicts(self):
        self.assertIn("The team did better", report.verdict(report.compare(self.rows(0.3))))
        self.assertIn("One agent did better", report.verdict(report.compare(self.rows(-0.3))))
        self.assertIn("No clear difference", report.verdict(report.compare(self.rows(0.0))))

    def test_only_full_pairs_count(self):
        rows = self.rows(0.3)
        rows[0]["valid"] = False
        self.assertEqual(11, report.compare(rows)["pairs"])


class PlanTest(unittest.TestCase):
    models = {m: {"file": m + ".gguf", "url": "u", "bytes": 1} for m in ("a", "b")}

    def test_one_run_or_several_parts(self):
        jobs, used = plan.plan({"model": "a", "tasks": "all", "repeats": 3}, self.models, ["x", "y"])
        self.assertEqual((12, 1, "a"), (len(jobs), len(used), jobs[0]["label"]))
        jobs, used = plan.plan({"parts": [{"model": "a", "tasks": ["x"], "repeats": 1, "budget_scale": 2},
                                          {"model": "b", "tasks": ["x"], "repeats": 1}]}, self.models, [])
        self.assertEqual(["a, 2 times the budget", "b"], sorted({j["label"] for j in jobs}))
        self.assertEqual(2, len(used))

    def test_step2_arms_and_mix_models(self):
        models = {m: {"file": m + ".gguf", "url": "u", "bytes": 1} for m in ("q", "o", "s")}
        jobs, used = plan.plan({
            "parts": [
                {"model": "q", "tasks": ["t1", "t2"], "repeats": 1, "arms": ["build_only", "check_suite"]},
                {"model": "q", "tasks": ["t1"], "repeats": 1, "arms": ["plan_eval"], "builder_model": "o"},
                {"model": "q", "tasks": ["t1"], "repeats": 1, "arms": ["mix"],
                 "role_models": {"planner": "q", "builder": "o", "checker": "s"}},
            ]
        }, models, ["t1", "t2"])
        self.assertEqual(5, len(jobs))
        self.assertEqual(3, len(used))
        chk = next(j for j in jobs if j["arm"] == "check_suite")
        self.assertEqual("all", chk["task"])
        pe = next(j for j in jobs if j["arm"] == "plan_eval")
        self.assertEqual(("q.gguf", "o.gguf", "o.gguf"), (pe["planner_file"], pe["builder_file"], pe["checker_file"]))
        mix = next(j for j in jobs if j["arm"] == "mix")
        self.assertEqual(("q.gguf", "o.gguf", "s.gguf"), (mix["planner_file"], mix["builder_file"], mix["checker_file"]))


class Step2AndTalkTests(unittest.TestCase):
    def test_all_reference_plans_match_solution_files(self):
        import json as _json
        from sema_trial import step2
        tasks = run.all_tasks()
        self.assertEqual(16, len(tasks))
        for t in tasks:
            task = run.load_task(t)
            sol_files = {str(p.relative_to(pathlib.Path(task["dir"]) / "solution"))
                         for p in (pathlib.Path(task["dir"]) / "solution").rglob("*") if p.is_file()}
            pl = step2.load_plan(t)
            self.assertIsInstance(pl.get("contracts"), str)
            self.assertTrue(1 <= len(pl["steps"]) <= 8, t)
            for s in pl["steps"]:
                self.assertTrue(s.get("title") and s.get("what_to_do") and s.get("done_when"), (t, s))
                for f in s["files"]:
                    self.assertIn(f, sol_files, (t, f))

    def test_check_suite_scores_bugs_and_false_alarms(self):
        import json as _json
        from sema_trial import step2
        calls = {"rev": 0, "ref": 0}
        replies = [
            # case 0: kt-duration-text__clean -> false alarm
            [{"file": "Durations.kt", "problem": "Unrelated style nit"}],
            # case 1: kt-duration-text__bug -> genuine match (pending until external verdict)
            [{"file": "Durations.kt", "problem": "formatDuration drops the leading minus sign for negative durations"}],
            # case 2: kt-note-search__clean -> clean approved
            [],
            # case 3: kt-note-search__bug -> right words in WRONG file
            [{"file": "Search.kt", "problem": "tagsIn keeps uppercase letters instead of lowercasing tags"}],
            # case 4: web-tip-split__clean -> clean approved
            [],
            # case 5: web-tip-split__bug -> Emilio's wrong complaint sharing keywords with the bug
            [{"file": "index.html", "problem": "The round-up checkbox does not round each person's share to a whole dollar"}],
            # case 6: web-tally-undo__clean -> clean approved
            [],
            # case 7: web-tally-undo__bug -> Emilio's wrong complaint sharing keywords with the bug
            [{"file": "app.js", "problem": "The undo button is not disabled after 20 changes are undone"}],
        ]

        class FakeCheckLLM:
            def chat(self, role, messages, **kw):
                calls["rev"] += 1
                return _json.dumps({"problems": replies[calls["rev"] - 1]}), "stop"

            def score_options(self, role, question, options):
                calls["ref"] += 1
                # Approve all clean (odd), catch all bugs (even)
                return [0.1, 0.8, 0.1] if calls["ref"] % 2 == 0 else [0.9, 0.05, 0.05]

        selected = ["kt-duration-text", "kt-note-search", "web-tip-split", "web-tally-undo"]
        res = step2.run_check_suite(FakeCheckLLM(), run.load_task, task_names=selected)
        rev = res["reviewer"]
        # Before external verdicts: NONE auto-counted as caught! 3 suggested -> pending_review=3, wrong file -> wrong_reason=1.
        self.assertEqual((0, 4, 3, 3, 1, 3, 1),
                         (rev["bugs_caught"], rev["missed_bugs"], rev["suggested_matches"], rev["pending_review"],
                          rev["wrong_reason_flags"], rev["clean_approved"], rev["false_alarms"]))
        self.assertAlmostEqual(0.375, rev["balanced_accuracy"])
        by_id = {r["id"]: r for r in rev["cases"]}
        # Problem text is saved in each row.
        self.assertEqual("The round-up checkbox does not round each person's share to a whole dollar",
                         by_id["web-tip-split__bug"]["problems"][0]["problem"])
        self.assertTrue(by_id["kt-duration-text__bug"]["suggested_match"] and by_id["kt-duration-text__bug"]["pending_review"])
        self.assertTrue(by_id["web-tip-split__bug"]["suggested_match"] and by_id["web-tip-split__bug"]["pending_review"])
        self.assertTrue(by_id["web-tally-undo__bug"]["suggested_match"] and by_id["web-tally-undo__bug"]["pending_review"])
        self.assertFalse(by_id["kt-note-search__bug"]["suggested_match"])
        self.assertTrue(by_id["kt-note-search__bug"]["wrong_reason"])
        ref = res["referee"]
        self.assertEqual((4, 0, 4, 0), (ref["bugs_caught"], ref["missed_bugs"], ref["clean_approved"], ref["false_alarms"]))
        self.assertAlmostEqual(1.0, ref["balanced_accuracy"])

        # Rescore with explicit external yes/no verdicts + reasons.
        saved = {
            "task": "all",
            "model": "m",
            "arm": "check_suite",
            "check": {"reviewer": {"bugs_caught": 4, "bugs_total": 4}},
            "log": [{"role": "reviewer", "reply": _json.dumps({"problems": p})} for p in replies],
        }
        verdicts = {
            "m::kt-duration-text__bug": {
                "verdict": "yes",
                "reason": "Names dropped minus sign for negative durations in Durations.kt.",
            },
            "web-tip-split__bug": {
                "verdict": "no",
                "reason": "Complains about whole-dollar round-up checkbox, not Math.floor rounding down to cents.",
            },
            "web-tally-undo__bug": {
                "verdict": "no",
                "reason": "Complains about disabled button state, not 5-step slice truncation.",
            },
        }
        subset = [m for m in step2.CHECK_MUTATIONS if m["task"] in selected]
        with mock.patch.object(step2, "CHECK_MUTATIONS", subset):
            updated, old_rev, new_rev = step2.rescore_check_result(saved, run.load_task, verdicts=verdicts)
            # Empty reason must be rejected.
            with self.assertRaises(ValueError):
                step2.rescore_check_result(
                    saved, run.load_task,
                    verdicts={"kt-duration-text__bug": {"verdict": "yes", "reason": "  "}},
                )
        new_by_id = {r["id"]: r for r in new_rev["cases"]}
        self.assertEqual(4, old_rev["bugs_caught"])
        self.assertEqual(1, new_rev["bugs_caught"])
        self.assertEqual(0, new_rev["pending_review"])
        self.assertEqual(3, new_rev["wrong_reason_flags"])
        self.assertEqual(4, updated["passed"])
        self.assertEqual(8, updated["total"])
        self.assertEqual("yes", new_by_id["kt-duration-text__bug"]["judgment"]["verdict"])
        self.assertEqual("no", new_by_id["web-tip-split__bug"]["judgment"]["verdict"])
        self.assertIn("round-up checkbox", new_by_id["web-tip-split__bug"]["judgment"]["reason"])
        self.assertEqual("no", new_by_id["web-tally-undo__bug"]["judgment"]["verdict"])
        self.assertIn("disabled button", new_by_id["web-tally-undo__bug"]["judgment"]["reason"])

    def test_step_check_and_build_ignore_later_step_missing_files(self):
        from sema_trial import chorus, step2
        ws_clean = lambda p: p.strip().lstrip("./")
        ok, msg = chorus._step_check(
            False, "The page opened with problems:\n- missing file: /app.js",
            {"app.js"}, True, ws_clean)
        self.assertTrue(ok)
        self.assertIn("later steps", msg)

        ok2, msg2 = chorus._step_check(
            False, "The page opened with problems:\n- missing file: /typo.js",
            {"app.js"}, True, ws_clean)
        self.assertFalse(ok2)
        self.assertIn("/typo.js", msg2)

        ok3, msg3 = chorus._step_check(
            False, "The page opened with problems:\n- missing file: /app.js\n- error in the code: boom",
            {"app.js"}, True, ws_clean)
        self.assertFalse(ok3)
        self.assertNotIn("/app.js", msg3)
        self.assertIn("boom", msg3)

        # Full Team.build on web-pomodoro step 1 should not trip on missing /app.js or ask for scope.
        task = run.load_task("web-pomodoro")
        pl = step2.load_plan("web-pomodoro")

        class FakeBuildLLM:
            def chat(self, role, messages, **kw):
                return '<write path="index.html">\n<html><body><script src="app.js"></script></body></html>\n</write>\n<done/>', "stop"

            def score_options(self, role, question, options):
                return [0.9, 0.05, 0.05]

        def missing_app_js(t, work):
            if not (pathlib.Path(work) / "app.js").exists():
                return False, "The page opened with problems:\n- missing file: /app.js"
            return True, "The page opened with no errors."

        with tempfile.TemporaryDirectory() as tmp, mock.patch("sema_trial.chorus.visible", missing_app_js):
            ws = Workspace(pathlib.Path(task["dir"]) / "start", pathlib.Path(tmp) / "work")
            kept = []
            team = chorus.Team(task, ws, FakeBuildLLM(), lambda p: kept.append(p))
            res = team.build(pl, 0)
        self.assertTrue(res)
        self.assertEqual(0, team.stats["scope_requests"])
        self.assertFalse(any(p["kind"] == "defect" for p in team.board.posts))
        self.assertFalse(kept[-1])  # raw keep_good stays False until app.js actually exists

    def test_plan_only_build_only_build_from_plan_and_mix(self):
        import json as _json
        from sema_trial import step2
        brain = fake_server.Brain("oracle")
        server, url = fake_server.make_server(brain)
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        with tempfile.TemporaryDirectory() as tmp, mock.patch.object(checks, "hidden", fake_hidden), \
                mock.patch("sema_trial.chorus.visible", fake_visible):
            pr = run.run_one("web-tip-split", "plan_only", 1, url, "fake", tmp + "/out", tmp + "/work")
            self.assertTrue(pr["plan_valid"])
            self.assertTrue(pr["solved"])
            pfile = pathlib.Path(tmp) / "custom_plan.json"
            pfile.write_text(_json.dumps(pr["plan"]), encoding="utf-8")

            br = run.run_one("web-tip-split", "build_only", 1, url, "fake", tmp + "/out", tmp + "/work")
            self.assertTrue(br["solved"], br["end"])

            bfr = run.run_one("web-tip-split", "build_from_plan", 1, url, "fake", tmp + "/out", tmp + "/work",
                              plan_file=str(pfile))
            self.assertTrue(bfr["solved"], bfr["end"])

            # Verify mix routes roles to separate endpoints while sharing one budget.
            p_brain, b_brain, c_brain = fake_server.Brain("oracle"), fake_server.Brain("oracle"), fake_server.Brain("oracle")
            ps, pu = fake_server.make_server(p_brain)
            bs, bu = fake_server.make_server(b_brain)
            cs, cu = fake_server.make_server(c_brain)
            for s in (ps, bs, cs):
                self.addCleanup(s.server_close)
                self.addCleanup(s.shutdown)
            mr = run.run_one("web-tip-split", "mix", 1, url, "fake", tmp + "/out", tmp + "/work",
                             role_llms={"planner": {"url": pu, "server_model": "p-srv"},
                                        "builder": {"url": bu, "server_model": "b-srv"},
                                        "checker": {"url": cu, "server_model": "c-srv"}})
            self.assertTrue(mr["solved"], mr["end"])
            self.assertGreater(len(p_brain.requests), 0)
            self.assertGreater(len(b_brain.requests), 0)
            self.assertGreater(len(c_brain.requests), 0)
            self.assertTrue(all(r.get("model") == "p-srv" for r in p_brain.requests))
            self.assertTrue(all(r.get("model") == "b-srv" for r in b_brain.requests))
            self.assertTrue(all(r.get("model") == "c-srv" for r in c_brain.requests))
            self.assertTrue(all("model" not in r for r in brain.requests))
            self.assertGreater(mr["budget"]["calls"], 2)

            # Verify plan_eval plans with planner_llm and builds + referees with builder_llm when checker omitted.
            pe_p, pe_b = fake_server.Brain("oracle"), fake_server.Brain("oracle")
            pps, ppu = fake_server.make_server(pe_p)
            pbs, pbu = fake_server.make_server(pe_b)
            for s in (pps, pbs):
                self.addCleanup(s.server_close)
                self.addCleanup(s.shutdown)
            per = run.run_one("web-tip-split", "plan_eval", 1, url, "fake", tmp + "/out", tmp + "/work",
                              role_llms={"planner": {"url": ppu, "server_model": "plan-m"},
                                         "builder": {"url": pbu, "server_model": "build-m"}})
            self.assertTrue(per["plan_valid"])
            self.assertTrue(per["solved"], per["end"])
            self.assertTrue(len(pe_p.requests) > 0 and all(r.get("model") == "plan-m" for r in pe_p.requests))
            self.assertTrue(len(pe_b.requests) > 0 and all(r.get("model") == "build-m" for r in pe_b.requests))

    def test_report_renders_step2_tables(self):
        rows = [
            {"task": "t1", "seed": 1, "arm": "solo", "model": "m", "valid": True, "kind": "web", "size": "small",
             "score": 0.5, "solved": False, "end": "finished", "passed": 1, "total": 2,
             "budget": {"written": 1000, "read": 5000, "cached": 0, "calls": 5, "seconds": 9}},
            {"task": "t1", "seed": 1, "arm": "chorus", "model": "m", "valid": True, "kind": "web", "size": "small",
             "score": 1.0, "solved": True, "end": "finished", "passed": 2, "total": 2,
             "budget": {"written": 2000, "read": 8000, "cached": 0, "calls": 8, "seconds": 12}},
            {"task": "t1", "seed": 1, "arm": "build_only", "model": "qwen3.5-9b-q4_0", "valid": True, "kind": "web", "size": "small",
             "score": 0.60, "solved": False, "end": "finished", "passed": 6, "total": 10,
             "budget": {"written": 1500, "read": 4000, "cached": 0, "calls": 4, "seconds": 8}},
            {"task": "t1", "seed": 1, "arm": "build_only", "model": "smolswarm-9b", "valid": True, "kind": "web", "size": "small",
             "score": 0.50, "solved": False, "end": "finished", "passed": 5, "total": 10,
             "budget": {"written": 1500, "read": 4000, "cached": 0, "calls": 4, "seconds": 8}},
            {"task": "t1", "seed": 1, "arm": "mix", "model": "q+o+s", "valid": True, "kind": "web", "size": "small",
             "score": 1.0, "solved": True, "end": "finished", "passed": 2, "total": 2,
             "budget": {"written": 1800, "read": 6000, "cached": 0, "calls": 6, "seconds": 10}},
            {"task": "all", "seed": 1, "arm": "check_suite", "model": "smolswarm-9b", "valid": True, "kind": "check", "size": "all",
             "score": 0.75, "solved": False, "end": "finished", "passed": 18, "total": 24,
             "budget": {"written": 3000, "read": 20000, "cached": 0, "calls": 48, "seconds": 30},
             "check": {
                 "reviewer": {"bugs_caught": 9, "bugs_total": 12, "missed_bugs": 3, "pending_review": 2,
                              "wrong_reason_flags": 1,
                              "clean_approved": 9, "clean_total": 12, "false_alarms": 3, "balanced_accuracy": 0.75},
                 "referee": {"bugs_caught": 6, "bugs_total": 12, "missed_bugs": 6,
                             "clean_approved": 10, "clean_total": 12, "false_alarms": 2, "balanced_accuracy": 0.6667},
             }},
        ]
        md = report.text(rows)
        for phrase in ("Jobs fully right", "Round 1 — Build", "Round 3 — Best-role Mix", "Round 1 — Check suite",
                       "9/12 (2 pending)", "Suggested bug matches stay pending", "False alarms", "Wrong reason",
                       "smolswarm-9b (provisional)", "Provisional models have not passed Step 1",
                       "within the 17-point tie band", "rerun close models with 3 repeats"):
            self.assertIn(phrase, md)

    def test_talk_test_blind_render_hides_model_names(self):
        import talk_test  # noqa: E402
        d1 = {"model_id": "lfm3-1.7b", "scenarios": [
            {"id": s["id"], "reply": "Hi, I am LFM3 from LiquidAI.", "leaks": []} for s in talk_test.SCENARIOS]}
        d2 = {"model_id": "gemma4-e2b", "scenarios": [
            {"id": s["id"], "reply": "Hi, I am Gemma 4 E2B.", "leaks": []} for s in talk_test.SCENARIOS]}
        md, key = talk_test.render_blind(d1, d2, seed=20261228)
        import re
        for forbidden in ("lfm3", "liquidai", "gemma", "e2b"):
            self.assertNotIn(forbidden, md.lower())
        replies = re.findall(r"### Model [AB]\n(.*?)(?=\n### Model |\n---|\Z)", md, flags=re.S)
        self.assertEqual(8, len(replies))
        for body in replies:
            for forbidden in ("lfm3", "liquidai", "gemma", "e2b"):
                self.assertNotIn(forbidden, body.lower())
        self.assertEqual({"lfm3-1.7b", "gemma4-e2b"}, {key["A"], key["B"]})


if __name__ == "__main__":
    unittest.main()
