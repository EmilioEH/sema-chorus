"""How good is the tester? It gets versions we already know: the old app, the real change and two broken copies of it."""
import json
import pathlib
import shutil
import time

from sema_trial import android_repo, checks, run as trial
from sema_trial.workspace import Workspace

from . import model as M, series, tester
from .run import Live


def main(job, server):
    task = trial.load_task(job["task"])
    broken = json.loads((pathlib.Path(task["dir"]) / "checker_cases.json").read_text(encoding="utf-8"))
    cases = [("real change", task["real_commit"], None, True), ("old app", None, None, False)]
    cases += [(b["id"].split("__")[-1], task["real_commit"], b, False) for b in broken]
    root = pathlib.Path("work").resolve()
    fresh, work, old = root / "fresh", root / "work", root / "old"
    android_repo.prepare_android_workspace(task, fresh)
    shutil.copytree(fresh, work, dirs_exist_ok=True)
    shutil.copytree(fresh, old, dirs_exist_ok=True)
    folder = pathlib.Path("results")
    folder.mkdir(exist_ok=True)
    path = folder / f"tester-{job['model']}__{job['task']}__{job['seed']}.json"
    stop, log, rows, spec = time.time() + job["minutes"] * 60, Live(str(folder / f"live-{path.name}")), [], ""
    name = job["models"][0]

    def llm(n):
        return M.Model(server.use(name), server.models[name], name, stop, log, seed=job["seed"] + n)

    try:
        if job["options"].get("spec"):
            spec, d = series.understand(task, work, llm(0))
        for r in range(job["options"].get("repeats", 2)):
            for i, (title, commit, edit, should) in enumerate(cases):
                android_repo.prepare_android_workspace(task, fresh, commit_override=commit)
                Workspace(work, work).restore(Workspace(fresh, fresh).snapshot())
                if edit:
                    f = work / edit["file"]
                    f.write_text(f.read_text(encoding="utf-8").replace(edit["find"], edit["replace"], 1), encoding="utf-8")
                t0 = time.time()
                try:
                    v = tester.test({**task, "request": task["request"] + ("\n\n" + spec if spec else "")}, work, llm(100 * r + i + 1), log, "The change is done.", old=old if job["options"].get("compare", True) else None)
                except M.OutOfTime:
                    return 0
                rows.append({"case": title, "should": should, "said": v["works"], "problems": v["problems"], "asked_for": v["asked_for"], "seconds": round(time.time() - t0),
                             "seen": [s["told"][-1500:] for s in v["seen"]], "steps": [s["steps"] for s in v["seen"]]})
                print(f"{title}: said {v['works']}, should be {should}; {v['problems'][:2]} {rows[-1]['seconds']} s", flush=True)
                path.write_text(json.dumps({"task": job["task"], "model": name, "spec": spec, "cases": rows, "log": log}, indent=1), encoding="utf-8")
    finally:
        checks.stop_gradle_daemon(work)
    return 0
