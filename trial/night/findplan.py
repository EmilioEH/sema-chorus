"""Finding and planning only, several tries, no building: minutes instead of hours. Options: {"findplan": tries}.
tests/where_it_changed.json says where the real change went, for changes that were used to work on Sema (practice, never a score)."""
import json
import pathlib
import re
import time

from . import coder, finder, model as M, planner
from .repo import Project
from .run import MODELS, Live

TRUE = json.loads((pathlib.Path(__file__).parent / "tests/where_it_changed.json").read_text())


def hit(places, true):
    return [any(p[0] == f and p[1] - 3 <= b and a <= p[2] + 3 for p in places) for f, a, b in true]


def one(task_id, name, url, seed, folder, plan=True):
    from sema_trial import android_repo, run as trial
    from sema_trial.workspace import Workspace
    task, work = trial.load_task(task_id), pathlib.Path("work").resolve() / task_id
    if not work.exists():
        android_repo.prepare_android_workspace(task, work)
    ws = Workspace(work, work)
    ws.original = ws.snapshot()
    repo, log, t0, true = Project(ws), Live(str(folder / f"log-{name}-{task_id}-{seed}.json")), time.time(), TRUE[task_id]
    llm = M.Model(url, MODELS[name], name, time.time() + 4 * 3600, log, seed=seed * 100)
    places, look, today = finder.find(repo, task["request"], llm, log)
    rec = {"task": task_id, "seed": seed, "model": name, "find_s": round(time.time() - t0), "rounds": sum(x.get("role") == "find" for x in log), "today": today,
           "places": [(p["file"].rsplit("/", 1)[-1], p["first"], p["last"], p["why"]) for p in places], "hit": hit([(p["file"], p["first"], p["last"]) for p in places], true)}
    if places and plan:
        t1, b, mem = time.time(), finder.brief(repo, places, today), {}
        job = planner.make(coder.Try(task, ws, None, log, brief=b), task, b, llm, memory=mem, look=look)
        rec.update(plan_s=round(time.time() - t1), asked=bool(mem.get("asked")), plan=job,
                   plan_hit=hit([(s["file"], *map(int, re.findall(r"\d+", s["lines"])[:2])) for s in job["steps"]], true) if job else None)
    log.at = 0
    log.append({"tool": "end", "args": {}, "told": ""})
    return {**rec, "calls": llm.calls, "wrote": llm.wrote, "read": llm.read}


def main(job, server):
    folder = pathlib.Path("results")
    folder.mkdir(exist_ok=True)
    out = folder / f"findplan-{job['model']}__{job['task']}.json"
    done = json.loads(out.read_text()) if out.exists() else []
    for n in range(job["options"]["findplan"]):
        seed = job["seed"] + n
        if any(r["seed"] == seed for r in done):
            continue
        r = one(job["task"], job["model"], server.use(job["model"]), seed, folder, not job["options"].get("findonly"))
        done.append(r)
        out.write_text(json.dumps(done, indent=1))
        print(f"try {seed}: {job['task']} {job['model']}: found {sum(r['hit'])} of {len(r['hit'])} in {r['rounds']} rounds, {r['find_s']} s; plan {r.get('plan_hit') and sum(r['plan_hit'])}, {r.get('plan_s')} s", flush=True)
    return 0
