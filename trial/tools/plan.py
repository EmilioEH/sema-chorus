"""Turns runs/current.json into the list of jobs for GitHub Actions.

A run has one or more parts. Each part is one model (or role_models for mix), one budget,
arms (defaults to ["solo", "chorus"]), and a list of tasks.
"""
import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent


def plan(run, models, all_tasks, all_real_tasks=None):
    parts = run.get("parts") or [run]
    real_list = list(all_real_tasks or [])
    real_set = set(real_list)
    jobs, used = [], {}
    for part in parts:
        model, scale = part["model"], part.get("budget_scale", 1)
        arms = part.get("arms") or ["solo", "chorus"]
        if part["tasks"] == "real":
            tasks = real_list
        elif part["tasks"] == "all":
            tasks = all_tasks
        else:
            tasks = part["tasks"]
        label = part.get("label") or (model if scale == 1 else f"{model}, {scale} times the budget")
        used[model] = {k: models[model][k] for k in ("file", "url", "bytes")}
        role_models = part.get("role_models") or {}
        builder_model = part.get("builder_model")
        if builder_model:
            used[builder_model] = {k: models[builder_model][k] for k in ("file", "url", "bytes")}
        for rm in role_models.values():
            used[rm] = {k: models[rm][k] for k in ("file", "url", "bytes")}
        first = part.get("first_seed", 1)
        for s in range(first, first + part["repeats"]):
            for arm in arms:
                if arm == "check_suite":
                    jobs.append({
                        "model": model, "label": label, "scale": scale, "file": models[model]["file"],
                        "task": "all", "arm": arm, "seed": s,
                    })
                    continue
                if arm in ("real_check_code", "real_check_app"):
                    for t in tasks:
                        jobs.append({
                            "model": model, "label": label, "scale": scale, "file": models[model]["file"],
                            "task": t, "arm": arm, "seed": s, "android": arm == "real_check_app",
                        })
                    continue
                for t in tasks:
                    job = {
                        "model": model, "label": label, "scale": scale, "file": models[model]["file"],
                        "task": t, "arm": arm, "seed": s,
                    }
                    if part["tasks"] == "real" or t in real_set:
                        job["android"] = True
                    if arm == "mix" and role_models:
                        for role in ("planner", "builder", "checker"):
                            rm = role_models.get(role, model)
                            job[f"{role}_model"] = rm
                            job[f"{role}_file"] = models[rm]["file"]
                    elif arm == "plan_eval" and (role_models or builder_model):
                        p_mod = role_models.get("planner", model)
                        b_mod = builder_model or role_models.get("builder", model)
                        c_mod = role_models.get("checker", b_mod)
                        for role, rm in (("planner", p_mod), ("builder", b_mod), ("checker", c_mod)):
                            job[f"{role}_model"] = rm
                            job[f"{role}_file"] = models[rm]["file"]
                    if arm == "build_from_plan" and part.get("plans_dir"):
                        job["plan_file"] = f"{part['plans_dir']}/{t}.json"
                    jobs.append(job)
    if len(jobs) > 256:
        sys.exit("GitHub allows 256 jobs in one go")
    return jobs, list(used.values())


if __name__ == "__main__":
    run = json.loads((ROOT / "runs" / "current.json").read_text())
    models = json.loads((ROOT / "models.json").read_text())
    std_tasks = sorted(p.parent.name for p in (ROOT / "tasks").glob("*/task.json"))
    real_tasks = sorted(p.parent.name for p in (ROOT / "real_tasks").glob("*/task.json")) if (ROOT / "real_tasks").is_dir() else []
    jobs, used = plan(run, models, std_tasks, real_tasks)
    for key, value in {"jobs": json.dumps(jobs), "models": json.dumps(used), "name": run["name"], "llama": run["llama_cpp"], "parallel": run.get("parallel", 16),
                       "live": run.get("live_branch", ""), "seconds": run.get("max_seconds", 18900)}.items():
        print(f"{key}={value}")
