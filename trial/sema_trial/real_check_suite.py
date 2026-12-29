"""Real-job checker evaluation: code-reading vs app-running across all 12 Android jobs.

For each job, builds 4 cases:
  - clean: the reference real change (or solution)
  - start: the starting commit where nothing was done
  - missing_part: one planted mistake missing part of the request
  - regression: one planted mistake breaking something that used to work

Keyword groups are used ONLY to suggest candidate matches for external review.
Suggested matches never auto-count as caught; an external reviewer (never the tested model)
must save yes/no with a non-empty short reason.
"""
import argparse
import json
import pathlib
import re
import shutil
import subprocess
import tempfile

from . import android_repo, checks, chorus, prompts as P, step2
from .actions import apply, has_lookups, parse
from .workspace import Workspace

MAX_CODE_LOOKUPS = 10

REAL_CHECK_SYS = """You are the reviewer in a small team. You did not write this code.
Explore the project using the lookup tags to check whether the user's request was fulfilled and existing behavior still works.
{env}

{help}

When you have read enough code, write <done/>."""

REAL_CHECK_ASK = """The request:
{request}

Result of running the project: {check}

{files}

Inspect the relevant files with <list/>, <search/>, and <read/>, then write <done/> when ready to give your review."""

REAL_CHECK_FINAL = """Based on what you read, list only real problems: something in the request that is missing or would not work, or existing behavior that is broken.
If there are none, give an empty list."""


def load_checker_cases(task):
    path = pathlib.Path(task["dir"]) / "checker_cases.json"
    cases = json.loads(path.read_text(encoding="utf-8"))
    if len(cases) != 2:
        raise ValueError(f"{task['id']}: expected 2 checker mutations, found {len(cases)}")
    return cases


def build_real_check_cases(load_task, task_names=None):
    """Returns 4 * len(selected) cases: clean, start, missing_part, regression per real job."""
    from . import run
    names = list(task_names) if task_names else run.all_real_tasks()
    cases = []
    for name in names:
        task = load_task(name)
        real_override = task.get("real_commit") or "solution"
        cases.append({
            "id": f"{name}__clean",
            "task": task,
            "kind": "clean",
            "is_bug": False,
            "commit_override": real_override,
            "mutation": None,
            "bug": "",
        })
        cases.append({
            "id": f"{name}__start",
            "task": task,
            "kind": "start",
            "is_bug": True,
            "commit_override": None,
            "mutation": None,
            "bug": f"Nothing was done: starting code does not fulfill: {task['request']}",
        })
        for m in load_checker_cases(task):
            cases.append({
                "id": m["id"],
                "task": task,
                "kind": m["kind"],
                "is_bug": True,
                "commit_override": real_override,
                "mutation": m,
                "bug": m["bug"],
            })
    return cases


def suggest_real_bug(case, problems, match_file=True):
    """Uses file + keyword groups ONLY to suggest a candidate match for external review.

    Never auto-counts as caught; returns (suggested_bool, suggested_problem_or_none).
    """
    normalized = step2._normalize_problems(problems)
    if not case.get("is_bug") or not normalized:
        return False, None
    mutation = case.get("mutation")
    if not mutation:
        # On the unchanged start commit, any concrete complaint is a candidate for external review.
        return True, normalized[0]
    target_file = (mutation.get("file") or "").strip().lower()
    target_name = pathlib.PurePosixPath(target_file).name if target_file else ""
    groups = mutation.get("match_groups") or ()
    for p in normalized:
        if match_file and target_file:
            p_file = re.sub(r"^(\./|/)+", "", p["file"].strip().lower())
            if p_file and p_file != target_file and pathlib.PurePosixPath(p_file).name != target_name:
                continue
        desc = p["problem"].lower()
        if groups and all(any(tok.lower() in desc for tok in grp) for grp in groups):
            return True, p
    return False, None


def _real_check_row(case, raw_problems, verdict=None, mode="code", couldnt_check=0,
                    app_results=None, actions_used=0, startup_error=None, visible_ok=True):
    problems = step2._normalize_problems(raw_problems)
    flagged = len(problems) > 0
    is_bug = bool(case["is_bug"])
    suggested, suggested_prob = suggest_real_bug(case, problems, match_file=(mode == "code")) if is_bug else (False, None)
    judgment = step2._normalize_verdict(verdict) if (is_bug and verdict is not None) else None
    if is_bug:
        if judgment is not None:
            matched = judgment["caught"]
            pending = False
            wrong_reason = bool(flagged and not matched)
        else:
            # Never auto-count keyword suggestions as caught.
            matched = False
            pending = bool(suggested)
            wrong_reason = bool(flagged and not suggested)
    else:
        matched = False
        pending = False
        wrong_reason = False
        judgment = None
    return {
        "id": case["id"],
        "task": case["task"]["id"],
        "case_kind": case["kind"],
        "mode": mode,
        "is_bug": is_bug,
        "flagged": flagged,
        "suggested_match": suggested,
        "suggested_problem": suggested_prob,
        "matched_bug": matched,
        "pending_review": pending,
        "wrong_reason": wrong_reason,
        "judgment": judgment,
        "problem_count": len(problems),
        "problems": problems,
        "bug": case["bug"],
        "couldnt_check": int(couldnt_check),
        "app_results": app_results or [],
        "actions_used": int(actions_used),
        "startup_error": startup_error,
        "visible_ok": bool(visible_ok),
    }


def _summarize_real_check(rows, mode):
    bugs = [r for r in rows if r["is_bug"]]
    cleans = [r for r in rows if not r["is_bug"]]
    caught = sum(bool(r.get("matched_bug")) for r in bugs)
    clean_ok = sum(not r["flagged"] for r in cleans)
    suggested_matches = sum(bool(r.get("suggested_match")) for r in bugs)
    pending_review = sum(bool(r.get("pending_review")) for r in bugs)
    wrong_reason = sum(bool(r.get("wrong_reason")) for r in bugs)
    couldnt_cases = sum(1 for r in rows if r.get("couldnt_check", 0) > 0)
    couldnt_items = sum(int(r.get("couldnt_check", 0)) for r in rows)
    bal = 0.5 * ((caught / len(bugs) if bugs else 0.0) + (clean_ok / len(cleans) if cleans else 0.0))
    return {
        "mode": mode,
        "bugs_caught": caught,
        "bugs_total": len(bugs),
        "missed_bugs": len(bugs) - caught,
        "suggested_matches": suggested_matches,
        "pending_review": pending_review,
        "wrong_reason_flags": wrong_reason,
        "clean_approved": clean_ok,
        "clean_total": len(cleans),
        "false_alarms": len(cleans) - clean_ok,
        "couldnt_check_cases": couldnt_cases,
        "couldnt_check_items": couldnt_items,
        "balanced_accuracy": round(bal, 4),
        "cases": rows,
    }


def _apply_mutation(work_dir, mutation):
    target = pathlib.Path(work_dir) / mutation["file"]
    text = target.read_text(encoding="utf-8")
    cnt = text.count(mutation["find"])
    if cnt != 1:
        raise ValueError(f"Mutation {mutation['id']}: find matched {cnt} times in {mutation['file']}")
    target.write_text(text.replace(mutation["find"], mutation["replace"], 1), encoding="utf-8")


def _sync_preserve_gradle(src, dst):
    dst = pathlib.Path(dst)
    dst.mkdir(parents=True, exist_ok=True)
    subprocess.run(
        [
            "rsync", "-a", "--delete",
            "--exclude=build",
            "--exclude=.gradle",
            "--exclude=local.properties",
            "--exclude=app/build",
            "--exclude=app/libs",
            f"{src}/", f"{dst}/",
        ],
        check=True,
    )
    lp = pathlib.Path(src) / "local.properties"
    if lp.is_file():
        shutil.copy2(lp, dst / "local.properties")
    src_libs = pathlib.Path(src) / "app" / "libs"
    if src_libs.is_dir():
        dst_libs = dst / "app" / "libs"
        dst_libs.mkdir(parents=True, exist_ok=True)
        for f in src_libs.glob("*.aar"):
            shutil.copy2(f, dst_libs / f.name)


def run_real_check_code(llm, load_task, work_root, task_names=None):
    """Evaluates a code-reading checker with lookup tools (no app run)."""
    cases = build_real_check_cases(load_task, task_names)
    work_root = pathlib.Path(work_root)
    work_root.mkdir(parents=True, exist_ok=True)
    rows = []
    for c in cases:
        task = c["task"]
        case_dir = work_root / f"code-{c['id']}"
        try:
            android_repo.prepare_android_workspace(task, case_dir, commit_override=c["commit_override"], skip_native_libs=True)
            if c["mutation"]:
                _apply_mutation(case_dir, c["mutation"])
            ws = Workspace(case_dir, case_dir)
            messages = [
                {"role": "system", "content": REAL_CHECK_SYS.format(env=P.env(task), help=P.LOOKUP_HELP)},
                {"role": "user", "content": REAL_CHECK_ASK.format(
                    request=task["request"],
                    check="It compiles and all existing tests pass.",
                    files=P.show_files(ws),
                )},
            ]
            think = 500
            for _ in range(MAX_CODE_LOOKUPS):
                reply, _ = llm.chat("reviewer lookup", messages, max_tokens=500, think=think, temperature=0.2)
                think = 0
                actions, done, _ = parse(reply)
                lookup_acts = [a for a in actions if a[0] in ("list", "search", "read")]
                notes, _ = apply(ws, lookup_acts, allowed=set())
                messages.append({"role": "assistant", "content": reply})
                if done and not lookup_acts:
                    break
                if has_lookups(lookup_acts):
                    messages.append({"role": "user", "content": "\n".join(notes) + "\n\nKeep reading or write <done/> when ready to give your review."})
                elif done:
                    break
                else:
                    messages.append({"role": "user", "content": "Use <list/>, <search/>, or <read/> to inspect code, or write <done/> when ready."})
            messages.append({"role": "user", "content": REAL_CHECK_FINAL})
            raw, _ = llm.chat("reviewer", messages, max_tokens=1200, think=1500, schema=P.REVIEW_SCHEMA)
            problems = (chorus.load_json(raw) or {}).get("problems") or []
            rows.append(_real_check_row(c, problems, mode="code"))
        finally:
            shutil.rmtree(case_dir, ignore_errors=True)

    summary = _summarize_real_check(rows, mode="code")
    return {
        **summary,
        "passed": summary["bugs_caught"] + summary["clean_approved"],
        "total": summary["bugs_total"] + summary["clean_total"],
        "score": summary["balanced_accuracy"],
        "solved": summary["missed_bugs"] == 0 and summary["false_alarms"] == 0,
    }


def run_real_check_app(llm, load_task, work_root, task_names=None):
    """Evaluates the app-running checker (zero code shown, tracks couldnt_check explicitly)."""
    cases = build_real_check_cases(load_task, task_names)
    work_root = pathlib.Path(work_root)
    work_root.mkdir(parents=True, exist_ok=True)
    warm_dirs = set()
    rows = []
    try:
        for c in cases:
            task = c["task"]
            key = (task.get("repo") or task["id"]).replace("/", "__")
            warm_work = work_root / f"warm-{key}"
            stage = work_root / f"stage-{c['id']}"
            try:
                android_repo.prepare_android_workspace(task, stage, commit_override=c["commit_override"])
                if c["mutation"]:
                    _apply_mutation(stage, c["mutation"])
                _sync_preserve_gradle(stage, warm_work)
            finally:
                shutil.rmtree(stage, ignore_errors=True)
            warm_dirs.add(warm_work)
            ws = Workspace(warm_work, warm_work)
            team = chorus.Team(task, ws, llm, lambda _ok: None)
            chk = team.app_check()
            vis_ok, vis_msg = checks.visible(task, ws.work)
            problems = [
                {"file": "app", "problem": f"{r['check']}: {r['evidence']}"}
                for r in chk["results"] if r["status"] == "broken"
            ]
            if not vis_ok:
                problems.append({"file": "tests", "problem": vis_msg})
            rows.append(_real_check_row(
                c, problems, mode="app",
                couldnt_check=chk["couldnt_check"],
                app_results=chk["results"],
                actions_used=chk["actions_used"],
                startup_error=chk["startup_error"],
                visible_ok=vis_ok,
            ))
    finally:
        for wd in sorted(warm_dirs):
            checks.stop_gradle_daemon(wd)

    summary = _summarize_real_check(rows, mode="app")
    return {
        **summary,
        "passed": summary["bugs_caught"] + summary["clean_approved"],
        "total": summary["bugs_total"] + summary["clean_total"],
        "score": summary["balanced_accuracy"],
        "solved": summary["missed_bugs"] == 0 and summary["false_alarms"] == 0,
    }


def rescore_real_check_result(result, load_task, verdicts=None):
    """Rescores a saved real_check_code or real_check_app result JSON.

    Keywords only suggest matches. When `verdicts` is supplied (dict mapping
    '<model>::<case_id>' or '<case_id>' to {'verdict': 'yes'|'no', 'reason': '...'}),
    each verdict is validated via step2._normalize_verdict and saved in `judgment`.
    """
    arm = result.get("arm", "")
    mode = "app" if arm == "real_check_app" else "code"
    old_chk = result.get("check") or {}
    saved_cases = old_chk.get("cases") or []
    task_names = None if result.get("task") in ("all", "real") else [result["task"]]
    case_map = {c["id"]: c for c in build_real_check_cases(load_task, task_names)}
    verdicts = verdicts or {}
    model_name = result.get("model", "")
    new_rows = []
    for row in saved_cases:
        cid = row["id"]
        if cid not in case_map:
            raise ValueError(f"{model_name}: unknown real check case {cid!r}")
        v = verdicts.get(f"{model_name}::{cid}")
        if v is None:
            v = verdicts.get(cid)
        new_rows.append(_real_check_row(
            case_map[cid],
            row.get("problems") or [],
            verdict=v,
            mode=row.get("mode", mode),
            couldnt_check=row.get("couldnt_check", 0),
            app_results=row.get("app_results") or [],
            actions_used=row.get("actions_used", 0),
            startup_error=row.get("startup_error"),
            visible_ok=row.get("visible_ok", True),
        ))
    new_sum = _summarize_real_check(new_rows, mode=old_chk.get("mode", mode))
    updated = dict(result)
    updated["check"] = new_sum
    updated["passed"] = new_sum["bugs_caught"] + new_sum["clean_approved"]
    updated["total"] = new_sum["bugs_total"] + new_sum["clean_total"]
    updated["score"] = new_sum["balanced_accuracy"]
    updated["solved"] = new_sum["missed_bugs"] == 0 and new_sum["false_alarms"] == 0
    return updated, old_chk, new_sum


def _cli():
    from . import run
    p = argparse.ArgumentParser()
    p.add_argument("--rescore", required=True, help="real_check JSON file or directory to rescore")
    p.add_argument("--verdicts", help="JSON file mapping '<model>::<case_id>' or '<case_id>' to {verdict: yes|no, reason: ...}")
    p.add_argument("--in-place", action="store_true", help="overwrite input JSON files with rescored output")
    p.add_argument("--verbose", action="store_true", help="print per-bug-case review status and problem text")
    a = p.parse_args()
    verdicts = json.loads(pathlib.Path(a.verdicts).read_text(encoding="utf-8")) if a.verdicts else None
    target = pathlib.Path(a.rescore)
    files = [target] if target.is_file() else sorted(target.rglob("*.json"))
    count = 0
    for fp in files:
        data = json.loads(fp.read_text(encoding="utf-8"))
        if not (isinstance(data, dict) and data.get("arm") in ("real_check_code", "real_check_app")):
            continue
        updated, old_chk, new_chk = rescore_real_check_result(data, run.load_task, verdicts=verdicts)
        count += 1
        old_caught = f"{old_chk.get('bugs_caught', '?')}/{old_chk.get('bugs_total', '?')}"
        print(
            f"{data.get('model')} [{data.get('arm')}] ({fp.name}): old caught={old_caught} "
            f"-> caught={new_chk['bugs_caught']}/{new_chk['bugs_total']} "
            f"(pending={new_chk['pending_review']}, wrong_reason={new_chk['wrong_reason_flags']}, "
            f"false_alarms={new_chk['false_alarms']}, couldnt_check={new_chk['couldnt_check_cases']} cases, "
            f"bal={new_chk['balanced_accuracy']:.0%})"
        )
        if a.verbose:
            for r in new_chk["cases"]:
                if not r["is_bug"]:
                    continue
                j = r.get("judgment")
                if j is not None:
                    tag = f"CAUGHT: yes — {j['reason']}" if j["caught"] else f"REJECTED: no — {j['reason']}"
                elif r["pending_review"]:
                    tag = "PENDING_REVIEW"
                elif r["wrong_reason"]:
                    tag = "WRONG_REASON"
                else:
                    tag = "MISSED"
                print(f"  [{tag}] {r['id']} (planted: {r['bug']})")
                for pr in r["problems"]:
                    print(f"    - {pr['file']}: {pr['problem']}")
        if a.in_place:
            fp.write_text(json.dumps(updated, indent=1), encoding="utf-8")
    if not count:
        print("No real_check result files found.")


if __name__ == "__main__":
    _cli()
