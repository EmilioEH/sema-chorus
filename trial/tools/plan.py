"""Turns runs/current.json into the list of jobs for GitHub Actions."""
import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
run = json.loads((ROOT / "runs" / "current.json").read_text())
models = json.loads((ROOT / "models.json").read_text())
model = models[run["model"]]
tasks = run["tasks"]
if tasks == "all":
    tasks = sorted(p.parent.name for p in (ROOT / "tasks").glob("*/task.json"))
jobs = [{"task": t, "arm": a, "seed": s} for s in range(1, run["repeats"] + 1) for t in tasks for a in ("solo", "chorus")]
if len(jobs) > 256:
    sys.exit("GitHub allows 256 jobs in one go")
for key, value in {"jobs": json.dumps(jobs), "model": run["model"], "name": run["name"], "scale": run.get("budget_scale", 1),
                   "file": model["file"], "url": model["url"], "bytes": model["bytes"], "llama": run["llama_cpp"]}.items():
    print(f"{key}={value}")
