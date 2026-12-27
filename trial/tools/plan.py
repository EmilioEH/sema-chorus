"""Turns runs/current.json into the list of jobs for GitHub Actions.

A run has one or more parts. Each part is one model, one budget and a list of tasks.
"""
import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent


def plan(run, models, all_tasks):
    parts = run.get("parts") or [run]
    jobs, used = [], {}
    for part in parts:
        model, scale = part["model"], part.get("budget_scale", 1)
        tasks = all_tasks if part["tasks"] == "all" else part["tasks"]
        label = model if scale == 1 else f"{model}, {scale} times the budget"
        used[model] = {k: models[model][k] for k in ("file", "url", "bytes")}
        jobs += [{"model": model, "label": label, "scale": scale, "file": models[model]["file"],
                  "task": t, "arm": a, "seed": s}
                 for s in range(1, part["repeats"] + 1) for t in tasks for a in ("solo", "chorus")]
    if len(jobs) > 256:
        sys.exit("GitHub allows 256 jobs in one go")
    return jobs, list(used.values())


if __name__ == "__main__":
    run = json.loads((ROOT / "runs" / "current.json").read_text())
    models = json.loads((ROOT / "models.json").read_text())
    jobs, used = plan(run, models, sorted(p.parent.name for p in (ROOT / "tasks").glob("*/task.json")))
    for key, value in {"jobs": json.dumps(jobs), "models": json.dumps(used), "name": run["name"], "llama": run["llama_cpp"]}.items():
        print(f"{key}={value}")
