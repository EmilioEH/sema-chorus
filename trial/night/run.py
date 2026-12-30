"""Runs one job until its time is up: try after try, each scored afterwards by the hidden tests, which no model ever sees.

  python -m night.run --task cudo-map-pill --model nanbeige --url http://127.0.0.1:8080 --minutes 300 --out results
"""
import argparse
import json
import pathlib
import shutil
import sys
import time
import traceback

from sema_trial import android_repo, checks, run as trial
from sema_trial.workspace import Workspace

from . import coder, model as M, review, tester

MODELS = json.loads(pathlib.Path(__file__).with_name("models.json").read_text(encoding="utf-8"))


class Live(list):
    """A log that is also written to disk now and then, so a long run can be read while it works."""

    def __init__(self, path=None):
        super().__init__()
        self.path, self.at = path, 0.0

    def append(self, x):
        super().append(x)
        if self.path and time.time() - self.at > 60:
            self.at = time.time()
            pathlib.Path(self.path).write_text(json.dumps(list(self)), encoding="utf-8")


def one_try(task, ws, name, url, deadline, seed, options):
    log, t0 = Live(options.get("live")), time.time()
    llm = M.Model(url, MODELS[name], name, deadline, log, seed=seed)
    look = {"read": lambda: review.reviewer(llm), "hands": lambda: tester.reviewer(lambda: llm, log)}.get(options.get("review"), lambda: None)()
    t = coder.Try(task, ws, llm, log, reviewer=look, limit=options.get("limit", 26_000))
    out = {"model": name, "seed": seed}
    try:
        out["end"] = t.run()
    except M.OutOfTime:
        out["end"] = "out of time"
    except Exception as e:  # one broken try must not lose the others
        out["end"] = f"the rig broke: {type(e).__name__}: {e}"[:400]
        out["trace"] = traceback.format_exc()[-2500:]
    out["seconds"] = round(time.time() - t0)
    try:
        out["fell_back"] = coder.keep_best(t)
        out["diff"] = ws.diff()
        if out["diff"]:
            h = checks.hidden(task, ws.work)
            out.update(passed=h["passed"], total=h["total"], hidden=h["results"])
        else:
            out.update(passed=0, total=task["hidden_checks"], hidden=[])
    except Exception as e:
        out.update(passed=0, total=task["hidden_checks"], hidden=[], score_error=str(e)[:300])
    out.update(solved=out["passed"] == out["total"], summary=getattr(t, "summary", ""), stats=t.stats, usage=llm.as_dict(), log=log)
    return out


def main():
    p = argparse.ArgumentParser()
    for k in ("task", "model", "url", "out"):
        p.add_argument("--" + k, required=True)
    p.add_argument("--minutes", type=float, default=300)
    p.add_argument("--tries", type=int, default=50)
    p.add_argument("--first-seed", type=int, default=1)
    p.add_argument("--options", default="{}")
    a = p.parse_args()
    options = json.loads(a.options)
    task = trial.load_task(a.task)
    stop = time.time() + a.minutes * 60
    root = pathlib.Path("work").resolve()
    fresh, work = root / "fresh", root / "work"
    android_repo.prepare_android_workspace(task, fresh)
    shutil.copytree(fresh, work, dirs_exist_ok=True)
    start = Workspace(fresh, fresh).snapshot()
    ws = Workspace(work, work)
    out = pathlib.Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    options["live"] = str(out / f"live-{a.model}__{a.task}__{a.first_seed}.json")
    tries = []
    try:
        for n in range(a.tries):
            if time.time() > stop - 25 * 60 and tries:
                break
            ws.restore(start)
            ws.original = dict(start)
            r = one_try(task, ws, a.model, a.url, stop - 8 * 60, a.first_seed + n, options)
            tries.append(r)
            print(f"try {n + 1}: {r['passed']}/{r['total']} {r['end']} {r['fell_back'] if 'fell_back' in r else ''} {r['seconds']} s {r['stats']} {r['usage']}", flush=True)
            (out / f"{a.model}__{a.task}__{a.first_seed}.json").write_text(json.dumps(
                {"task": a.task, "model": a.model, "options": options, "tries": tries}, indent=1), encoding="utf-8")
    finally:
        checks.stop_gradle_daemon(work)
    return 0


if __name__ == "__main__":
    sys.exit(main())
