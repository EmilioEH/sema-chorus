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


class LookupToolTests(unittest.TestCase):
    def test_workspace_filters_binaries_and_preserves_build_cache_on_restore(self):
        with tempfile.TemporaryDirectory() as tmp:
            start = pathlib.Path(tmp, "start")
            (start / "app" / "src").mkdir(parents=True)
            (start / "app" / "libs").mkdir(parents=True)
            (start / "app" / "build").mkdir(parents=True)
            (start / ".gradle").mkdir(parents=True)
            (start / "app" / "src" / "Main.kt").write_text("class Main\n", encoding="utf-8")
            (start / "app" / "src" / "icon.png").write_bytes(b"\x89PNG")
            (start / "app" / "libs" / "lib.aar").write_bytes(b"PK")
            (start / "app" / "build" / "cached.txt").write_text("keep me", encoding="utf-8")
            (start / ".gradle" / "state.bin").write_text("keep", encoding="utf-8")
            ws = Workspace(start, pathlib.Path(tmp) / "work")
            self.assertEqual(["app/src/Main.kt"], ws.files())
            snap = ws.snapshot()
            ws.write("app/src/Extra.kt", "class Extra\n")
            ws.write("app/src/Main.kt", "class Changed\n")
            ws.restore(snap)
            self.assertEqual(["app/src/Main.kt"], ws.files())
            self.assertEqual("class Main\n", ws.read("app/src/Main.kt"))
            self.assertTrue((ws.work / "app" / "build" / "cached.txt").exists())
            self.assertEqual("keep me", (ws.work / "app" / "build" / "cached.txt").read_text(encoding="utf-8"))
            self.assertTrue((ws.work / ".gradle" / "state.bin").exists())
            for blocked in ("app/build/x", "build/x", ".gradle/x", "local.properties", "app/libs/lib.aar"):
                self.assertIsNone(ws.clean(blocked), blocked)

    def test_list_search_read_and_large_file_partial_edit(self):
        with tempfile.TemporaryDirectory() as tmp:
            start = pathlib.Path(tmp, "start")
            (start / "app" / "src").mkdir(parents=True)
            lines = [f"// line {i} MiniMap item" if i == 150 else f"val v{i} = {i}" for i in range(1, 261)]
            big_text = "\n".join(lines) + "\n" + ("x" * 110_000) + "\nval targetMarker = 1\n"
            (start / "app" / "src" / "Big.kt").write_text(big_text, encoding="utf-8")
            (start / "app" / "src" / "Small.kt").write_text("fun helper() = Unit\n", encoding="utf-8")
            ws = Workspace(start, pathlib.Path(tmp) / "work")

            listed = ws.list_files("app/src")
            self.assertIn("Files (2):", listed)
            self.assertIn("app/src/Big.kt", listed)
            self.assertIn("app/src/Small.kt", listed)

            found = ws.search_code("minimap", "app/src")
            self.assertIn("Matches for 'minimap' (1):", found)
            self.assertIn("app/src/Big.kt:150:", found)

            chunk = ws.read_lines("app/src/Big.kt", 1, 250)
            self.assertIn("lines 1-200 of", chunk)
            self.assertIn(" 150: // line 150 MiniMap item", chunk)
            self.assertNotIn(" 201: ", chunk)
            self.assertIn("lines 201-", chunk)
            self.assertIn("refused", ws.read_lines("local.properties", 1, 10))
            self.assertIn("refused", ws.read_lines("app/libs/foo.aar", 1, 10))

            # Large file (>100 KB) supports partial <edit>.
            self.assertGreater(len(big_text), 100_000)
            self.assertIn("edited", ws.edit("app/src/Big.kt", "val targetMarker = 1", "val targetMarker = 2"))
            self.assertIn("val targetMarker = 2", ws.read("app/src/Big.kt"))

            # Read clamping at 12,000 chars.
            wide_lines = "\n".join("w" * 500 for _ in range(40)) + "\n"
            (ws.work / "app" / "src" / "Wide.kt").write_text(wide_lines, encoding="utf-8")
            wide_out = ws.read_lines("app/src/Wide.kt", 1, 40)
            self.assertIn("not shown", wide_out)
            self.assertLess(len(wide_out), 13_000)

    def test_lookup_actions_are_allowed_outside_step_scope_and_do_not_change_files(self):
        from sema_trial.actions import has_lookups
        with tempfile.TemporaryDirectory() as tmp:
            start = pathlib.Path(tmp, "start")
            (start / "app" / "src").mkdir(parents=True)
            (start / "app" / "src" / "Owned.kt").write_text("val a = 1\n", encoding="utf-8")
            (start / "app" / "src" / "Other.kt").write_text("val needle = 42\n", encoding="utf-8")
            ws = Workspace(start, pathlib.Path(tmp) / "work")

            reply = (
                '<list/>\n'
                '<list path="app/src"/>\n'
                '<search query="needle" path="app/src"/>\n'
                '<read path="app/src/Other.kt" start="1" end="10"/>\n'
            )
            actions, done, problems = parse(reply)
            self.assertFalse(done)
            self.assertEqual([], problems)
            self.assertTrue(has_lookups(actions))
            self.assertEqual(
                [("list", ""), ("list", "app/src"), ("search", "needle", "app/src"), ("read", "app/src/Other.kt", 1, 10)],
                actions,
            )
            notes, changed = apply(ws, actions, allowed={"app/src/Owned.kt"})
            self.assertEqual(0, changed)
            self.assertEqual(4, len(notes))
            self.assertIn("Files (2):", notes[0])
            self.assertIn("app/src/Other.kt", notes[1])
            self.assertIn("app/src/Other.kt:1: val needle = 42", notes[2])
            self.assertIn("   1: val needle = 42", notes[3])
            self.assertFalse(has_lookups([("write", "app/src/Owned.kt", "x\n")]))

    def test_prompts_show_files_overview_and_android_lookup_help(self):
        from sema_trial import prompts as P
        with tempfile.TemporaryDirectory() as tmp:
            small_dir = pathlib.Path(tmp, "small")
            small_dir.mkdir()
            (small_dir / "index.html").write_text("<html>ok</html>\n", encoding="utf-8")
            small_ws = Workspace(small_dir, pathlib.Path(tmp) / "w_small")
            small_out = P.show_files(small_ws, limit=30_000)
            self.assertIn("The project's files:", small_out)
            self.assertIn("<html>ok</html>", small_out)

            big_dir = pathlib.Path(tmp, "big")
            (big_dir / "app").mkdir(parents=True)
            (big_dir / "settings.gradle.kts").write_text("rootProject.name = \"x\"\n", encoding="utf-8")
            (big_dir / "app" / "Huge.kt").write_text("a" * 35_000, encoding="utf-8")
            big_ws = Workspace(big_dir, pathlib.Path(tmp) / "w_big")
            overview = P.show_files(big_ws, limit=30_000)
            self.assertIn("This project has 2 files (~", overview)
            self.assertIn('<search query="..."/>', overview)
            self.assertIn('<list path="app/src"/>', overview)
            self.assertIn("Top-level entries: app/, settings.gradle.kts", overview)
            self.assertNotIn("a" * 100, overview)

            # Explicit paths still show content directly (truncated to limit).
            explicit = P.show_files(big_ws, paths=["settings.gradle.kts"], limit=30_000)
            self.assertIn("rootProject.name", explicit)

        self.assertIn("<list/>", P.system(P.SOLO, {"kind": "android"}))
        self.assertIn("<read path=", P.system(P.BUILDER, {"kind": "android"}))
        self.assertNotIn("<list/>", P.system(P.SOLO, {"kind": "web"}))
        self.assertNotIn("<list/>", P.system(P.BUILDER, {"kind": "kotlin"}))


class AndroidRepoTests(unittest.TestCase):
    def test_prepare_android_workspace_extracts_exact_commit_without_git(self):
        import subprocess
        from sema_trial import android_repo
        with tempfile.TemporaryDirectory() as tmp:
            src = pathlib.Path(tmp, "origin")
            src.mkdir()
            def git(*args):
                subprocess.run(["git", "-C", str(src), *args], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            subprocess.run(["git", "init", "-b", "main", str(src)], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            git("config", "user.email", "t@example.com")
            git("config", "user.name", "Test")
            (src / "App.kt").write_text("val day = { today() }\n", encoding="utf-8")
            (src / ".github").mkdir()
            (src / ".github" / "ci.yml").write_text("secret clue\n", encoding="utf-8")
            git("add", "-A")
            git("commit", "-m", "start")
            c1 = subprocess.check_output(["git", "-C", str(src), "rev-parse", "HEAD"], text=True).strip()

            (src / "SecretFix.kt").write_text("fun fix() = 1\n", encoding="utf-8")
            (src / "App.kt").write_text("val day = { fakeDay() }\n", encoding="utf-8")
            git("add", "-A")
            git("commit", "-m", "answer")
            c2 = subprocess.check_output(["git", "-C", str(src), "rev-parse", "HEAD"], text=True).strip()

            task = {
                "repo": "example/app",
                "start_commit": c1,
                "start_patches": [{"file": "App.kt", "find": "today()", "replace": "hookDay()"}],
            }
            cache = pathlib.Path(tmp, "cache")
            w_start = pathlib.Path(tmp, "work_start")
            android_repo.prepare_android_workspace(task, w_start, cache_dir=cache, url_override=src)
            self.assertFalse((w_start / ".git").exists())
            self.assertFalse((w_start / ".github").exists())
            self.assertFalse((w_start / "SecretFix.kt").exists())
            self.assertEqual("val day = { hookDay() }\n", (w_start / "App.kt").read_text(encoding="utf-8"))

            w_ans = pathlib.Path(tmp, "work_ans")
            android_repo.prepare_android_workspace(task, w_ans, commit_override=c2, cache_dir=cache, url_override=src)
            self.assertFalse((w_ans / ".git").exists())
            self.assertTrue((w_ans / "SecretFix.kt").is_file())
            self.assertEqual("val day = { fakeDay() }\n", (w_ans / "App.kt").read_text(encoding="utf-8"))

            # Patch mismatch raises ValueError cleanly.
            bad_task = {"repo": "example/app", "start_commit": c1, "start_patches": [{"file": "App.kt", "find": "missing", "replace": "x"}]}
            with self.assertRaises(ValueError):
                android_repo.prepare_android_workspace(bad_task, pathlib.Path(tmp, "work_bad"), cache_dir=cache, url_override=src)

    def test_load_task_supports_real_tasks_without_changing_all_tasks(self):
        self.assertEqual(16, len(run.all_tasks()))
        with tempfile.TemporaryDirectory() as tmp:
            real = pathlib.Path(tmp, "real_tasks")
            (real / "demo-job").mkdir(parents=True)
            (real / "demo-job" / "task.json").write_text('{"kind":"android","size":"medium","hidden_checks":3}', encoding="utf-8")
            (real / "demo-job" / "request.md").write_text("Do the thing\n", encoding="utf-8")
            with mock.patch.object(run, "REAL_TASKS", real):
                self.assertEqual(["demo-job"], run.all_real_tasks())
                self.assertEqual(16, len(run.all_tasks()))
                t = run.load_task("demo-job")
                self.assertEqual("android", t["kind"])
                self.assertEqual("Do the thing", t["request"])


class AppCheckerAndDriverTests(unittest.TestCase):
    def test_parse_app_actions_and_apply_ignores_them(self):
        from sema_trial.actions import has_app_actions
        reply = (
            '<app action="open"/>\n'
            '<app action="type" target="#2" text="Tacos"/>\n'
            '<app action="tap" target="#3"/>\n'
            '<app action="drag" x1="10" y1="20" x2="50" y2="60"/>\n'
            '<app action="scroll" direction="down"/>\n'
            '<app action="unfold"/>\n'
            '<app action="reopen"/>\n'
            '<done/>\n'
        )
        actions, done, problems = parse(reply)
        self.assertTrue(done)
        self.assertEqual([], problems)
        self.assertTrue(has_app_actions(actions))
        self.assertEqual(7, len(actions))
        self.assertEqual({"action": "type", "target": "#2", "text": "Tacos"}, actions[1][1])
        self.assertFalse(has_app_actions([("list", "")]))
        with tempfile.TemporaryDirectory() as tmp:
            start = pathlib.Path(tmp, "s"); start.mkdir()
            (start / "A.kt").write_text("val a = 1\n", encoding="utf-8")
            ws = Workspace(start, pathlib.Path(tmp, "w"))
            notes, changed = apply(ws, actions)
            self.assertEqual(([], 0), (notes, changed))

    def test_app_check_zero_code_plan_25_cap_and_evidence_gate(self):
        import json as _json
        from sema_trial import app_driver, chorus

        class FakeSession:
            def __init__(self, max_actions=25):
                self.max_actions = max_actions
                self.actions_used = 0
                self.last_screen = "Screen (folded, 416x657dp):\n#1 [input] value=\"\" (0,0 200x40)"
                self.closed = False

            def act(self, attrs):
                self.actions_used += 1
                return f"Did {attrs.get('action')}\n{self.last_screen}"

            def close(self):
                self.closed = True

        sessions = []

        def fake_open(task, work, max_actions=25):
            s = FakeSession(max_actions)
            sessions.append(s)
            return s

        plan_messages = []

        class FakeCheckerLLM:
            def chat(self, role, messages, **kw):
                if role == "checker plan":
                    plan_messages.extend(messages)
                    return _json.dumps({"checks": ["Check one", "Check two", "Check three"]}), "stop"
                if role == "checker use":
                    return '<app action="tap" target="#1"/>', "stop"
                if role == "checker report":
                    return _json.dumps({"results": [
                        {"check": "Check one", "status": "works", "evidence": "Saw Tacos on screen"},
                        {"check": "Check two", "status": "broken", "evidence": "bad"},  # too short -> downgraded!
                        {"check": "Check three", "status": "couldnt_check", "evidence": "Could not reach dialog"},
                    ]}), "stop"
                raise AssertionError(f"Unexpected role {role}")

        with tempfile.TemporaryDirectory() as tmp, mock.patch.object(app_driver, "open_session", fake_open):
            start = pathlib.Path(tmp, "s"); start.mkdir()
            (start / "SecretCode.kt").write_text("val hiddenImpl = 999\n", encoding="utf-8")
            ws = Workspace(start, pathlib.Path(tmp, "w"))
            task = {"id": "demo", "kind": "android", "size": "small", "request": "Pick a dinner without repeats"}
            team = chorus.Team(task, ws, FakeCheckerLLM(), lambda p: None)
            res = team.app_check()

        # Step 1 must only see the request, never project source files or filenames.
        plan_text = "\n".join(m["content"] for m in plan_messages)
        self.assertIn("Pick a dinner without repeats", plan_text)
        self.assertNotIn("SecretCode.kt", plan_text)
        self.assertNotIn("hiddenImpl", plan_text)

        # Capped at 25 actions and session closed cleanly.
        self.assertEqual(25, res["actions_used"])
        self.assertEqual(1, len(sessions))
        self.assertTrue(sessions[0].closed)

        # Broken with trivial evidence ("bad") downgraded to couldnt_check; never counts as works.
        self.assertEqual((1, 0, 2), (res["works"], res["broken"], res["couldnt_check"]))
        self.assertEqual("couldnt_check", res["results"][1]["status"])

    def test_review_with_app_fixes_at_most_twice_and_reruns_checklist(self):
        import json as _json
        from sema_trial import app_driver, chorus

        class FakeSession:
            def __init__(self, max_actions=25):
                self.actions_used = 0
                self.last_screen = "Screen (folded, 416x657dp):\n#1 [text] \"Broken\""
                self.closed = False

            def act(self, attrs):
                self.actions_used += 1
                return f"Tapped\n{self.last_screen}"

            def close(self):
                self.closed = True

        events = []

        class FakeLLM:
            def chat(self, role, messages, **kw):
                events.append(role)
                if role == "checker plan":
                    return _json.dumps({"checks": ["Check A", "Check B", "Check C"]}), "stop"
                if role == "checker use":
                    return '<app action="tap" target="#1"/>\n<done/>', "stop"
                if role == "checker report":
                    return _json.dumps({"results": [
                        {"check": "Check A", "status": "broken", "evidence": "Screen still showed old value after tap"},
                        {"check": "Check B", "status": "works", "evidence": "Button visible"},
                        {"check": "Check C", "status": "works", "evidence": "List intact"},
                    ]}), "stop"
                if role.startswith("app fix"):
                    return '<edit path="Main.kt">\n<find>val x = 1</find>\n<replace>val x = 2</replace>\n</edit>\n<done/>', "stop"
                raise AssertionError(f"Unexpected role {role}")

        with tempfile.TemporaryDirectory() as tmp, \
                mock.patch.object(app_driver, "open_session", lambda t, w, max_actions=25: FakeSession(max_actions)), \
                mock.patch("sema_trial.chorus.visible", lambda t, w: (True, "ok")):
            start = pathlib.Path(tmp, "s"); start.mkdir()
            (start / "Main.kt").write_text("val x = 1\n", encoding="utf-8")
            ws = Workspace(start, pathlib.Path(tmp, "w"))
            task = {"id": "demo", "kind": "android", "size": "small", "request": "Fix tap"}
            team = chorus.Team(task, ws, FakeLLM(), lambda p: None)
            team.review_with_app()

        self.assertEqual(1, events.count("checker plan"))
        self.assertEqual(3, events.count("checker report"))
        self.assertEqual(["app fix 1", "app fix 2"], [e for e in events if e.startswith("app fix")])
        self.assertEqual(3, team.stats["app_check"]["rounds"])
        self.assertEqual(1, team.stats["app_check"]["broken"])

    def test_solo_gets_app_tools_and_reopens_after_edit(self):
        from sema_trial import app_driver, prompts as P, solo

        self.assertIn("<app action=", P.system(P.SOLO, {"kind": "android"}))
        self.assertNotIn("<app action=", P.system(P.BUILDER, {"kind": "android"}))
        self.assertNotIn("<app action=", P.system(P.SOLO, {"kind": "web"}))

        opened = []

        class FakeSession:
            def __init__(self, idx):
                self.idx = idx
                self.actions_used = 0
                self.last_screen = f"Screen #{idx}"
                self.closed = False

            def act(self, attrs):
                self.actions_used += 1
                return f"Act {attrs['action']} on session {self.idx}\n{self.last_screen}"

            def close(self):
                self.closed = True

        def fake_open(task, work):
            s = FakeSession(len(opened) + 1)
            opened.append(s)
            return s

        replies = iter([
            ('<app action="open"/>', "stop"),
            ('<edit path="A.kt">\n<find>val a = 1</find>\n<replace>val a = 2</replace>\n</edit>', "stop"),
            ('<app action="tap" target="#1"/>', "stop"),
            ('<done/>', "stop"),
            ('<done/>', "stop"),
        ])

        class FakeSoloLLM:
            def chat(self, role, messages, **kw):
                return next(replies)

        with tempfile.TemporaryDirectory() as tmp, \
                mock.patch.object(app_driver, "open_session", fake_open), \
                mock.patch("sema_trial.solo.visible", lambda t, w: (True, "ok")):
            start = pathlib.Path(tmp, "s"); start.mkdir()
            (start / "A.kt").write_text("val a = 1\n", encoding="utf-8")
            ws = Workspace(start, pathlib.Path(tmp, "w"))
            end = solo.run({"id": "demo", "kind": "android", "size": "small", "request": "Edit A"}, ws, FakeSoloLLM(), lambda p: None)

        self.assertEqual("finished", end)
        self.assertEqual(2, len(opened))
        self.assertTrue(opened[0].closed and opened[1].closed)


class RealCheckSuiteAndReportTests(unittest.TestCase):
    def test_all_12_real_tasks_have_valid_checker_cases_and_48_total_cases(self):
        from sema_trial import real_check_suite
        names = run.all_real_tasks()
        self.assertEqual(12, len(names))
        cases = real_check_suite.build_real_check_cases(run.load_task, names)
        self.assertEqual(48, len(cases))
        for n in names:
            sub = [c for c in cases if c["task"]["id"] == n]
            self.assertEqual(["clean", "start", "missing_part", "regression"], [c["kind"] for c in sub])
            for m in real_check_suite.load_checker_cases(run.load_task(n)):
                self.assertTrue(m["id"].startswith(n + "__"))
                self.assertTrue(m["file"].endswith(".kt"))
                self.assertTrue(m["bug"].strip())
                self.assertGreaterEqual(len(m["match_groups"]), 2)

    def test_suggest_only_never_auto_counts_and_external_verdicts_required(self):
        from sema_trial import real_check_suite
        task = run.load_task("vox-todo-count")
        case = next(c for c in real_check_suite.build_real_check_cases(run.load_task, ["vox-todo-count"]) if c["kind"] == "missing_part")
        # Shares keywords ("count", "person", "filter") but describes the wrong complaint.
        wrong_complaint = [{"file": "TodosScreen.kt", "problem": "The person filter count badge should use a bolder font."}]
        row_pending = real_check_suite._real_check_row(case, wrong_complaint, verdict=None, mode="code")
        self.assertTrue(row_pending["suggested_match"])
        self.assertFalse(row_pending["matched_bug"])
        self.assertTrue(row_pending["pending_review"])

        # External verdict "no" with reason rejects the false match cleanly.
        row_no = real_check_suite._real_check_row(
            case, wrong_complaint,
            verdict={"verdict": "no", "reason": "Mentions font weight, not showing allOpen.size instead of open.size."},
            mode="code",
        )
        self.assertFalse(row_no["matched_bug"])
        self.assertFalse(row_no["pending_review"])
        self.assertTrue(row_no["wrong_reason"])

        # External verdict "yes" with reason marks caught cleanly.
        good_complaint = [{"file": "TodosScreen.kt", "problem": "Filtered count uses allOpen.size instead of open.size for the selected person."}]
        row_yes = real_check_suite._real_check_row(
            case, good_complaint,
            verdict={"verdict": "yes", "reason": "Identifies allOpen.size instead of open.size when filtered."},
            mode="code",
        )
        self.assertTrue(row_yes["matched_bug"])
        self.assertEqual("yes", row_yes["judgment"]["verdict"])

        # Missing reason raises ValueError.
        with self.assertRaises(ValueError):
            real_check_suite._real_check_row(case, good_complaint, verdict={"verdict": "yes", "reason": ""}, mode="code")

        # Rescore preserves couldnt_check and applies keyed external verdict.
        clean_case = next(c for c in real_check_suite.build_real_check_cases(run.load_task, ["vox-todo-count"]) if c["kind"] == "clean")
        saved = {
            "model": "qwen3.5-9b", "arm": "real_check_app", "task": "vox-todo-count", "seed": 1,
            "check": real_check_suite._summarize_real_check([
                real_check_suite._real_check_row(clean_case, [], mode="app", couldnt_check=1),
                real_check_suite._real_check_row(case, good_complaint, mode="app", couldnt_check=0),
            ], mode="app"),
        }
        updated, _, new_chk = real_check_suite.rescore_real_check_result(
            saved, run.load_task,
            verdicts={f"qwen3.5-9b::{case['id']}": {"verdict": "yes", "reason": "Correctly reported unfiltered count."}},
        )
        self.assertEqual(1, new_chk["bugs_caught"])
        self.assertEqual(1, new_chk["couldnt_check_cases"])
        self.assertEqual(1, updated["check"]["bugs_caught"])

    def test_real_check_code_and_app_runners(self):
        import json as _json
        import shutil
        from sema_trial import android_repo, app_driver, real_check_suite

        def fake_prepare(task, dest, commit_override=None, skip_native_libs=False):
            d = pathlib.Path(dest)
            (d / "app" / "src" / "main" / "java" / "com" / "emilioeh" / "dinnerpicker").mkdir(parents=True, exist_ok=True)
            src_sub = "solution" if commit_override == "solution" else "start"
            shutil.copytree(pathlib.Path(task["dir"]) / src_sub, d, dirs_exist_ok=True)
            return d

        code_replies = iter([
            ('<list path="app/src"/>', "stop"),
            ('<done/>', "stop"),
            (_json.dumps({"problems": []}), "stop"),
            ('<done/>', "stop"),
            (_json.dumps({"problems": [{"file": "MainActivity.kt", "problem": "App is empty."}]}), "stop"),
            ('<done/>', "stop"),
            (_json.dumps({"problems": [{"file": "MainActivity.kt", "problem": "pickNextDinner ignores lastPicked and can pick the same dinner twice."}]}), "stop"),
            ('<done/>', "stop"),
            (_json.dumps({"problems": []}), "stop"),
        ])

        code_prompts = []
        class FakeCodeLLM:
            def chat(self, role, messages, **kw):
                code_prompts.append((role, str(messages)))
                return next(code_replies)

        with tempfile.TemporaryDirectory() as tmp, \
                mock.patch.object(android_repo, "prepare_android_workspace", fake_prepare):
            res_code = real_check_suite.run_real_check_code(FakeCodeLLM(), run.load_task, pathlib.Path(tmp) / "c", ["new-dinner-picker"])
        self.assertEqual("code", res_code["mode"])
        self.assertEqual(3, res_code["bugs_total"])
        self.assertEqual(0, res_code["bugs_caught"])  # Never auto-counted!
        self.assertEqual(2, res_code["pending_review"])  # start + missing_part suggested
        self.assertEqual(1, res_code["clean_approved"])
        for bad in ("It compiles", "existing tests", "Result of running the project"):
            self.assertTrue(all(bad not in txt for _, txt in code_prompts), bad)
        self.assertTrue(all("visible_ok" not in row for row in res_code["cases"]))

        class FakeSess:
            def __init__(self, max_actions=25):
                self.actions_used = 0
                self.last_screen = "Screen: Dinner Picker"
            def act(self, attrs):
                self.actions_used += 1
                return "Screen: empty"
            def close(self):
                pass

        app_prompts = []
        app_step = {"n": 0}
        class FakeAppLLM:
            def chat(self, role, messages, **kw):
                app_prompts.append((role, str(messages)))
                if role == "checker plan":
                    return _json.dumps({"checks": ["Can add dinner", "No repeat pick", "Rejects blank"]}), "stop"
                if role == "checker use":
                    return "<done/>", "stop"
                app_step["n"] += 1
                if app_step["n"] == 1:  # clean
                    return _json.dumps({"results": [
                        {"check": "Can add dinner", "status": "works", "evidence": "Saw Tacos"},
                        {"check": "No repeat pick", "status": "couldnt_check", "evidence": "Only tried once"},
                        {"check": "Rejects blank", "status": "works", "evidence": "Blank ignored"},
                    ]}), "stop"
                return _json.dumps({"results": [
                    {"check": "No repeat pick", "status": "broken", "evidence": "Picked Tacos twice in a row"},
                ]}), "stop"

        with tempfile.TemporaryDirectory() as tmp, \
                mock.patch.object(android_repo, "prepare_android_workspace", fake_prepare), \
                mock.patch.object(app_driver, "open_session", lambda t, w, max_actions=25: FakeSess(max_actions)), \
                mock.patch("sema_trial.real_check_suite.checks.stop_gradle_daemon", lambda w: None):
            res_app = real_check_suite.run_real_check_app(FakeAppLLM(), run.load_task, pathlib.Path(tmp) / "a", ["new-dinner-picker"])
        self.assertEqual("app", res_app["mode"])
        self.assertEqual(1, res_app["couldnt_check_cases"])
        self.assertEqual(1, res_app["clean_approved"])  # couldnt_check is NOT a false alarm
        self.assertEqual(0, res_app["bugs_caught"])  # Never auto-counted!
        self.assertTrue(all("fun pickNextDinner" not in txt for _, txt in app_prompts))
        for bad in ("It compiles", "existing tests", "Result of running the project"):
            self.assertTrue(all(bad not in txt for _, txt in app_prompts), bad)
        self.assertTrue(all("visible_ok" not in row for row in res_app["cases"]))

    def test_solo_android_has_no_24_reply_limit(self):
        from sema_trial import solo
        turns = (['<list path="app"/>'] * 26) + [
            '<edit path="A.kt">\n<find>val a = 1</find>\n<replace>val a = 2</replace>\n</edit>',
            '<done/>',
            '<done/>',
        ]
        it = iter(turns)

        class FakeLLM:
            def chat(self, role, messages, **kw):
                return next(it), "stop"

        with tempfile.TemporaryDirectory() as tmp, \
                mock.patch("sema_trial.solo.visible", lambda t, w: (True, "ok")):
            start = pathlib.Path(tmp, "s")
            start.mkdir()
            (start / "A.kt").write_text("val a = 1\n", encoding="utf-8")
            ws = Workspace(start, pathlib.Path(tmp, "w"))
            end = solo.run({"id": "demo", "kind": "android", "size": "small", "request": "Edit A"}, ws, FakeLLM(), lambda p: None)
        self.assertEqual("finished", end)

    def test_plan_real_tasks_and_report_separates_new_app_and_compares_checkers(self):
        import sys as _sys
        _sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent / "tools"))
        import plan as plan_mod

        models = {"qwen": {"file": "q.gguf", "url": "https://x/q", "bytes": 1}}
        jobs, _ = plan_mod.plan(
            {"model": "qwen", "tasks": "real", "repeats": 1, "arms": ["build_only", "real_check_code", "real_check_app"]},
            models,
            ["std-1"],
            ["cudo-map-pill", "new-dinner-picker"],
        )
        # 2 build_only + 2 real_check_code + 2 real_check_app = 6 sharded jobs
        self.assertEqual(6, len(jobs))
        code_jobs = [j for j in jobs if j["arm"] == "real_check_code"]
        app_jobs = [j for j in jobs if j["arm"] == "real_check_app"]
        self.assertEqual(["cudo-map-pill", "new-dinner-picker"], [j["task"] for j in code_jobs])
        self.assertEqual(["cudo-map-pill", "new-dinner-picker"], [j["task"] for j in app_jobs])
        self.assertTrue(all(not j["android"] for j in code_jobs))
        self.assertTrue(all(j["android"] for j in app_jobs))
        self.assertTrue(all(j["android"] for j in jobs if j["arm"] == "build_only"))

        rows = [
            {"task": "cudo-map-pill", "kind": "android", "size": "medium", "arm": "solo", "seed": 1, "model": "qwen",
             "valid": True, "end": "finished", "score": 0.5, "solved": False, "model_swaps": 0, "budget": {"written": 1000, "read": 5000, "calls": 3, "seconds": 120}},
            {"task": "cudo-map-pill", "kind": "android", "size": "medium", "arm": "chorus", "seed": 1, "model": "qwen",
             "valid": True, "end": "finished", "score": 1.0, "solved": True, "model_swaps": 2, "budget": {"written": 1200, "read": 6000, "calls": 5, "seconds": 180}},
            {"task": "new-dinner-picker", "kind": "android", "size": "medium", "arm": "solo", "seed": 1, "model": "qwen",
             "valid": True, "end": "finished", "score": 0.0, "solved": False, "budget": {"written": 800, "read": 2000, "calls": 2, "seconds": 60}},
            {"task": "new-dinner-picker", "kind": "android", "size": "medium", "arm": "chorus", "seed": 1, "model": "qwen",
             "valid": True, "end": "finished", "score": 0.0, "solved": False, "budget": {"written": 900, "read": 2200, "calls": 3, "seconds": 90}},
            # Two sharded real_check_code jobs for seed 1 that must aggregate into one row.
            {"task": "cudo-map-pill", "kind": "real_check", "size": "all", "arm": "real_check_code", "seed": 1, "model": "qwen",
             "valid": True, "end": "finished", "budget": {"written": 1000, "read": 10000},
             "check": {"bugs_caught": 2, "bugs_total": 3, "missed_bugs": 1, "pending_review": 1, "wrong_reason_flags": 1,
                       "clean_approved": 1, "clean_total": 1, "false_alarms": 0, "couldnt_check_cases": 0, "couldnt_check_items": 0}},
            {"task": "new-dinner-picker", "kind": "real_check", "size": "all", "arm": "real_check_code", "seed": 1, "model": "qwen",
             "valid": True, "end": "finished", "budget": {"written": 1000, "read": 10000},
             "check": {"bugs_caught": 1, "bugs_total": 3, "missed_bugs": 2, "pending_review": 1, "wrong_reason_flags": 2,
                       "clean_approved": 0, "clean_total": 1, "false_alarms": 1, "couldnt_check_cases": 0, "couldnt_check_items": 0}},
            {"task": "real", "kind": "real_check", "size": "all", "arm": "real_check_app", "seed": 1, "model": "qwen",
             "valid": True, "end": "finished", "budget": {"written": 3000, "read": 15000},
             "check": {"bugs_caught": 14, "bugs_total": 36, "missed_bugs": 22, "pending_review": 0, "wrong_reason_flags": 1,
                       "clean_approved": 12, "clean_total": 12, "false_alarms": 0, "couldnt_check_cases": 4, "couldnt_check_items": 6}},
        ]
        md = report.text(rows)
        self.assertIn("Separate (new app, excluded from average): **new-dinner-picker**", md)
        self.assertIn("1 tasks, 1 pairs of runs", md)
        self.assertIn("| Avg sec | 120 | 180 |", md)
        self.assertIn("| Swaps | 0.0 | 2.0 |", md)
        self.assertIn("## Real jobs by kind", md)
        self.assertIn("| Change a screen |", md)
        self.assertIn("| New app |", md)
        self.assertIn("## Real Checker Comparison — Code-reading vs App-running", md)
        self.assertIn("3/6 (2 pending)", md)
        self.assertIn("4 cases (6 items)", md)
        self.assertIn("20 points more mistakes", md)
        self.assertNotIn("Nobody got a job fully right yet", md)

        # When zero jobs are solved, report states it plainly.
        zero_rows = [dict(r, solved=False) for r in rows if r["arm"] in ("solo", "chorus")]
        self.assertIn("Nobody got a job fully right yet — the next step is easier jobs or better tools, not picking a winner.", report.text(zero_rows))

    def test_budget_model_swaps_and_workspace_restore_preserves_mtimes(self):
        import os, time
        from sema_trial.llm import Budget, LLM

        b_single = Budget(1000, 1000)
        b_single.note_model("qwen3.5-9b-q4_0")
        b_single.note_model("qwen3.5-9b-q4_0")
        self.assertEqual(0, b_single.model_swaps)
        self.assertEqual(0, b_single.as_dict()["model_swaps"])

        b_mix = Budget(1000, 1000)
        l_a = LLM("http://127.0.0.1:9", b_mix, model_name="qwen3.5-9b-q4_0")
        l_b = LLM("http://127.0.0.1:9", b_mix, model_name="ornith-1.5-9b")
        fake_resp = {"choices": [{"message": {"content": "ok"}, "finish_reason": "stop"}], "usage": {"prompt_tokens": 5, "completion_tokens": 1}}
        with mock.patch.object(LLM, "_post", return_value=fake_resp):
            l_a.chat("planner", [{"role": "user", "content": "hi"}])
            l_b.chat("builder", [{"role": "user", "content": "hi"}])
            l_b.chat("builder", [{"role": "user", "content": "hi"}])
            l_a.chat("checker", [{"role": "user", "content": "hi"}])
        self.assertEqual(2, b_mix.model_swaps)
        self.assertEqual(2, b_mix.as_dict()["model_swaps"])

        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp, "proj")
            (root / "app" / "build").mkdir(parents=True)
            unchanged = root / "Keep.kt"
            changed = root / "Edit.kt"
            unchanged.write_text("val keep = 1\n", encoding="utf-8")
            changed.write_text("val edit = 1\n", encoding="utf-8")
            (root / "app" / "build" / "Generated.kt").write_text("ignore\n", encoding="utf-8")
            old_ts = time.time() - 60
            os.utime(unchanged, (old_ts, old_ts))
            ws = Workspace(root, root)
            self.assertEqual(["Edit.kt", "Keep.kt"], ws.files())
            snap = ws.snapshot()
            changed.write_text("val edit = 2\n", encoding="utf-8")
            ws.restore(snap)
            self.assertEqual("val edit = 1\n", changed.read_text(encoding="utf-8"))
            self.assertAlmostEqual(old_ts, unchanged.stat().st_mtime, places=2)


    def test_android_plan_preserves_explore_kv_cache_prefix(self):
        import json as _json
        from sema_trial import chorus

        seen = []
        replies = iter([
            ('<search query="needle"/>', "stop"),
            ('<done/>', "stop"),
            (_json.dumps({"contracts": "", "steps": [{"title": "Edit A", "files": ["A.kt"], "what_to_do": "fix", "done_when": ["ok"]}]}), "stop"),
        ])

        class FakePlanLLM:
            def chat(self, role, messages, **kw):
                seen.append((role, [dict(m) for m in messages]))
                return next(replies)

        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp, "p")
            root.mkdir()
            (root / "A.kt").write_text("val needle = 1\n", encoding="utf-8")
            ws = Workspace(root, root)
            task = {"id": "demo", "kind": "android", "size": "small", "request": "Find needle"}
            team = chorus.Team(task, ws, FakePlanLLM(), lambda _ok: None)
            chosen = team.plan()
            self.assertIn("(2L)", ws.list_files())

        self.assertEqual(1, len(chosen["steps"]))
        self.assertEqual(["architect explore", "architect explore", "architect A"], [r for r, _ in seen])
        explore_last = seen[1][1]
        plan_msgs = seen[2][1]
        self.assertEqual(explore_last, plan_msgs[:len(explore_last)])
        self.assertEqual("Write the plan now.", plan_msgs[-1]["content"])


class BuildHelpersTests(unittest.TestCase):
    def test_dedupe_imports_in_write_and_edit(self):
        from sema_trial.workspace import dedupe_imports

        sample = (
            "package com.example\n"
            "import androidx.compose.runtime.getValue\n"
            "import android.content.Context\n"
            "import androidx.compose.ui.Alignment\n"
            "import androidx.compose.runtime.getValue\n"
            "import android.content.Context;\n"
            "import java.util.Date\n"
            "import java.sql.Date\n"
            "import foo.*\n"
            "import foo.*\n"
            "/*\n"
            "import android.content.Context\n"
            "*/\n"
            'val raw = """\n'
            "import androidx.compose.ui.Alignment\n"
            '"""\n'
        )
        cleaned, removed = dedupe_imports("Screen.kt", sample)
        self.assertEqual(3, removed)
        self.assertEqual(1, cleaned.splitlines().count("import androidx.compose.runtime.getValue"))
        self.assertIn("import java.util.Date", cleaned)
        self.assertIn("import java.sql.Date", cleaned)
        self.assertIn("/*\nimport android.content.Context\n*/", cleaned)
        self.assertIn('val raw = """\nimport androidx.compose.ui.Alignment\n"""', cleaned)

        with tempfile.TemporaryDirectory() as tmp:
            ws = Workspace(pathlib.Path(tmp, "start"), pathlib.Path(tmp, "work"))
            actions = [
                ("write", "A.kt", "import android.content.Context\nimport android.content.Context\nclass A\n"),
            ]
            notes, changed = apply(ws, actions)
            self.assertEqual(1, changed)
            self.assertIn("removed 1 duplicate import(s)", notes[0])
            self.assertTrue(notes[0].endswith("lines"))
            self.assertEqual(1, ws.read("A.kt").count("import android.content.Context"))

            edit_notes, edit_changed = apply(
                ws, [("edit", "A.kt", "class A", "import android.content.Context\nclass A")],
            )
            self.assertEqual(1, edit_changed)
            self.assertIn("removed 1 duplicate import(s)", edit_notes[0])
            self.assertTrue(edit_notes[0].endswith("edited"))
            self.assertEqual(1, ws.read("A.kt").count("import android.content.Context"))

    def test_shorten_compile_errors_compacts_real_gradle_ambiguity_dump(self):
        raw = "\n".join([
            "FAILURE: Build failed with an exception.",
            "* What went wrong:",
            "Execution failed for task ':app:compileDebugKotlin'.",
            "> Compilation error. See log for more details",
            "e: file:///tmp/work/app/src/main/java/BoardScreen.kt:195:10 ERROR CLASS: Ambiguity: getValue, [androidx/compose/runtime/getValue, kotlin/collections/getValue]",
            "fun MutableFloatState.setValue(thisObj: Any?, property: KProperty<*>, value: Float): Unit",
            "None of the following functions is applicable:",
            "e: file:///tmp/work/app/src/main/java/BoardScreen.kt:195:10 ERROR CLASS: Ambiguity: getValue, [androidx/compose/runtime/getValue, kotlin/collections/getValue]",
            "e: file:///tmp/work/app/src/main/java/BoardScreen.kt:196:26 Unresolved reference 'foo1'",
            "e: file:///tmp/work/app/src/main/java/BoardScreen.kt:197:26 Unresolved reference 'foo2'",
            "e: file:///tmp/work/app/src/main/java/BoardScreen.kt:198:26 Unresolved reference 'foo3'",
            "e: file:///tmp/work/app/src/main/java/BoardScreen.kt:199:26 Unresolved reference 'foo4'",
            "e: file:///tmp/work/app/src/main/java/BoardScreen.kt:200:26 Unresolved reference 'foo5'",
            "e: file:///tmp/work/app/src/main/java/BoardScreen.kt:201:26 Unresolved reference 'foo6' " + ("x" * 220),
        ])
        out = checks.shorten_compile_errors(raw, pathlib.Path("/tmp/work"))
        lines = out.splitlines()
        self.assertNotIn("file://", out)
        self.assertNotIn("fun MutableFloatState", out)
        self.assertNotIn("None of the following", out)
        self.assertNotIn("FAILURE:", out)
        self.assertEqual(1, sum("Ambiguity: getValue" in ln for ln in lines))
        self.assertEqual(7, len(lines))  # 6 unique errors + "... (N more errors)"
        self.assertEqual("... (1 more errors)", lines[-1])
        self.assertTrue(all(len(ln) <= 180 for ln in lines))

    def test_build_guard_reverts_broken_build_in_both_solo_and_chorus(self):
        from sema_trial import chorus, solo

        task = {"id": "android-demo", "kind": "android", "size": "small", "request": "Update A.kt"}
        # Build break reverts in both arms; compiling test failure does NOT revert.
        for arm in ("solo", "chorus"):
            with self.subTest(arm=arm), tempfile.TemporaryDirectory() as tmp:
                root = pathlib.Path(tmp, "p")
                root.mkdir()
                (root / "A.kt").write_text("val ok = 1\n", encoding="utf-8")
                ws = Workspace(root, root)
                calls = {"n": 0}
                seen = []

                def fake_vis(_task, work):
                    txt = (pathlib.Path(work) / "A.kt").read_text(encoding="utf-8")
                    if "BROKEN" in txt:
                        return False, "It does not compile:\ne: A.kt:1:1 syntax error"
                    if "TEST_FAIL" in txt:
                        return False, "It compiles, but tests that were already in the project now fail:\n- ATest.t: bad"
                    return True, "It compiles and all 1 tests already in the project pass."

                class DummyLLM:
                    def chat(self, role, messages, **kw):
                        seen.append((role, messages[-1]["content"]))
                        if role == "architect explore":
                            return "<done/>", "stop"
                        if role.startswith("architect"):
                            return '{"contracts":"","steps":[{"title":"Edit","files":["A.kt"],"what_to_do":"edit","done_when":["ok"]}]}', "stop"
                        if role == "reviewer":
                            return '{"problems":[]}', "stop"
                        if role == "checker plan":
                            return '{"checks":["ok"]}', "stop"
                        if role == "checker use":
                            return "<done/>", "stop"
                        if role == "checker report":
                            return '{"results":[{"check":"ok","status":"works","evidence":"ok"}]}', "stop"
                        calls["n"] += 1
                        if calls["n"] == 1:
                            return '<write path="A.kt">\nval x = BROKEN\n</write>', "stop"
                        if calls["n"] == 2:
                            return '<write path="A.kt">\nval x = TEST_FAIL\n</write>', "stop"
                        return '<write path="A.kt">\nval ok = 2\n</write>\n<done/>', "stop"

                    def score_options(self, *_a, **_kw):
                        return [0.9, 0.05, 0.05]

                with mock.patch("sema_trial.solo.visible", fake_vis), \
                        mock.patch("sema_trial.chorus.visible", fake_vis):
                    if arm == "solo":
                        solo.run(task, ws, DummyLLM(), lambda _ok: None)
                    else:
                        team = chorus.Team(task, ws, DummyLLM(), lambda _ok: None)
                        pl = team.plan()
                        team.build(pl, 0)
                        self.assertEqual(1, team.stats["build_reverts"])

                joined = "\n".join(c for _, c in seen)
                self.assertIn(checks.REVERT_NOTE, joined)
                # Verify direct BuildGuard non-revert on compile-ok test failure.
                g = checks.BuildGuard(ws, task)
                ws.write("A.kt", "val x = TEST_FAIL\n")
                reverted, note = g.handle(False, "It compiles, but tests that were already in the project now fail:\n- t: x")
                self.assertFalse(reverted)
                self.assertEqual("", note)
                self.assertIn("TEST_FAIL", ws.read("A.kt"))

    def test_the_many_tries_run_can_be_planned_and_stays_on_the_map_job(self):
        import json as _json

        run_cfg = _json.loads((ROOT / "runs" / "many-tries.json").read_text(encoding="utf-8"))
        models = _json.loads((ROOT / "models.json").read_text(encoding="utf-8"))
        real = sorted(p.parent.name for p in (ROOT / "real_tasks").glob("*/task.json"))
        jobs, _ = plan.plan(run_cfg, models, [], real)
        self.assertEqual(30, len(jobs))
        self.assertEqual({("cudo-map-pill", "solo"), ("cudo-map-pill", "solo_tests")},
                         {(j["task"], j["arm"]) for j in jobs})
        self.assertEqual(len(jobs), len({(j["arm"], j["seed"]) for j in jobs}))  # no try runs twice

    def test_a_run_can_start_at_a_later_seed(self):
        cfg = {"name": "x", "parts": [{"model": "m", "arms": ["solo"], "tasks": ["t"], "first_seed": 5, "repeats": 3}]}
        jobs, _ = plan.plan(cfg, {"m": {"file": "f", "url": "u", "bytes": 1}}, ["t"])
        self.assertEqual([5, 6, 7], [j["seed"] for j in jobs])


class TestsAnAgentMayRun(unittest.TestCase):
    XML = """<testsuite><testcase classname="a.OldTest" name="old"/>%s</testsuite>"""

    def visible(self, new, old_ok=True, code=1):
        with tempfile.TemporaryDirectory() as tmp:
            def fake_run(cmd, timeout, cwd=None, env=None):
                out = pathlib.Path(tmp, "app/build/test-results/testDebugUnitTest")
                out.mkdir(parents=True)
                cases = "".join(f'<testcase classname="a.MapTest" name="{n}">' +
                                ("" if ok else '<failure message="java.lang.AssertionError: It never folded."/>') + "</testcase>"
                                for n, ok in new)
                if not old_ok:
                    cases += '<testcase classname="a.OldTest" name="b"><failure message="broken"/></testcase>'
                (out / "TEST-x.xml").write_text(self.XML % cases)
                return code, "", ""
            with mock.patch("sema_trial.checks._run", fake_run):
                return checks.visible({"kind": "android", "with_tests": ["app/src/MapTest.kt"]}, tmp)

    def test_failing_request_tests_are_told_in_plain_words_and_never_read_as_a_broken_build(self):
        passed, told = self.visible([("folds", False), ("opens", True)])
        self.assertFalse(passed)
        self.assertEqual("It compiles. Tests for this request: 1 of 2 pass.\n- folds: It never folded.\n"
                         "All 1 tests that were already in the project pass.", told)
        self.assertEqual((1, 1), told.rank)
        self.assertFalse(checks.build_broke({"kind": "android"}, passed, told))

    def test_all_passing_and_old_tests_broken(self):
        self.assertTrue(self.visible([("folds", True)], code=0)[0])
        passed, told = self.visible([("folds", True)], old_ok=False)
        self.assertFalse(passed)
        self.assertEqual((0, 1), told.rank)

    def test_the_tests_can_be_read_but_not_changed(self):
        with tempfile.TemporaryDirectory() as tmp:
            pathlib.Path(tmp, "MapTest.kt").write_text("check\n")
            ws = Workspace(tmp, tmp)
            ws.locked = {"MapTest.kt"}
            for tag in ('<write path="MapTest.kt">\nx\n</write>', '<delete path="./MapTest.kt"/>',
                        '<edit path="MapTest.kt"><find>check</find><replace>x</replace></edit>'):
                notes, changed = apply(ws, parse(tag)[0])
                self.assertEqual(0, changed)
                self.assertIn("refused", notes[0])
            self.assertEqual("check\n", ws.read("MapTest.kt"))
            self.assertIn("check", ws.read_lines("MapTest.kt"))

    def test_only_one_group_is_told_about_the_tests(self):
        from sema_trial import prompts
        self.assertEqual("", prompts.request_tests({"id": "x"}))
        self.assertIn("MapTest.kt", prompts.request_tests({"with_tests": ["MapTest.kt"]}))

    def test_an_agent_that_starts_a_new_page_sees_its_own_changes(self):
        from sema_trial import prompts
        with tempfile.TemporaryDirectory() as tmp:
            pathlib.Path(tmp, "A.kt").write_text("old\n")
            ws = Workspace(tmp, tmp)
            self.assertIn("not changed any file", prompts.changes_so_far(ws))
            ws.write("A.kt", "new\n")
            self.assertIn("+new", prompts.changes_so_far(ws))

    def test_making_room_shortens_the_oldest_pages_and_keeps_the_rest(self):
        from sema_trial import solo
        page = lambda role, mark, n: {"role": role, "content": mark + "x" * n}
        talk = [page("system", "rules", 100), page("user", "the request", 100)]
        for i in range(8):
            talk += [page("assistant", f"look {i}", 20), page("user", f"page {i} ", 1000)]
        out = solo.make_room(talk, limit=8000)
        self.assertLessEqual(solo.size(out), 8000)
        self.assertEqual(talk[:2], out[:2])
        self.assertEqual(talk[-4:], out[-4:])
        self.assertTrue(out[3]["content"].startswith("page 0 "))
        self.assertTrue(out[3]["content"].endswith(solo.LEFT_OUT))
        self.assertEqual(len(talk), len(out))
        self.assertEqual(1007, len(talk[3]["content"]))  # the original is not touched

    def test_an_agent_that_only_looks_around_is_asked_to_decide(self):
        from sema_trial import prompts, solo
        told, thinks = [], []

        class Looker:
            def chat(self, role, messages, think=0, **kw):
                told.append(messages[-1]["content"])
                thinks.append(think)
                if len(told) > 9:
                    raise BudgetExhausted()
                return '<search query="map"/>', "stop"

        with tempfile.TemporaryDirectory() as tmp:
            pathlib.Path(tmp, "A.kt").write_text("map\n")
            with self.assertRaises(BudgetExhausted):
                solo.run({"id": "x", "kind": "android", "size": "small", "request": "r"}, Workspace(tmp, tmp), Looker(), lambda p: None)
        self.assertEqual([8], [i for i, t in enumerate(told) if prompts.LOOKED_ENOUGH in t])
        self.assertEqual(1500, thinks[8])
        self.assertEqual([0] * 7, thinks[1:8])

    def test_the_hidden_tests_are_not_shown_or_copied(self):
        folder = ROOT / "real_tasks" / "cudo-map-pill"
        mine = [p.read_text() for p in (folder / "run_tests").glob("*.kt")]
        self.assertTrue(mine)
        for text in mine:
            self.assertNotIn("Hidden", text)
            self.assertNotIn("Regex", text)

    def test_gradle_memory_flags_and_driver_daemon_cleanup(self):
        from sema_trial import app_driver, checks

        seen_cmds = []

        def fake_run(cmd, timeout, cwd=None, env=None):
            seen_cmds.append(list(cmd))
            return 0, "", ""

        with tempfile.TemporaryDirectory() as tmp:
            work = pathlib.Path(tmp, "proj")
            hidden_dir = pathlib.Path(tmp, "task", "hidden")
            hidden_dir.mkdir(parents=True)
            (hidden_dir / "HTest.kt").write_text("package com.example\nclass HTest\n", encoding="utf-8")
            work.mkdir(parents=True)
            task = {"id": "demo", "dir": str(pathlib.Path(tmp, "task")), "hidden_checks": 1}

            with mock.patch.object(checks, "_run", fake_run):
                checks.android_visible(task, work)
                checks.android_hidden(task, work)

            self.assertEqual(2, len(seen_cmds))
            for cmd in seen_cmds:
                for flag in checks.GRADLE_MEM_FLAGS:
                    self.assertIn(flag, cmd)

            stopped = []
            popen_cmds = []

            class FakeProc:
                def poll(self):
                    return 0

                def wait(self, timeout=None):
                    return 0

            def fake_popen(cmd, stdout=None, stderr=None, env=None):
                popen_cmds.append(list(cmd))
                return FakeProc()

            with mock.patch.object(checks, "stop_gradle_daemon", lambda w: stopped.append(str(w))), \
                    mock.patch.object(app_driver.subprocess, "Popen", fake_popen):
                sess = app_driver.AppSession({"id": "cudo-map-pill", "repo": "EmilioEH/cudo"}, work)
                with self.assertRaises(app_driver.AppSessionError):
                    sess.start()

            self.assertEqual(1, len(popen_cmds))
            for flag in checks.GRADLE_MEM_FLAGS:
                self.assertIn(flag, popen_cmds[0])
            # Called once before Popen in start() and once during close() cleanup.
            self.assertEqual(2, len(stopped))


if __name__ == "__main__":
    unittest.main()
