"""What a GitHub job runs: starts the model it needs, one at a time like the phone, and works until the time is up."""
import json
import os
import socket
import subprocess
import sys
import time
import urllib.request

PORT = 8080
URL = f"http://127.0.0.1:{PORT}"


class Server:
    """Holds one model in memory. Asking for another one swaps them, as the phone has to."""

    def __init__(self, binary, folder, models):
        self.binary, self.folder, self.models, self.proc, self.name, self.swaps = binary, folder, models, None, None, 0

    def use(self, name, ctx=32768):
        ready = json.loads(os.environ.get("NIGHT_URLS") or "{}")
        if name in ready:  # a bigger computer that holds all of them at once
            return ready[name]
        if self.name == name and self.proc and self.proc.poll() is None:
            return URL
        self.stop()
        m = self.models[name]
        log = open(f"server-{name}.log", "a")
        for _ in range(60):  # right after the app was closed the old one may still be letting go of its place
            with socket.socket() as door:
                door.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
                try:
                    door.bind(("127.0.0.1", PORT))
                    break
                except OSError:
                    time.sleep(1)
        self.proc = subprocess.Popen([self.binary, "-m", os.path.join(self.folder, m["file"]), "--host", "127.0.0.1", "--port", str(PORT), "-c", str(ctx),
                                      "-np", "1", "-t", os.environ.get("NIGHT_THREADS", "4"), "--jinja", "--reasoning-format", "deepseek", "--no-mmproj", "--cache-ram", "0", "--ctx-checkpoints", "4", "-fa", "on", "-ctk", "q8_0", "-ctv", "q8_0", *m.get("args", "").split()], stdout=log, stderr=log)
        for _ in range(300):
            try:
                urllib.request.urlopen(URL + "/health", timeout=2)
                self.name, self.swaps = name, self.swaps + 1
                return URL
            except Exception:
                if self.proc.poll() is not None:
                    break
                time.sleep(1)
        raise RuntimeError(f"{name} did not start: " + open(f"server-{name}.log").read()[-1500:])

    def stop(self):
        if self.proc:
            self.proc.kill()
            self.proc.wait()
        self.proc = self.name = None


def series_job(job, server):
    """The whole series on one request, then the hidden tests for every try. Nothing of them goes back in."""
    import pathlib
    import shutil

    from sema_trial import android_repo, checks, run as trial
    from sema_trial.workspace import Workspace

    from . import app, series
    task = trial.load_task(job["task"])
    app.AI = app.needs_ai(task["request"])
    root = pathlib.Path("work").resolve()
    fresh, work = root / "fresh", root / "work"
    android_repo.prepare_android_workspace(task, fresh)
    shutil.copytree(fresh, work, dirs_exist_ok=True)
    start = Workspace(fresh, fresh).snapshot()
    ws = Workspace(work, work)
    task["bare"] = str(android_repo.ensure_bare_repo(task["repo"], task["start_commit"]))
    folder = pathlib.Path("results")
    folder.mkdir(exist_ok=True)
    path = folder / f"series-{job['model'].replace('+', '-')}__{job['task']}__{job['seed']}.json"

    if job["options"].get("compare", True):
        job["options"]["old"] = str(fresh)
    job["options"]["live"] = str(folder / f"live-{path.name}")

    def keep(out):
        slim = {**out, "tries": [{k: v for k, v in t.items() if k != "files"} for t in out["tries"]]}
        path.write_text(json.dumps({"task": job["task"], "models": job["models"], "options": job["options"], **slim}, indent=1), encoding="utf-8")

    try:
        out = series.run(task, ws, start, server, job["models"], job["minutes"] * 60, job["seed"], job["options"], on_try=keep)
        server.stop()
        for t in out["tries"]:
            if t["diff"] and task["hidden_checks"]:
                ws.restore({**start, **t["files"]})
                for f in set(start) - set(t["files"]):
                    (ws.work / f).unlink(missing_ok=True)
                h = checks.hidden(task, ws.work)
                t.update(passed=h["passed"], total=h["total"], hidden=h["results"])
            else:
                t.update(passed=0, total=task["hidden_checks"], hidden=[])
            t["solved"] = t["passed"] == t["total"]
            keep(out)
            print(f"try {t['n']}: {t['passed']}/{t['total']} {t['maker']} {t['end']} {t['fell_back']} yes/no: {[v['works'] for v in t['verdicts']]} {t['seconds']} s", flush=True)
        print("picked try", out["picked"])
    finally:
        checks.stop_gradle_daemon(work)
    return 0


def closed_by_android(job):
    """Runs the job the way a phone does it: every now and then the app is closed without a word, and started again."""
    import pathlib
    import random
    import shutil
    dice, left, n = random.Random(job["seed"]), int(job["options"]["closes"]), 0
    env = {**os.environ, "NIGHT_SAVED": os.path.abspath("saved"), "JOB": json.dumps({**job, "options": {k: v for k, v in job["options"].items() if k not in ("closes", "closes_s")}})}
    lo, hi = job["options"].get("closes_s", [60, 600])
    while True:
        n += 1
        t0, have = time.time(), len(list(pathlib.Path("saved").glob("*.json")))
        p = subprocess.Popen([sys.executable, "-m", "night.shift"], env=env, start_new_session=True)
        try:
            code = p.wait(timeout=dice.uniform(lo, hi) if left > 0 else None)
            print(f"start {n}: {have} things were saved before, finished after {time.time() - t0:.0f} s, closed {n - 1} times", flush=True)
            return code
        except subprocess.TimeoutExpired:
            os.killpg(p.pid, 9)
            p.wait()
            if os.environ.get("GITHUB_ACTIONS"):  # there nothing else runs; a builder that hangs on would keep files of the old folder open
                subprocess.run(["pkill", "-9", "-f", "GradleDaemon"])
            left -= 1
            print(f"start {n}: {have} things were saved before, closed after {time.time() - t0:.0f} s", flush=True)
            shutil.rmtree("work", ignore_errors=True)  # nothing of it is needed, and it may be half written


def main():
    from . import run
    job = json.loads(os.environ["JOB"])
    if job["options"].get("closes"):
        return closed_by_android(job)
    server = Server(os.environ["SERVER"], "../model", run.MODELS)
    try:
        if job["options"].get("eval_tester"):
            from . import eval_tester
            return eval_tester.main(job, server)
        if job["options"].get("findplan"):
            from . import findplan
            return findplan.main(job, server)
        if job["options"].get("series"):
            return series_job(job, server)
        url = server.use(job["model"].split("+")[0])
        sys.argv = ["run", "--task", job["task"], "--model", job["model"].split("+")[0], "--url", url, "--minutes", str(job["minutes"]), "--tries", str(job["tries"]),
                    "--first-seed", str(job["seed"]), "--options", json.dumps(job["options"]), "--out", "results"]
        return run.main()
    finally:
        server.stop()


if __name__ == "__main__":
    sys.exit(main())
