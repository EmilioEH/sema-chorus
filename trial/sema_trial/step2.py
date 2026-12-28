"""Step 2 Round 1 evaluation helpers: check_suite (12 clean + 12 broken) and role-isolated plan/build/mix runners.

Every broken mutation in CHECK_MUTATIONS is chosen to:
  1. STILL pass `checks.visible` (compiles cleanly / opens in Chrome without errors), AND
  2. FAIL at least one hidden scoring test (`checks.hidden`).
"""
import json
import pathlib

from . import checks, chorus, prompts as P
from .checks import visible
from .workspace import Workspace

ROOT = pathlib.Path(__file__).resolve().parent.parent
PLANS_DIR = ROOT / "plans"

# 12 deterministic single-bug mutations (6 Kotlin + 6 Web) paired with each task's clean solution.
CHECK_MUTATIONS = [
    {
        "task": "kt-duration-text",
        "file": "Durations.kt",
        "find": '(if (totalSeconds < 0) "-" else "") + ',
        "replace": "",
        "bug": "formatDuration drops the leading minus sign for negative durations",
    },
    {
        "task": "kt-budget-split",
        "file": "Split.kt",
        "find": "out[name] = base + if (i < rem) 1 else 0",
        "replace": "out[name] = base",
        "bug": "equalSplit drops remainder pennies instead of distributing them to the first people",
    },
    {
        "task": "kt-streak-calc",
        "file": "Streaks.kt",
        "find": "if (!pauseWeekends || !isWeekend(d)) return 0",
        "replace": "return 0",
        "bug": "currentStreak returns 0 on an uncompleted weekend day even when pauseWeekends is true",
    },
    {
        "task": "kt-board-undo",
        "file": "Board.kt",
        "find": "!(it is Arrow && (it.from == edit.id || it.to == edit.id))",
        "replace": "!(it is Arrow && it.from == edit.id)",
        "bug": "Delete leaves behind arrows pointing TO the deleted item",
    },
    {
        "task": "kt-note-search",
        "file": "Tags.kt",
        "find": "it.groupValues[1].lowercase()",
        "replace": "it.groupValues[1]",
        "bug": "tagsIn keeps uppercase letters instead of lowercasing tags",
    },
    {
        "task": "kt-task-queue",
        "file": "TaskQueue.kt",
        "find": "it.task.status == Status.PENDING && it.task.repo !in busyRepos",
        "replace": "it.task.status == Status.PENDING",
        "bug": "claimNext ignores per-repo serialization and starts a second task on a busy repo",
    },
    {
        "task": "web-tip-split",
        "file": "index.html",
        "find": "Math.ceil(total / n)",
        "replace": "Math.floor(total / n)",
        "bug": "per-person share rounds down instead of up to the next cent",
    },
    {
        "task": "web-tally-undo",
        "file": "app.js",
        "find": "past = past.slice(-20);",
        "replace": "past = past.slice(-5);",
        "bug": "undo history keeps only 5 steps instead of 20",
    },
    {
        "task": "web-unit-conv",
        "file": "index.html",
        "find": "return from === 'C' ? (v * 9 / 5) + 32 : (v - 32) * 5 / 9;",
        "replace": "return from === 'C' ? (v * 9 / 5) : (v - 32) * 5 / 9;",
        "bug": "Celsius to Fahrenheit conversion omits + 32",
    },
    {
        "task": "web-grocery-groups",
        "file": "app.js",
        "find": "${all.filter(i => !i.done).length}",
        "replace": "${all.length}",
        "bug": "group heading counts bought items instead of only unbought items",
    },
    {
        "task": "web-recipe-scale",
        "file": "app.js",
        "find": "if (!whole && best[0] === 0) return '1/4';",
        "replace": "if (!whole && best[0] === 0) return '0';",
        "bug": "small positive scaled amounts round down to 0 instead of 1/4",
    },
    {
        "task": "web-flashcards",
        "file": "app.js",
        "find": "reviewEl.textContent = String(cards.filter(c => !c.known).length);",
        "replace": "reviewEl.textContent = String(cards.length);",
        "bug": "review-count displays total cards instead of cards needing review",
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
        cases.append({"id": f"{m['task']}__clean", "task": task, "is_bug": False, "bug": "", "files": clean_files})
        cases.append({"id": f"{m['task']}__bug", "task": task, "is_bug": True, "bug": m["bug"], "files": broken_files})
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
            flagged = len(problems) > 0
            rev_rows.append({"id": c["id"], "task": task["id"], "is_bug": c["is_bug"],
                             "flagged": flagged, "problems": len(problems), "bug": c["bug"]})
        done_when = "\n".join("- " + d for s in plan["steps"] for d in s["done_when"])
        diff_snippet = "\n".join(f"--- {p}\n{txt[:3000]}" for p, txt in sorted(c["files"].items()))[:12000]
        probs = llm.score_options("referee", P.REFEREE.format(
            title=task["title"], done_when=done_when, diff=diff_snippet, check=check_msg), P.REFEREE_OPTIONS)
        pick = max(range(3), key=lambda i: probs[i])
        ref_rows.append({"id": c["id"], "task": task["id"], "is_bug": c["is_bug"],
                         "flagged": pick != 0, "pick": ["complete", "polish", "stuck"][pick], "bug": c["bug"]})

    def summarize(rows):
        if not rows:
            return None
        bugs = [r for r in rows if r["is_bug"]]
        cleans = [r for r in rows if not r["is_bug"]]
        caught = sum(r["flagged"] for r in bugs)
        clean_ok = sum(not r["flagged"] for r in cleans)
        bal = 0.5 * ((caught / len(bugs) if bugs else 0.0) + (clean_ok / len(cleans) if cleans else 0.0))
        return {
            "bugs_caught": caught, "bugs_total": len(bugs), "missed_bugs": len(bugs) - caught,
            "clean_approved": clean_ok, "clean_total": len(cleans), "false_alarms": len(cleans) - clean_ok,
            "balanced_accuracy": round(bal, 4),
            "cases": rows,
        }

    rev_sum = summarize(rev_rows)
    ref_sum = summarize(ref_rows)
    primary = rev_sum or ref_sum
    return {
        "reviewer": rev_sum,
        "referee": ref_sum,
        "passed": primary["bugs_caught"] + primary["clean_approved"],
        "total": primary["bugs_total"] + primary["clean_total"],
        "score": primary["balanced_accuracy"],
        "solved": primary["missed_bugs"] == 0 and primary["false_alarms"] == 0,
    }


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
