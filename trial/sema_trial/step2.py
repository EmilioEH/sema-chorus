"""Step 2 Round 1 evaluation helpers: check_suite (12 clean + 12 broken) and role-isolated plan/build/mix runners.

Every broken mutation in CHECK_MUTATIONS is chosen to:
  1. STILL pass `checks.visible` (compiles cleanly / opens in Chrome without errors), AND
  2. FAIL at least one hidden scoring test (`checks.hidden`).
"""
import argparse
import json
import pathlib
import re

from . import checks, chorus, prompts as P
from .checks import visible

ROOT = pathlib.Path(__file__).resolve().parent.parent
PLANS_DIR = ROOT / "plans"

# 12 deterministic single-bug mutations (6 Kotlin + 6 Web) paired with each task's clean solution.
# Every mutation lists match_groups: at least one keyword from EACH group must appear (case-insensitive)
# in a Reviewer problem matching that file to count as catching the planted bug.
CHECK_MUTATIONS = [
    {
        "task": "kt-duration-text",
        "file": "Durations.kt",
        "find": '(if (totalSeconds < 0) "-" else "") + ',
        "replace": "",
        "bug": "formatDuration drops the leading minus sign for negative durations",
        "match_groups": [
            ("negative", "minus", "< 0", "'-'", '"-"'),
            ("formatduration", "format", "leading", "prefix", "sign", "minus", "'-'", '"-"', "drop", "omit", "missing"),
        ],
    },
    {
        "task": "kt-budget-split",
        "file": "Split.kt",
        "find": "out[name] = base + if (i < rem) 1 else 0",
        "replace": "out[name] = base",
        "bug": "equalSplit drops remainder pennies instead of distributing them to the first people",
        "match_groups": [
            ("remainder", "rem", "penn", "leftover", "extra cent", "remaining cent", "modulo", "% ",
             "doesn't sum", "does not sum", "don't sum", "sum up", "short by", "unaccounted", "1 cent"),
            ("equalsplit", "split", "distribut", "first", "drop", "lost", "missing", "omit", "add",
             "sum", "total", "cent", "penn", "remainder"),
        ],
    },
    {
        "task": "kt-streak-calc",
        "file": "Streaks.kt",
        "find": "if (!pauseWeekends || !isWeekend(d)) return 0",
        "replace": "return 0",
        "bug": "currentStreak returns 0 on an uncompleted weekend day even when pauseWeekends is true",
        "match_groups": [
            ("weekend", "saturday", "sunday", "pauseweekend", "isweekend"),
            ("currentstreak", "today", "return 0", "returns 0", "zero", "reset", "break", "pause",
             "skip", "uncompleted", "not completed", "missed"),
        ],
    },
    {
        "task": "kt-board-undo",
        "file": "Board.kt",
        "find": "!(it is Arrow && (it.from == edit.id || it.to == edit.id))",
        "replace": "!(it is Arrow && it.from == edit.id)",
        "bug": "Delete leaves behind arrows pointing TO the deleted item",
        "match_groups": [
            ("arrow",),
            ("delete", "remov", "incoming", "pointing to", "point to", "it.to", ".to", "target",
             "destination", "endpoint", "orphan", "dangling", "left behind", "connected"),
        ],
    },
    {
        "task": "kt-note-search",
        "file": "Tags.kt",
        "find": "it.groupValues[1].lowercase()",
        "replace": "it.groupValues[1]",
        "bug": "tagsIn keeps uppercase letters instead of lowercasing tags",
        "match_groups": [
            ("tag",),
            ("lowercase", "lower case", "lower-case", "uppercase", "upper case", "upper-case",
             "case-insensitive", "case insensitive", "case sensitive", "case-sensitive", "normaliz"),
        ],
    },
    {
        "task": "kt-task-queue",
        "file": "TaskQueue.kt",
        "find": "it.task.status == Status.PENDING && it.task.repo !in busyRepos",
        "replace": "it.task.status == Status.PENDING",
        "bug": "claimNext ignores per-repo serialization and starts a second task on a busy repo",
        "match_groups": [
            ("repo", "repository", "busyrepos", "busy"),
            ("claim", "running", "concurrent", "parallel", "serial", "second", "same repo",
             "one task", "at a time", "already", "busy", "exclusiv", "multiple", "simultaneous"),
        ],
    },
    {
        "task": "web-tip-split",
        "file": "index.html",
        "find": "Math.ceil(total / n)",
        "replace": "Math.floor(total / n)",
        "bug": "per-person share rounds down instead of up to the next cent",
        "match_groups": [
            ("floor", "round", "ceil"),
            ("down", "up", "cent", "ceil", "floor", "each", "share", "person", "per-person", "split"),
        ],
    },
    {
        "task": "web-tally-undo",
        "file": "app.js",
        "find": "past = past.slice(-20);",
        "replace": "past = past.slice(-5);",
        "bug": "undo history keeps only 5 steps instead of 20",
        "match_groups": [
            ("undo", "history", "past", "slice"),
            ("5", "20", "five", "twenty", "limit", "cap", "steps", "entries", "changes"),
        ],
    },
    {
        "task": "web-unit-conv",
        "file": "index.html",
        "find": "return from === 'C' ? (v * 9 / 5) + 32 : (v - 32) * 5 / 9;",
        "replace": "return from === 'C' ? (v * 9 / 5) : (v - 32) * 5 / 9;",
        "bug": "Celsius to Fahrenheit conversion omits + 32",
        "match_groups": [
            ("fahrenheit", "celsius", "temp", "c to f", "'c'", '"c"'),
            ("32", "offset", "formula", "9 / 5", "9/5", "freezing"),
        ],
    },
    {
        "task": "web-grocery-groups",
        "file": "app.js",
        "find": "${all.filter(i => !i.done).length}",
        "replace": "${all.length}",
        "bug": "group heading counts bought items instead of only unbought items",
        "match_groups": [
            ("count", "heading", "header", "h2", "all.length", "number"),
            ("unbought", "bought", "done", "checked", "unchecked", "remaining", "unticked",
             "ticked", "all items", "total", "completed", "purchased"),
        ],
    },
    {
        "task": "web-recipe-scale",
        "file": "app.js",
        "find": "if (!whole && best[0] === 0) return '1/4';",
        "replace": "if (!whole && best[0] === 0) return '0';",
        "bug": "small positive scaled amounts round down to 0 instead of 1/4",
        "match_groups": [
            ("1/4", "quarter", "minimum", "min ", "small", "tiny", "positive", "best[0]"),
            ("0", "zero", "1/4", "quarter", "floor", "round"),
        ],
    },
    {
        "task": "web-flashcards",
        "file": "app.js",
        "find": "reviewEl.textContent = String(cards.filter(c => !c.known).length);",
        "replace": "reviewEl.textContent = String(cards.length);",
        "bug": "review-count displays total cards instead of cards needing review",
        "match_groups": [
            ("review-count", "review count", "reviewel", "needing review", "to review",
             "review counter", "for review", "unlearned", "unknown", "not known"),
            ("total", "all", "cards.length", "known", "filter", "count", "unknown", "unlearned"),
        ],
    },
]


def load_plan(task_name, plan_file=None):
    p = pathlib.Path(plan_file) if plan_file else (PLANS_DIR / f"{task_name}.json")
    return json.loads(p.read_text(encoding="utf-8"))


def plan_validity(plan, ws):
    """Checks whether a generated plan matches the expected schema and non-empty file rules."""
    if not isinstance(plan, dict) or not isinstance(plan.get("steps"), list) or not plan["steps"]:
        return False
    for s in plan["steps"]:
        if not isinstance(s, dict):
            return False
        files = [f for f in (ws.clean(x) for x in (s.get("files") or [])) if f]
        if not files or not s.get("title") or not s.get("done_when"):
            return False
    return True


def _load_files(folder):
    root = pathlib.Path(folder)
    return {str(p.relative_to(root)): p.read_text(encoding="utf-8") for p in sorted(root.rglob("*")) if p.is_file()}


def _normalize_problems(raw_problems):
    out = []
    for p in raw_problems or []:
        if isinstance(p, dict):
            out.append({"file": str(p.get("file", "")), "problem": str(p.get("problem", ""))})
        elif isinstance(p, str) and p.strip():
            out.append({"file": "", "problem": p.strip()})
    return out


def suggest_planted_bug(mutation, problems):
    """Uses file + keyword groups ONLY to suggest a candidate match for external review.

    Never auto-counts as caught; an external reviewer (never the tested model) must confirm
    yes/no with a short reason.
    """
    if not mutation:
        return False, None
    target_file = mutation["file"].lower()
    groups = mutation.get("match_groups") or ()
    for p in _normalize_problems(problems):
        p_file = re.sub(r"^(\./|/)+", "", p["file"].strip().lower())
        if p_file and p_file != target_file and pathlib.PurePosixPath(p_file).name != target_file:
            continue
        desc = p["problem"].lower()
        if groups and all(any(tok in desc for tok in grp) for grp in groups):
            return True, p
    return False, None


def _normalize_verdict(verdict):
    """Validates an external judgment {'verdict': 'yes'|'no', 'reason': '<non-empty>'}."""
    if not isinstance(verdict, dict):
        raise ValueError(f"Verdict must be a dict with 'verdict' and 'reason', got: {verdict!r}")
    ans = str(verdict.get("verdict", "")).strip().lower()
    if ans not in ("yes", "no"):
        raise ValueError(f"Verdict must be 'yes' or 'no', got: {verdict!r}")
    reason = str(verdict.get("reason", "")).strip()
    if not reason:
        raise ValueError(f"Verdict requires a non-empty short 'reason', got: {verdict!r}")
    return {"verdict": ans, "caught": ans == "yes", "reason": reason}


def build_check_cases(load_task, task_names=None):
    """Returns 2 * len(selected) cases: one clean solution and one single-bug mutant per task."""
    cases = []
    wanted = set(task_names) if task_names else None
    for m in CHECK_MUTATIONS:
        if wanted is not None and m["task"] not in wanted:
            continue
        task = load_task(m["task"])
        clean_files = _load_files(pathlib.Path(task["dir"]) / "solution")
        target = clean_files[m["file"]]
        if target.count(m["find"]) != 1:
            raise ValueError(f"Mutation for {m['task']}/{m['file']} matched {target.count(m['find'])} times")
        broken_files = dict(clean_files)
        broken_files[m["file"]] = target.replace(m["find"], m["replace"], 1)
        cases.append({"id": f"{m['task']}__clean", "task": task, "is_bug": False, "bug": "", "mutation": None, "files": clean_files})
        cases.append({"id": f"{m['task']}__bug", "task": task, "is_bug": True, "bug": m["bug"], "mutation": m, "files": broken_files})
    return cases


def _format_files(files, limit=30000):
    out, used = [], 0
    for path in sorted(files):
        text = files[path]
        if used + len(text) > limit:
            text = text[:max(0, limit - used)] + "\n... (cut, the file is longer)"
        used += len(text)
        out.append(f'<file path="{path}">\n{text}\n</file>')
    return "The project's files:\n" + "\n".join(out)


def _reviewer_row(case, raw_problems, verdict=None):
    problems = _normalize_problems(raw_problems)
    flagged = len(problems) > 0
    suggested, suggested_prob = suggest_planted_bug(case["mutation"], problems) if case["is_bug"] else (False, None)
    judgment = _normalize_verdict(verdict) if (case["is_bug"] and verdict is not None) else None
    if case["is_bug"]:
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
        "is_bug": case["is_bug"],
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
    }


def _summarize_check(rows, match_required=False):
    if not rows:
        return None
    bugs = [r for r in rows if r["is_bug"]]
    cleans = [r for r in rows if not r["is_bug"]]
    caught = sum(bool(r.get("matched_bug")) if match_required else bool(r["flagged"]) for r in bugs)
    clean_ok = sum(not r["flagged"] for r in cleans)
    suggested_matches = sum(bool(r.get("suggested_match")) for r in bugs) if match_required else 0
    pending_review = sum(bool(r.get("pending_review")) for r in bugs) if match_required else 0
    wrong_reason = sum(bool(r.get("wrong_reason")) for r in bugs) if match_required else 0
    bal = 0.5 * ((caught / len(bugs) if bugs else 0.0) + (clean_ok / len(cleans) if cleans else 0.0))
    return {
        "bugs_caught": caught,
        "bugs_total": len(bugs),
        "missed_bugs": len(bugs) - caught,
        "suggested_matches": suggested_matches,
        "pending_review": pending_review,
        "wrong_reason_flags": wrong_reason,
        "clean_approved": clean_ok,
        "clean_total": len(cleans),
        "false_alarms": len(cleans) - clean_ok,
        "balanced_accuracy": round(bal, 4),
        "cases": rows,
    }


def run_check_suite(llm, load_task, task_names=None, referee_only=False):
    """Evaluates Reviewer (and Referee) across clean + subtly broken code snapshots."""
    cases = build_check_cases(load_task, task_names)
    rev_rows, ref_rows = [], []
    for c in cases:
        task = c["task"]
        plan = load_plan(task["id"])
        steps_txt = "\n".join("- " + s["title"] for s in plan["steps"])
        check_msg = ("It compiles and all existing tests pass."
                     if task["kind"] == "kotlin" else "The page opened with no errors.")
        files_txt = _format_files(c["files"])
        if not referee_only:
            raw, _ = llm.chat("reviewer", [
                {"role": "system", "content": P.REVIEWER.format(env=P.env(task))},
                {"role": "user", "content": P.REVIEWER_ASK.format(
                    request=task["request"], steps=steps_txt, check=check_msg, files=files_txt)}],
                max_tokens=1200, think=1500, schema=P.REVIEW_SCHEMA)
            problems = (chorus.load_json(raw) or {}).get("problems") or []
            rev_rows.append(_reviewer_row(c, problems))
        done_when = "\n".join("- " + d for s in plan["steps"] for d in s["done_when"])
        diff_snippet = "\n".join(f"--- {p}\n{txt[:3000]}" for p, txt in sorted(c["files"].items()))[:12000]
        probs = llm.score_options("referee", P.REFEREE.format(
            title=task["title"], done_when=done_when, diff=diff_snippet, check=check_msg), P.REFEREE_OPTIONS)
        pick = max(range(3), key=lambda i: probs[i])
        ref_rows.append({"id": c["id"], "task": task["id"], "is_bug": c["is_bug"],
                         "flagged": pick != 0, "pick": ["complete", "polish", "stuck"][pick], "bug": c["bug"]})

    rev_sum = _summarize_check(rev_rows, match_required=True)
    ref_sum = _summarize_check(ref_rows, match_required=False)
    primary = rev_sum or ref_sum
    return {
        "reviewer": rev_sum,
        "referee": ref_sum,
        "passed": primary["bugs_caught"] + primary["clean_approved"],
        "total": primary["bugs_total"] + primary["clean_total"],
        "score": primary["balanced_accuracy"],
        "solved": primary["missed_bugs"] == 0 and primary["false_alarms"] == 0,
    }


def rescore_check_result(result, load_task, verdicts=None):
    """Rescores a saved check_suite result JSON from result['log'].

    Keywords only suggest matches. When `verdicts` is supplied (dict mapping
    '<model>::<case_id>' or '<case_id>' to {'verdict': 'yes'|'no', 'reason': '...'}),
    each verdict is validated and saved in that row's `judgment` field.
    """
    task_names = None if result.get("task") == "all" else [result["task"]]
    cases = build_check_cases(load_task, task_names)
    rev_logs = [e for e in result.get("log", []) if e.get("role") == "reviewer"]
    if len(rev_logs) != len(cases):
        raise ValueError(f"{result.get('model')}: expected {len(cases)} reviewer replies, found {len(rev_logs)}")
    old_rev = (result.get("check") or {}).get("reviewer") or {}
    verdicts = verdicts or {}
    model_name = result.get("model", "")
    rev_rows = []
    for c, entry in zip(cases, rev_logs):
        parsed = chorus.load_json(entry.get("reply") or "")
        problems = (parsed or {}).get("problems") or [] if isinstance(parsed, dict) else []
        v = verdicts.get(f"{model_name}::{c['id']}")
        if v is None:
            v = verdicts.get(c["id"])
        rev_rows.append(_reviewer_row(c, problems, verdict=v))
    rev_sum = _summarize_check(rev_rows, match_required=True)
    updated = dict(result)
    chk = dict(result.get("check") or {})
    chk["reviewer"] = rev_sum
    updated["check"] = chk
    updated["passed"] = rev_sum["bugs_caught"] + rev_sum["clean_approved"]
    updated["total"] = rev_sum["bugs_total"] + rev_sum["clean_total"]
    updated["score"] = rev_sum["balanced_accuracy"]
    updated["solved"] = rev_sum["missed_bugs"] == 0 and rev_sum["false_alarms"] == 0
    return updated, old_rev, rev_sum


def verify_check_cases(load_task, work_root, task_names=None):
    """Confirms every broken mutation passes checks.visible yet fails checks.hidden."""
    cases = build_check_cases(load_task, task_names)
    failures = []
    root = pathlib.Path(work_root)
    for c in cases:
        if not c["is_bug"]:
            continue
        d = root / c["id"]
        if d.exists():
            for old in sorted(d.rglob("*"), reverse=True):
                if old.is_file():
                    old.unlink()
        d.mkdir(parents=True, exist_ok=True)
        for rel, text in c["files"].items():
            fp = d / rel
            fp.parent.mkdir(parents=True, exist_ok=True)
            fp.write_text(text, encoding="utf-8")
        vis_ok, vis_msg = visible(c["task"], d)
        hid = checks.hidden(c["task"], d)
        if not vis_ok:
            failures.append(f"{c['id']}: failed visible check ({vis_msg})")
        if hid["passed"] >= hid["total"]:
            failures.append(f"{c['id']}: mutant still passed all {hid['total']} hidden checks!")
    return len([c for c in cases if c["is_bug"]]), failures


def _cli():
    from . import run
    p = argparse.ArgumentParser()
    p.add_argument("--rescore", required=True, help="check_suite JSON file or directory to rescore")
    p.add_argument("--verdicts", help="JSON file mapping '<model>::<case_id>' or '<case_id>' to {verdict: yes|no, reason: ...}")
    p.add_argument("--in-place", action="store_true", help="overwrite input JSON files with rescored output")
    p.add_argument("--verbose", action="store_true", help="print per-bug-case review status and saved problem text")
    a = p.parse_args()
    verdicts = json.loads(pathlib.Path(a.verdicts).read_text(encoding="utf-8")) if a.verdicts else None
    target = pathlib.Path(a.rescore)
    files = [target] if target.is_file() else sorted(target.rglob("*.json"))
    rescored_count = 0
    for fp in files:
        data = json.loads(fp.read_text(encoding="utf-8"))
        if not (isinstance(data, dict) and data.get("arm") == "check_suite"):
            continue
        updated, old_rev, new_rev = rescore_check_result(data, run.load_task, verdicts=verdicts)
        rescored_count += 1
        old_caught = f"{old_rev.get('bugs_caught', '?')}/{old_rev.get('bugs_total', '?')}"
        print(
            f"{data.get('model')} ({fp.name}): old caught={old_caught} "
            f"-> caught={new_rev['bugs_caught']}/{new_rev['bugs_total']} "
            f"(pending_review={new_rev['pending_review']}, suggested={new_rev['suggested_matches']}, "
            f"wrong_reason={new_rev['wrong_reason_flags']}, false_alarms={new_rev['false_alarms']}, "
            f"bal={new_rev['balanced_accuracy']:.0%})"
        )
        if a.verbose:
            for r in new_rev["cases"]:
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
    if not rescored_count:
        print("No check_suite result files found.")


if __name__ == "__main__":
    _cli()
