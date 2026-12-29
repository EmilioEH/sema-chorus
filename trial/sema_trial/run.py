"""Runs one task with one arm and writes one result file.

  python -m sema_trial.run --task web-tip-split --arm solo --seed 1 --url http://127.0.0.1:8080 --model qwen3.5-4b
"""
import argparse
import json
import pathlib
import re
import sys

from . import android_repo, checks, chorus, real_check_suite, solo, step2
from .llm import LLM, Budget, BudgetExhausted, WallClockExceeded
from .workspace import Workspace

ROOT = pathlib.Path(__file__).resolve().parent.parent
TASKS = ROOT / "tasks"
REAL_TASKS = ROOT / "real_tasks"

# Tokens each arm may write and read, by size of the task. The same for both arms.
LIMITS = {"small": (12_000, 90_000), "medium": (20_000, 150_000), "large": (32_000, 240_000)}
ARMS = (
    "solo", "chorus", "plan_only", "plan_eval", "build_only", "build_from_plan",
    "check_suite", "mix", "real_check_code", "real_check_app",
)


def load_task(name):
    folder = TASKS / name
    if not (folder / "task.json").is_file():
        folder = REAL_TASKS / name
    task = json.loads((folder / "task.json").read_text(encoding="utf-8"))
    task.update(id=name, dir=str(folder), request=(folder / "request.md").read_text(encoding="utf-8").strip())
    return task


def all_tasks():
    return sorted(p.parent.name for p in TASKS.glob("*/task.json"))


def all_real_tasks():
    if not REAL_TASKS.is_dir():
        return []
    return sorted(p.parent.name for p in REAL_TASKS.glob("*/task.json"))


def run_one(name, arm, seed, url, model, out, work, scale=1.0, max_seconds=None, temperature=0.6,
            can_think=True, label=None, plan_file=None, role_llms=None):
    out_dir = pathlib.Path(out)
    out_dir.mkdir(parents=True, exist_ok=True)
    log, stats = [], {}

    if arm in ("check_suite", "real_check_code", "real_check_app"):
        if arm == "check_suite":
            budget = Budget(int(80_000 * scale), int(400_000 * scale), max_seconds)
        elif name not in ("all", "real"):
            budget = Budget(int(40_000 * scale), int(240_000 * scale), max_seconds)
        else:
            budget = Budget(int(120_000 * scale), int(600_000 * scale), max_seconds)
        llm = LLM(url, budget, seed=seed, log=log, temperature=temperature, can_think=can_think, model_name=model)
        valid = True
        try:
            task_names = None if name in ("all", "real") else [name]
            if arm == "check_suite":
                suite = step2.run_check_suite(llm, load_task, task_names=task_names)
            elif arm == "real_check_code":
                suite = real_check_suite.run_real_check_code(llm, load_task, pathlib.Path(work) / f"{arm}-{seed}", task_names=task_names)
            else:
                suite = real_check_suite.run_real_check_app(llm, load_task, pathlib.Path(work) / f"{arm}-{seed}", task_names=task_names)
            end = "finished"
        except BudgetExhausted:
            if arm == "check_suite":
                suite = {"reviewer": None, "referee": None, "passed": 0, "total": 0, "score": 0.0, "solved": False}
            else:
                mode = "app" if arm == "real_check_app" else "code"
                suite = {
                    "mode": mode, "bugs_caught": 0, "bugs_total": 0, "missed_bugs": 0,
                    "suggested_matches": 0, "pending_review": 0, "wrong_reason_flags": 0,
                    "clean_approved": 0, "clean_total": 0, "false_alarms": 0,
                    "couldnt_check_cases": 0, "couldnt_check_items": 0, "balanced_accuracy": 0.0,
                    "cases": [], "passed": 0, "total": 0, "score": 0.0, "solved": False,
                }
            end = "budget used up"
        except WallClockExceeded:
            if arm == "check_suite":
                suite = {"reviewer": None, "referee": None, "passed": 0, "total": 0, "score": 0.0, "solved": False}
            else:
                mode = "app" if arm == "real_check_app" else "code"
                suite = {
                    "mode": mode, "bugs_caught": 0, "bugs_total": 0, "missed_bugs": 0,
                    "suggested_matches": 0, "pending_review": 0, "wrong_reason_flags": 0,
                    "clean_approved": 0, "clean_total": 0, "false_alarms": 0,
                    "couldnt_check_cases": 0, "couldnt_check_items": 0, "balanced_accuracy": 0.0,
                    "cases": [], "passed": 0, "total": 0, "score": 0.0, "solved": False,
                }
            end, valid = "the machine was too slow", False
        kind = "check" if arm == "check_suite" else "real_check"
        result = {
            "task": name, "kind": kind, "size": "all", "arm": arm, "seed": seed, "model": label or model,
            "valid": valid, "end": end, "passed": suite["passed"], "total": suite["total"],
            "score": suite["score"], "solved": suite["solved"], "changed": False,
            "model_swaps": budget.model_swaps, "budget": budget.as_dict(), "check": suite, "log": log,
        }
        path = out_dir / f"{re.sub(r'[^\w.-]+', '-', label or model)}__{name}__{arm}__{seed}.json"
        path.write_text(json.dumps(result, indent=1), encoding="utf-8")
        return result

    task = load_task(name)
    is_android = task["kind"] == "android"
    written, read = LIMITS[task["size"]]
    budget = Budget(int(written * scale), int(read * scale), max_seconds)
    llm = LLM(url, budget, seed=seed, log=log, temperature=temperature, can_think=can_think, model_name=model)
    p_llm = b_llm = c_llm = llm
    if role_llms:
        def make_role(cfg):
            if not cfg:
                return llm
            return LLM(cfg["url"], budget, seed=seed, log=log, temperature=temperature,
                       can_think=cfg.get("can_think", True), server_model=cfg.get("server_model"),
                       model_name=cfg.get("model") or model)
        p_llm = make_role(role_llms.get("planner"))
        b_llm = make_role(role_llms.get("builder"))
        c_llm = make_role(role_llms.get("checker")) if role_llms.get("checker") else (b_llm if arm == "plan_eval" else llm)

    work_dir = pathlib.Path(work) / f"{name}-{arm}-{seed}"
    if is_android:
        prepared = android_repo.prepare_android_workspace(task, work_dir)
        ws = Workspace(prepared, prepared)
    else:
        ws = Workspace(pathlib.Path(task["dir"]) / "start", work_dir)
    good = {"snap": None, "ok": False}

    def keep_good(passed):
        good["ok"] = passed
        if passed:
            good["snap"] = ws.snapshot()

    valid = True
    try:
        try:
            if arm == "solo":
                end = solo.run(task, ws, llm, keep_good)
            elif arm == "chorus":
                end = chorus.run(task, ws, llm, keep_good, stats)
            elif arm == "mix":
                end = chorus.run(task, ws, llm, keep_good, stats, planner_llm=p_llm, builder_llm=b_llm, checker_llm=c_llm)
            elif arm == "plan_only":
                team = chorus.Team(task, ws, llm, keep_good, planner_llm=p_llm, builder_llm=b_llm, checker_llm=c_llm)
                stats["team"] = team.stats
                stats["board"] = team.board.posts
                chosen = team.plan()
                stats["plan"] = chosen
                stats["plan_valid"] = step2.plan_validity(chosen, ws)
                end = "finished"
            elif arm == "plan_eval":
                team = chorus.Team(task, ws, llm, keep_good, planner_llm=p_llm, builder_llm=b_llm, checker_llm=c_llm)
                stats["team"] = team.stats
                stats["board"] = team.board.posts
                chosen = team.plan()
                stats["plan"] = chosen
                stats["plan_valid"] = step2.plan_validity(chosen, ws)
                for n in range(len(chosen["steps"])):
                    team.build(chosen, n)
                end = "finished"
            elif arm in ("build_only", "build_from_plan"):
                chosen = step2.load_plan(name, plan_file if arm == "build_from_plan" else None)
                team = chorus.Team(task, ws, llm, keep_good, planner_llm=p_llm, builder_llm=b_llm, checker_llm=c_llm)
                stats["team"] = team.stats
                stats["board"] = team.board.posts
                stats["plan"] = chosen
                for n in range(len(chosen["steps"])):
                    team.build(chosen, n)
                end = "finished"
            else:
                raise ValueError(f"Unknown arm: {arm}")
        except BudgetExhausted:
            end = "budget used up"
        except WallClockExceeded:
            end, valid = "the machine was too slow", False

        if arm != "plan_only" and not good["ok"] and good["snap"] is not None:
            ws.restore(good["snap"])  # same rule for both arms: fall back to the last version that ran
            end += ", went back to the last version that ran"

        if arm == "plan_only":
            ok_plan = bool(stats.get("plan_valid"))
            score = {"passed": 1 if ok_plan else 0, "total": 1, "results": []}
        else:
            score = checks.hidden(task, ws.work)
    finally:
        if is_android:
            checks.stop_gradle_daemon(ws.work)

    saved_files = (
        {f: ws.read(f) for f in ws.files() if ws.read(f) != ws.original.get(f)}
        if is_android else ws.snapshot()
    )
    result = {"task": name, "kind": task["kind"], "size": task["size"], "arm": arm, "seed": seed, "model": label or model,
              "valid": valid, "end": end, "passed": score["passed"], "total": score["total"],
              "score": score["passed"] / score["total"], "solved": score["passed"] == score["total"],
              "changed": bool(ws.diff()), "model_swaps": budget.model_swaps, "budget": budget.as_dict(), **stats,
              "hidden": score["results"], "files": saved_files, "log": log}
    path = out_dir / f"{re.sub(r'[^\w.-]+', '-', label or model)}__{name}__{arm}__{seed}.json"
    path.write_text(json.dumps(result, indent=1), encoding="utf-8")
    return result


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--task", required=True)
    p.add_argument("--arm", required=True, choices=list(ARMS))
    p.add_argument("--seed", type=int, default=1)
    p.add_argument("--url", default="http://127.0.0.1:8080")
    p.add_argument("--model", default="model")
    p.add_argument("--label", help="name in the report, if not the model's own")
    p.add_argument("--out", default="results")
    p.add_argument("--work", default="work")
    p.add_argument("--budget-scale", type=float, default=1.0)
    p.add_argument("--max-seconds", type=float)
    p.add_argument("--plan-file")
    p.add_argument("--planner-url")
    p.add_argument("--builder-url")
    p.add_argument("--checker-url")
    p.add_argument("--planner-model")
    p.add_argument("--builder-model")
    p.add_argument("--checker-model")
    p.add_argument("--planner-server-model")
    p.add_argument("--builder-server-model")
    p.add_argument("--checker-server-model")
    a = p.parse_args()
    known = json.loads((ROOT / "models.json").read_text(encoding="utf-8"))
    role_llms = None
    if a.arm in ("mix", "plan_eval") or any((a.planner_url, a.builder_url, a.checker_url,
                                            a.planner_server_model, a.builder_server_model, a.checker_server_model)):
        role_llms = {}
        for role, r_url, r_mod, r_srv in (
            ("planner", a.planner_url, a.planner_model, a.planner_server_model),
            ("builder", a.builder_url, a.builder_model, a.builder_server_model),
            ("checker", a.checker_url, a.checker_model, a.checker_server_model),
        ):
            if role == "checker" and a.arm == "plan_eval" and not (r_url or r_mod or r_srv):
                use_url = a.builder_url or a.url
                use_mod = a.builder_model or a.model
                use_srv = a.builder_server_model
            else:
                use_url = r_url or a.url
                use_mod = r_mod or a.model
                use_srv = r_srv
            role_llms[role] = {
                "url": use_url,
                "model": use_mod,
                "can_think": known.get(use_mod, {}).get("thinking", True),
                "server_model": use_srv,
            }
    r = run_one(a.task, a.arm, a.seed, a.url, a.model, a.out, a.work, a.budget_scale, a.max_seconds,
                can_think=known.get(a.model, {}).get("thinking", True), label=a.label,
                plan_file=a.plan_file, role_llms=role_llms)
    b = r["budget"]
    print(f"{r['task']} {r['arm']} seed {r['seed']}: {r['passed']}/{r['total']} checks, {r['end']}; "
          f"wrote {b['written']}, read {b['read']}, {b['calls']} calls, {b['seconds']} s")
    return 0 if r["valid"] else 3


if __name__ == "__main__":
    sys.exit(main())
