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


if __name__ == "__main__":
    unittest.main()
