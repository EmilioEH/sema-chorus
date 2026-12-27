"""Runs one task with one arm and writes one result file.

  python -m sema_trial.run --task web-tip-split --arm solo --seed 1 --url http://127.0.0.1:8080 --model qwen3.5-4b
"""
import argparse
import json
import pathlib
import re
import sys

from . import checks, chorus, solo
from .llm import LLM, Budget, BudgetExhausted, WallClockExceeded
from .workspace import Workspace

ROOT = pathlib.Path(__file__).resolve().parent.parent
TASKS = ROOT / "tasks"

# Tokens each arm may write and read, by size of the task. The same for both arms.
LIMITS = {"small": (12_000, 90_000), "medium": (20_000, 150_000), "large": (32_000, 240_000)}


def load_task(name):
    folder = TASKS / name
    task = json.loads((folder / "task.json").read_text(encoding="utf-8"))
    task.update(id=name, dir=str(folder), request=(folder / "request.md").read_text(encoding="utf-8").strip())
    return task


def all_tasks():
    return sorted(p.parent.name for p in TASKS.glob("*/task.json"))


def run_one(name, arm, seed, url, model, out, work, scale=1.0, max_seconds=None, temperature=0.6, can_think=True, label=None):
    task = load_task(name)
    written, read = LIMITS[task["size"]]
    budget = Budget(int(written * scale), int(read * scale), max_seconds)
    log, stats = [], {}
    llm = LLM(url, budget, seed=seed, log=log, temperature=temperature, can_think=can_think)
    ws = Workspace(pathlib.Path(task["dir"]) / "start", pathlib.Path(work) / f"{name}-{arm}-{seed}")
    good = {"snap": None, "ok": False}

    def keep_good(passed):
        good["ok"] = passed
        if passed:
            good["snap"] = ws.snapshot()

    valid = True
    try:
        end = solo.run(task, ws, llm, keep_good) if arm == "solo" else chorus.run(task, ws, llm, keep_good, stats)
    except BudgetExhausted:
        end = "budget used up"
    except WallClockExceeded:
        end, valid = "the machine was too slow", False
    if not good["ok"] and good["snap"] is not None:
        ws.restore(good["snap"])  # same rule for both arms: fall back to the last version that ran
        end += ", went back to the last version that ran"

    score = checks.hidden(task, ws.work)
    result = {"task": name, "kind": task["kind"], "size": task["size"], "arm": arm, "seed": seed, "model": label or model,
              "valid": valid, "end": end, "passed": score["passed"], "total": score["total"],
              "score": score["passed"] / score["total"], "solved": score["passed"] == score["total"],
              "changed": bool(ws.diff()), "budget": budget.as_dict(), **stats,
              "hidden": score["results"], "files": ws.snapshot(), "log": log}
    out = pathlib.Path(out)
    out.mkdir(parents=True, exist_ok=True)
    path = out / f"{re.sub(r'[^\w.-]+', '-', label or model)}__{name}__{arm}__{seed}.json"
    path.write_text(json.dumps(result, indent=1), encoding="utf-8")
    return result


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--task", required=True)
    p.add_argument("--arm", required=True, choices=["solo", "chorus"])
    p.add_argument("--seed", type=int, default=1)
    p.add_argument("--url", default="http://127.0.0.1:8080")
    p.add_argument("--model", default="model")
    p.add_argument("--label", help="name in the report, if not the model's own")
    p.add_argument("--out", default="results")
    p.add_argument("--work", default="work")
    p.add_argument("--budget-scale", type=float, default=1.0)
    p.add_argument("--max-seconds", type=float)
    a = p.parse_args()
    known = json.loads((ROOT / "models.json").read_text(encoding="utf-8"))
    r = run_one(a.task, a.arm, a.seed, a.url, a.model, a.out, a.work, a.budget_scale, a.max_seconds,
                can_think=known.get(a.model, {}).get("thinking", True), label=a.label)
    b = r["budget"]
    print(f"{r['task']} {r['arm']} seed {r['seed']}: {r['passed']}/{r['total']} checks, {r['end']}; "
          f"wrote {b['written']}, read {b['read']}, {b['calls']} calls, {b['seconds']} s")
    return 0 if r["valid"] else 3


if __name__ == "__main__":
    sys.exit(main())
