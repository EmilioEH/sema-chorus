"""The bench: builds and tries one of his apps here, and lets the phone do all the thinking. The files between the two are in docs/bridge.md.

  python -m night.bridge --door <checkout of the bench's repository, on the job's branch>
"""
import argparse
import base64
import datetime
import json
import os
import pathlib
import re
import shutil
import struct
import subprocess
import sys
import threading
import time
import traceback
import zlib

from . import model as M

PATIENCE = 30 * 60  # as long the bench waits for a phone that says nothing
MODELS = json.loads(pathlib.Path(__file__).with_name("models.json").read_text(encoding="utf-8"))
QUIET = "[skip ci]"
DOING = {"pick": "Looking for the place in the app", "plan": "Planning the change", "replan": "Planning the change", "step": "Writing the change",
         "lines": "Fixing what didn't build", "reason": "Working out what is still wrong", "judge": "Checking what is different now"}


class Gone(BaseException):
    """The phone went away, or he called it off. Not an Exception, so that nothing on the way mistakes it for a failed try."""


class Door:
    """The job's branch. Reads and writes through git, because GitHub counts its other calls and an evening of looking would use them up."""

    def __init__(self, folder):
        self.folder, self.lock, self.seen = pathlib.Path(folder), threading.RLock(), None
        self.branch = self._git("rev-parse", "--abbrev-ref", "HEAD").strip()

    def _git(self, *args, ok=True):
        r = subprocess.run(["git", "-C", str(self.folder), *args], capture_output=True, text=True, errors="replace", timeout=120)
        if ok and r.returncode:
            raise OSError(f"git {args[0]}: {r.stderr.strip()[-300:]}")
        return r.stdout

    def look(self):
        """Gets what is new. False when nothing is, or when there is no connection right now."""
        with self.lock:
            try:
                self._git("fetch", "-q", "origin", self.branch)
                self._git("reset", "-q", "--hard", "FETCH_HEAD")
            except (OSError, subprocess.TimeoutExpired):
                return False
            now = self._git("rev-parse", "HEAD")
            new, self.seen = now != self.seen, now
            return new

    def read(self, path):
        with self.lock:
            f = self.folder / path
            return f.read_text(encoding="utf-8") if f.is_file() else None

    def write(self, files, tries=8):
        """Puts files on the branch in one go. The other side may write in the same moment, then it goes again on top of that."""
        with self.lock:
            for n in range(tries):
                try:
                    self._git("fetch", "-q", "origin", self.branch)
                    self._git("reset", "-q", "--hard", "FETCH_HEAD")
                    for path, what in files.items():
                        f = self.folder / path
                        f.parent.mkdir(parents=True, exist_ok=True)
                        f.write_bytes(what if isinstance(what, bytes) else what.encode())
                    self._git("add", "-A")
                    if not self._git("status", "--porcelain").strip():
                        return
                    self._git("-c", "user.name=sema-bench", "-c", "user.email=bench@users.noreply.github.com", "commit", "-qm", f"{sorted(files)[0]} {QUIET}")
                    self._git("push", "-q", "origin", f"HEAD:{self.branch}")
                    return
                except (OSError, subprocess.TimeoutExpired) as e:
                    last = e
                    time.sleep(min(30, 1 + 2 * n))
            raise OSError(f"could not write to the branch: {last}")


def now():
    return datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


class Phone:
    """Stands where the model server stands elsewhere: a question becomes a file, and the phone puts the answer next to it."""

    def __init__(self, door, models=MODELS, patience=PATIENCE, every=4):
        self.door, self.models, self.patience, self.every, self.n = door, models, patience, every, 0
        self.said, self.stopped = {"state": "building", "says": "Getting your app"}, threading.Event()
        self.timer = threading.Thread(target=self._alive, daemon=True)

    # what the series asks of a server
    def use(self, name, ctx=None):
        return self

    def stop(self):
        pass

    def tell(self, state, says):
        """What he reads under the pearl."""
        self.said = {"state": state, "says": says}
        self.door.write({"status.json": json.dumps({**self.said, "at": now()})})

    def _alive(self):
        while not self.stopped.wait(240):
            try:
                self.door.write({"status.json": json.dumps({**self.said, "at": now()})}, tries=2)
            except OSError:
                pass

    def ask(self, file, body, left, role="", blocks=0):
        self.n += 1
        number = f"{self.n:04d}"
        q = {"model": file, "body": body}
        if blocks:
            q["blocks"] = blocks  # the phone may stop its model after so many blocks of code, the rest is thrown away
        self.said = {"state": "asking", "says": DOING.get(role, "Thinking")}
        self.door.write({f"ask/{number}.json": json.dumps(q), "status.json": json.dumps({**self.said, "at": now()})})
        t0 = time.time()
        while True:
            self.door.look()
            if self.door.read("stop.json") is not None:
                raise Gone("called off")
            got = self.door.read(f"answer/{number}.json")
            if got is not None:
                break
            if time.time() - t0 > self.patience:
                raise Gone("left")
            if time.time() - t0 > max(60, left):
                raise M.OutOfTime()
            time.sleep(self.every)
        self.said = {"state": "building", "says": "Building your app and trying it out"}
        a = json.loads(got)
        if a.get("error"):
            if "too long" in a["error"].lower():
                raise M.TooLong(a["error"])
            raise RuntimeError(f"the phone said: {a['error'][:300]}")
        r = a["answer"]
        if not (isinstance(r, dict) and r.get("choices")):
            raise RuntimeError("the phone's answer has nothing in it")
        return r


def task_of(job, commit):
    wish = job["wish"].strip()
    if job.get("answers"):
        wish += "\n" + "\n".join(a.strip() for a in job["answers"] if a.strip())
    return {"id": "his-wish", "kind": "android", "repo": job["app"], "start_commit": commit, "real_commit": commit, "request": wish, "dir": "", "hidden_checks": 0}


def newest(repo):
    """The commit the app is at now."""
    out = subprocess.run(["git", "ls-remote", f"https://github.com/{repo}.git", "HEAD"], capture_output=True, text=True, timeout=120, check=True).stdout
    return out.split()[0]


def changed(before, after):
    """Whole files that are new or different, and null for those that are gone."""
    return ([{"path": p, "text": t} for p, t in sorted(after.items()) if before.get(p) != t] + [{"path": p, "text": None} for p in sorted(set(before) - set(after))])


def png(shot):
    """The picture of a screen (app.play) as a PNG file."""
    w, h = shot["width"], shot["height"]
    raw = zlib.decompress(base64.b64decode(shot["picture"]))
    scale = int(round((len(raw) / 3 / (w * h)) ** 0.5)) or 1
    w, h = w * scale, h * scale
    rows = b"".join(b"\0" + raw[y * w * 3:(y + 1) * w * 3] for y in range(h))
    part = lambda kind, data: struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    return b"\x89PNG\r\n\x1a\n" + part(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + part(b"IDAT", zlib.compress(rows, 9)) + part(b"IEND", b"")


def result_of(out, start, commit):
    """What goes back to the phone. Nothing in it says more than what was seen."""
    t = next((t for t in out["tries"] if t["n"] == out["picked"]), None)
    if not t or not t.get("diff"):
        return {"right": False, "says": [], "checked": [], "open": ["I found no way to do it. Your app is as it was."], "files": [], "base": commit, "app": ""}
    v = t["verdicts"][-1] if t["verdicts"] else None
    right = bool(t.get("works") or v and v["works"])
    builds = t.get("fell_back") != "does not work"
    said = [s.strip() for s in re.split(r"(?<=[.!?])\s+", t.get("summary") or "") if s.strip()]
    return {"right": right, "says": said[:6],
            "checked": (["It builds, and the app's own tests pass"] if builds else []) + ([f"I used the app, and it holds all {t['tests']} tests of the plan" if t.get("tests") else "I used the app before and after. What you asked for is there, and nothing else went differently"] if right else []),
            "open": [str(p)[:300] for p in ((v or {}).get("problems") or [])][:6] or ([] if right else ["I couldn't check that it does what you asked for"]),
            "files": changed(start, t["files"]), "base": commit, "app": ""}


def work(door, phone, options=None, build=None):
    """Does the job on the branch. [build] is for tests, it stands in for the real series."""
    job = json.loads(door.read("job.json"))
    phone.timer.start()
    phone.tell("building", "Getting your app")
    commit = job.get("commit") or newest(job["app"])
    task = task_of(job, commit)
    out, start, pictures = (build or real)(task, job, phone, options or {})
    for t in out["tries"] if job.get("plan") else []:
        t["tests"] = len(job["plan"].get("tests") or [])
    result = result_of(out, start, commit)
    if task.get("outdated"):
        result["checked"] = [c.replace("the app's own tests pass", "all other tests of the app pass") for c in result["checked"]]
        result["open"].append("These tests of the app still look for what is gone now, so they have to change too: " + ", ".join(n.split(".", 3)[-1] for n in task["outdated"][:5]))
    door.write({"result/result.json": json.dumps(result), **{f"result/{k}": v for k, v in pictures.items()}, "status.json": json.dumps({"state": "done", "says": "Done", "at": now()})})
    return result


def real(task, job, phone, options):
    from sema_trial import android_repo, checks
    from sema_trial.workspace import Workspace

    from . import app, jobs, series
    app.AI = app.needs_ai(task["request"])
    root = pathlib.Path("work").resolve()
    fresh, copy = root / "fresh", root / "work"
    android_repo.prepare_android_workspace(task, fresh)
    shutil.copytree(fresh, copy, dirs_exist_ok=True)
    start = Workspace(fresh, fresh).snapshot()
    ws = Workspace(copy, copy)
    task["bare"] = str(android_repo.ensure_bare_repo(task["repo"], task["start_commit"]))
    pathlib.Path("results").mkdir(exist_ok=True)
    o = {"series": True, "checker": "qwen", "past": True, "atlas": True, "drafts": 3, "plan": True, "limit": 22000, "try_minutes": 100, "tries": 1, "old": str(fresh), "live": "results/live.json", **options}
    if job.get("plan"):
        plan = pathlib.Path("results/plan.json")
        plan.write_text(json.dumps({**job["plan"], "wish": task["request"]}), encoding="utf-8")
        o["job"] = str(plan)
        o.update(plan=False, atlas=False, rounds=0)  # the tests of the plan decide, nobody looks around in the app once more
    try:
        out = series.run(task, ws, start, phone, ["qwen" if job.get("plan") else "spark"], o.pop("minutes", 330) * 60, 1, o)
        phone.tell("building", "Taking pictures")
        best = next((t for t in out["tries"] if t["n"] == out["picked"]), None)
        pictures = {}
        if best and best.get("diff"):
            ws.restore({**start, **best["files"]})
            pictures = shots(fresh, copy, [jobs._ways(t) for t in job["plan"].get("tests") or []] if job.get("plan") else out.get("ways"))
    finally:
        checks.stop_gradle_daemon(copy)
    return out, start, pictures


def shots(old, new, ways, most=2):
    """Before and after, at the touch that this change is about."""
    from . import app
    ways = list(ways or [])[:most] or [[]]
    pictures = {}
    try:
        for name, work_ in (("before", old), ("after", new)):
            got, _ = app.play(work_, ways, sharp=2)
            for i, seen in enumerate(got):
                last = [s for s in seen if s.get("picture")][-1:]
                if last:
                    pictures[f"{name}{'' if i == 0 else f'-{i + 1}'}.png"] = png(last[0])
    except Exception as e:
        print("no pictures:", e, flush=True)
    return pictures


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--door", required=True)
    p.add_argument("--options", default="{}")
    a = p.parse_args()
    door = Door(a.door)
    door.look()
    phone = Phone(door)
    if door.read("job.json") is None:
        print("There is no job on this branch.")
        return 1
    if door.read("result/result.json") is not None or door.read("stop.json") is not None:
        print("This job is over already.")
        return 0
    try:
        r = work(door, phone, json.loads(a.options))
        print("right" if r["right"] else "not right", len(r["files"]), "files")
        return 0
    except Gone as e:
        if str(e) == "left":
            phone.tell("left", "I waited half an hour for your phone")
        print("stopped:", e)
        return 0
    except Exception:
        traceback.print_exc()
        phone.tell("failed", "Something broke on the computer that builds your app")
        return 1
    finally:
        phone.stopped.set()


if __name__ == "__main__":
    sys.exit(main())
