"""Turns run.json into jobs for GitHub: every model on every task, with its seeds."""
import json
import pathlib

run = json.loads(pathlib.Path(__file__).with_name("run.json").read_text(encoding="utf-8"))
jobs = []
for part in run["parts"]:
    for s in range(part.get("first_seed", 1), part.get("first_seed", 1) + part.get("jobs", 1)):
        for task in part["tasks"]:
            for model in part["models"]:
                names = model.split("+")
                o = {**run.get("options", {}), **part.get("options", {})}
                jobs.append({"task": task, "kind": "findplan" if o.get("findplan") else "tester" if o.get("eval_tester") else "series" if o.get("series") else "solo", "model": model, "models": names, "get": list(dict.fromkeys(names + ([o["checker"]] if o.get("checker") else []))), "seed": s * 100 + 1, "os": "ubuntu-latest", "minutes": part.get("minutes", 300),
                             "tries": part.get("tries", 50), "options": o})
print("jobs=" + json.dumps(jobs))
print("name=" + run["name"])
print("parallel=" + str(run.get("parallel", 8)))
