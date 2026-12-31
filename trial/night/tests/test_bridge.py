"""The bench's half of the bridge, with a phone that is played here. Run: cd trial && python3 -m unittest night.tests.test_bridge"""
import base64
import json
import pathlib
import subprocess
import tempfile
import threading
import time
import unittest
import zlib

from .. import bridge, model


def git(folder, *args):
    subprocess.run(["git", "-C", str(folder), "-c", "user.name=t", "-c", "user.email=t@t", *args], check=True, capture_output=True)


class BridgeTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        t = pathlib.Path(self.tmp.name)
        subprocess.run(["git", "init", "-q", "--bare", str(t / "far.git")], check=True)
        subprocess.run(["git", "init", "-q", "-b", "chorus/bench-1", str(t / "a")], check=True)
        job = {"version": 1, "app": "EmilioEH/cudo", "commit": "abc", "wish": "Make it blue.", "answers": ["The map."]}
        (t / "a/job.json").write_text(json.dumps(job))
        git(t / "a", "add", "-A")
        git(t / "a", "commit", "-qm", "job")
        git(t / "a", "remote", "add", "origin", str(t / "far.git"))
        git(t / "a", "push", "-q", "origin", "HEAD")
        subprocess.run(["git", "clone", "-q", "-b", "chorus/bench-1", str(t / "far.git"), str(t / "b")], check=True)
        self.bench, self.other, self.over = bridge.Door(t / "a"), bridge.Door(t / "b"), threading.Event()
        self.phone = bridge.Phone(self.bench, every=0.02)

    def tearDown(self):
        self.over.set()
        self.phone.stopped.set()
        self.tmp.cleanup()

    def play(self, answer):
        """A phone that answers every open question."""
        self.got = []

        def go():
            while not self.over.is_set():
                self.other.look()
                for n in range(1, 9):
                    q = self.other.read(f"ask/{n:04d}.json")
                    if q and self.other.read(f"answer/{n:04d}.json") is None:
                        self.got.append(json.loads(q))
                        self.other.write({f"answer/{n:04d}.json": json.dumps(answer(n, json.loads(q)))})
                time.sleep(0.02)
        threading.Thread(target=go, daemon=True).start()

    def llm(self, left=3600):
        return model.Model(self.phone.use("spark"), bridge.MODELS["spark"], "spark", time.time() + left, [])

    def test_a_question_goes_out_and_the_answer_comes_back(self):
        self.play(lambda n, q: {"answer": {"choices": [{"message": {"content": f"answer {n}"}, "finish_reason": "stop"}], "usage": {"completion_tokens": 3, "prompt_tokens": 9}}, "seconds": 1})
        me = self.llm()
        self.assertEqual("answer 1", me.chat([{"role": "user", "content": "hi"}], role="step", blocks=1)["content"])
        self.assertEqual("answer 2", me.chat([{"role": "user", "content": "again"}], role="judge")["content"])
        self.assertEqual((bridge.MODELS["spark"]["file"], 1), (self.got[0]["model"], self.got[0]["blocks"]))
        self.assertEqual("hi", self.got[0]["body"]["messages"][0]["content"])
        self.other.look()
        self.assertEqual("Checking what is different now", json.loads(self.other.read("status.json"))["says"])
        self.assertIn("[skip ci]", self.other._git("log", "-3", "--format=%s"))

    def test_too_long_and_other_trouble(self):
        self.play(lambda n, q: {"error": "too long" if n == 1 else "no such model"})
        with self.assertRaises(model.TooLong):
            self.llm().chat([{"role": "user", "content": "hi"}])
        with self.assertRaisesRegex(RuntimeError, "no such model"):
            self.llm().chat([{"role": "user", "content": "hi"}])

    def test_a_phone_that_sleeps_and_a_job_that_is_called_off(self):
        self.phone.patience = 0.1
        with self.assertRaisesRegex(bridge.Gone, "left"):
            self.llm().chat([{"role": "user", "content": "hi"}])
        self.phone.patience = 60
        self.other.write({"stop.json": "{}"})
        with self.assertRaisesRegex(bridge.Gone, "called off"):
            self.llm().chat([{"role": "user", "content": "hi"}])

    def test_both_write_at_once(self):
        a = threading.Thread(target=lambda: [self.bench.write({f"ask/{n}.json": "a"}) for n in range(8)])
        b = threading.Thread(target=lambda: [self.other.write({f"answer/{n}.json": "b"}) for n in range(8)])
        [x.start() for x in (a, b)]
        [x.join() for x in (a, b)]
        self.bench.look()
        self.assertEqual(16, len(list(self.bench.folder.glob("a*/*.json"))))

    def test_a_whole_job(self):
        self.play(lambda n, q: {"answer": {"choices": [{"message": {"content": "blue"}, "finish_reason": "stop"}]}})

        def series(task, job, phone, options):
            self.assertEqual("Make it blue.\nThe map.", task["request"])
            said = self.llm().chat([{"role": "user", "content": task["request"]}])["content"]
            t = {"n": 1, "diff": "x", "fell_back": None, "files": {"a.kt": said, "same.kt": "s"}, "summary": "The map is blue. It stays blue.", "verdicts": [{"works": True, "problems": [], "asked_for": ""}]}
            return {"tries": [t], "picked": 1}, {"a.kt": "red", "same.kt": "s", "old.kt": "o"}, {"before.png": b"1"}
        bridge.work(self.bench, self.phone, build=series)
        self.other.look()
        r = json.loads(self.other.read("result/result.json"))
        self.assertTrue(r["right"])
        self.assertEqual(["The map is blue.", "It stays blue."], r["says"])
        self.assertEqual([{"path": "a.kt", "text": "blue"}, {"path": "old.kt", "text": None}], r["files"])
        self.assertEqual("done", json.loads(self.other.read("status.json"))["state"])
        self.assertEqual("1", self.other.read("result/before.png"))

    def test_it_says_when_it_did_not_work(self):
        t = {"n": 1, "diff": "x", "fell_back": None, "files": {"a": "2"}, "summary": "", "verdicts": [{"works": False, "problems": ["The map is red."]}]}
        r = bridge.result_of({"tries": [t], "picked": 1}, {"a": "1"}, "c")
        self.assertEqual((False, ["The map is red."]), (r["right"], r["open"]))
        self.assertNotIn("What you asked for", str(r["checked"]))
        self.assertEqual([], bridge.result_of({"tries": [{**t, "diff": ""}], "picked": 1}, {}, "c")["files"])

    def test_a_picture(self):
        raw = bytes([255, 0, 0] * 6)
        p = bridge.png({"width": 3, "height": 2, "picture": base64.b64encode(zlib.compress(raw)).decode()})
        self.assertEqual(b"\x89PNG", p[:4])
        self.assertEqual((3).to_bytes(4, "big") + (2).to_bytes(4, "big"), p[16:24])


if __name__ == "__main__":
    unittest.main()
