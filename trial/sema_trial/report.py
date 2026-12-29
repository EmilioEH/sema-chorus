"""Puts all result files together and says, in plain words, who did better.

  python -m sema_trial.report results/ --out report.md
"""
import argparse
import collections
import json
import pathlib
import random

# Measured Fold 8 9B AI-chip speeds (GGML_HEXAGON_HOSTBUF=0) from docs/fold8-test-results.md:
# Qwen3.5-9B: ~1,972 read / 12.0-12.6 write; Ornith-1.5-9B: ~2,261 read / 11.9-12.5 write.
PHONE_READ, PHONE_WRITE = 2100, 12
TIE_GAP_POINTS = 17
MODELS_JSON = pathlib.Path(__file__).resolve().parent.parent / "models.json"
REAL_TASKS_DIR = pathlib.Path(__file__).resolve().parent.parent / "real_tasks"


def _load_models():
    try:
        return json.loads(MODELS_JSON.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        return {}


def _load_real_meta():
    meta = {}
    if not REAL_TASKS_DIR.is_dir():
        return meta
    for p in REAL_TASKS_DIR.glob("*/task.json"):
        try:
            meta[p.parent.name] = json.loads(p.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError):
            continue
    return meta


def _model_label(name, models):
    if models.get(name, {}).get("provisional") and "(provisional)" not in name:
        return f"{name} (provisional)"
    return name


def load(folder):
    rows = []
    for p in sorted(pathlib.Path(folder).rglob("*.json")):
        r = json.loads(p.read_text(encoding="utf-8"))
        if isinstance(r, dict) and "arm" in r and "budget" in r:
            rows.append(r)
    return rows


def compare(rows):
    """Pairs solo and team on the same task and seed. The interval treats tasks as the unit."""
    pairs = collections.defaultdict(dict)
    for r in rows:
        if r["valid"] and r["arm"] in ("solo", "chorus"):
            pairs[(r["task"], r["seed"])][r["arm"]] = r
    full = {k: v for k, v in pairs.items() if len(v) == 2}
    by_task = collections.defaultdict(list)
    for (task, _), v in full.items():
        by_task[task].append(v["chorus"]["score"] - v["solo"]["score"])
    means = {t: sum(d) / len(d) for t, d in by_task.items()}
    rng = random.Random(1)
    names = sorted(means)
    draws = sorted(sum(means[rng.choice(names)] for _ in names) / len(names) for _ in range(4000)) if names else [0]
    n = len(full)
    avg = lambda arm, f: sum(f(v[arm]) for v in full.values()) / n if n else 0
    return {
        "pairs": n, "tasks": len(names), "diff": sum(means.values()) / len(means) if means else 0,
        "low": draws[int(len(draws) * 0.025)], "high": draws[int(len(draws) * 0.975)],
        "wins": sum(m > 0.02 for m in means.values()), "losses": sum(m < -0.02 for m in means.values()),
        "arms": {a: {"score": avg(a, lambda r: r["score"]), "solved": avg(a, lambda r: r["solved"]),
                     "written": avg(a, lambda r: r["budget"]["written"]), "read": avg(a, lambda r: r["budget"]["read"]),
                     "calls": avg(a, lambda r: r["budget"]["calls"])} for a in ("solo", "chorus")},
        "by_task": means}


def verdict(c):
    if not c["pairs"]:
        return "There are no complete pairs yet, so there is nothing to compare."
    size = f"{abs(c['diff']) * 100:.0f} points"
    if c["low"] > 0:
        return f"The team did better than one agent, by {size} out of 100."
    if c["high"] < 0:
        return f"One agent did better than the team, by {size} out of 100."
    return f"No clear difference. The gap was {size}, which this small trial cannot tell apart from luck."


def phone_minutes(a):
    return (a["read"] / PHONE_READ + a["written"] / PHONE_WRITE) / 60


def _avg(rows, fn):
    return sum(fn(r) for r in rows) / len(rows) if rows else 0.0


def _is_separate(row, real_meta):
    if row.get("report_separately") is not None:
        return bool(row["report_separately"])
    return bool(real_meta.get(row.get("task", ""), {}).get("report_separately"))


KIND_LABELS = {
    "screen": "Change a screen",
    "feature": "Small feature",
    "fix": "Fix",
    "behavior": "Change behavior",
    "new-app": "New app",
}


def _job_kind(row, real_meta):
    if row.get("job_kind"):
        raw = row["job_kind"]
    else:
        info = real_meta.get(row.get("task", ""), {})
        raw = info.get("job_kind") or info.get("category") or row.get("kind") or "other"
    return KIND_LABELS.get(raw, raw)


def _swaps_of(r):
    return r.get("model_swaps") if r.get("model_swaps") is not None else (r.get("budget") or {}).get("model_swaps", 0)


def text(rows):
    models = _load_models()
    real_meta = _load_real_meta()
    saw_provisional = any(models.get(r.get("model"), {}).get("provisional") for r in rows)
    out = ["# Team against one agent", ""]

    job_runs = [r for r in rows if r.get("valid") and r.get("arm") in ("solo", "chorus", "build_only", "build_from_plan", "plan_eval", "mix")]
    if job_runs and not any(r.get("solved") for r in job_runs):
        out += ["Nobody got a job fully right yet — the next step is easier jobs or better tools, not picking a winner.", ""]

    # Round 2: Solo vs Team pairs (leave report_separately jobs out of the main average)
    pair_rows = [r for r in rows if r["arm"] in ("solo", "chorus")]
    for model in sorted({r["model"] for r in pair_rows}):
        mine_all = [r for r in pair_rows if r["model"] == model]
        mine_main = [r for r in mine_all if not _is_separate(r, real_meta)]
        mine_sep = [r for r in mine_all if _is_separate(r, real_meta)]
        c = compare(mine_main)
        s, t = c["arms"]["solo"], c["arms"]["chorus"]
        lost = sum(not r["valid"] for r in mine_main)
        has_time_or_swaps = any(("seconds" in (r.get("budget") or {})) or ("model_swaps" in r) or ("model_swaps" in (r.get("budget") or {})) for r in mine_main)
        extra_rows = []
        if has_time_or_swaps:
            solo_valid = [r for r in mine_main if r["valid"] and r["arm"] == "solo"]
            chor_valid = [r for r in mine_main if r["valid"] and r["arm"] == "chorus"]
            extra_rows = [
                f"| Avg sec | {_avg(solo_valid, lambda r: (r.get('budget') or {}).get('seconds') or 0.0):,.0f} | {_avg(chor_valid, lambda r: (r.get('budget') or {}).get('seconds') or 0.0):,.0f} |",
                f"| Swaps | {_avg(solo_valid, _swaps_of):.1f} | {_avg(chor_valid, _swaps_of):.1f} |",
            ]
        out += [f"## {_model_label(model, models)}", "", verdict(c), "",
                "| | One agent | Team |", "|---|---|---|",
                f"| Checks passed | {s['score']:.0%} | {t['score']:.0%} |",
                f"| Jobs fully right | {s['solved']:.0%} | {t['solved']:.0%} |",
                f"| Tokens written | {s['written']:,.0f} | {t['written']:,.0f} |",
                f"| Tokens read | {s['read']:,.0f} | {t['read']:,.0f} |",
                f"| Model calls | {s['calls']:.0f} | {t['calls']:.0f} |",
                f"| Guess of the time on the phone | {phone_minutes(s):.0f} min | {phone_minutes(t):.0f} min |",
                *extra_rows, "",
                f"Team minus one agent: {c['diff'] * 100:+.0f} points, likely between {c['low'] * 100:+.0f} and "
                f"{c['high'] * 100:+.0f}. {c['tasks']} tasks, {c['pairs']} pairs of runs, {lost} runs thrown out. "
                f"The team won {c['wins']} tasks and lost {c['losses']}.", "",
                "| Task | Size | One agent | Team |", "|---|---|---|---|"]
        for task in sorted({r["task"] for r in mine_main}):
            of = {a: [r["score"] for r in mine_main if r["task"] == task and r["arm"] == a and r["valid"]] for a in ("solo", "chorus")}
            show = lambda v: " ".join(f"{x:.0%}" for x in v) or "-"
            out.append(f"| {task} | {next(r['size'] for r in mine_main if r['task'] == task)} | {show(of['solo'])} | {show(of['chorus'])} |")
        for task in sorted({r["task"] for r in mine_sep}):
            of = {a: [r["score"] for r in mine_sep if r["task"] == task and r["arm"] == a and r["valid"]] for a in ("solo", "chorus")}
            show = lambda v: " ".join(f"{x:.0%}" for x in v) or "-"
            out += ["", f"Separate (new app, excluded from average): **{task}** — One agent: {show(of['solo'])}, Team: {show(of['chorus'])}."]
        ends = collections.Counter((r["arm"], r["end"]) for r in mine_all)
        out += ["", "How runs ended: " + "; ".join(f"{a}: {e} ({n})" for (a, e), n in sorted(ends.items())), ""]

    # Round 1 & Round 3: single-step arms (build_only, build_from_plan, plan_eval, plan_only, mix)
    step_arms = ("plan_only", "plan_eval", "build_only", "build_from_plan", "mix")
    for arm in step_arms:
        sub_all = [r for r in rows if r["arm"] == arm and r["valid"]]
        if not sub_all:
            continue
        sub = [r for r in sub_all if not _is_separate(r, real_meta)]
        sep = [r for r in sub_all if _is_separate(r, real_meta)]
        has_time_or_swaps = any(("seconds" in (r.get("budget") or {})) or ("model_swaps" in r) or ("model_swaps" in (r.get("budget") or {})) for r in sub_all)
        title = {
            "plan_only": "Round 1 — Plan only (valid plans)",
            "plan_eval": "Round 1 — Plan quality (built by fixed builder)",
            "build_only": "Round 1 — Build from same good plan",
            "build_from_plan": "Round 1 — Plan quality (built by fixed builder)",
            "mix": "Round 3 — Best-role Mix",
        }[arm]
        if has_time_or_swaps:
            out += [f"## {title}", "",
                    "| Model | Runs | Checks passed | Jobs fully right | Tokens written | Tokens read | Guess min | Avg sec | Swaps |",
                    "|---|---|---|---|---|---|---|---|---|"]
        else:
            out += [f"## {title}", "",
                    "| Model | Runs | Checks passed | Jobs fully right | Tokens written | Tokens read | Guess min |",
                    "|---|---|---|---|---|---|---|"]
        model_scores = []
        table_rows = sub if sub else sub_all
        for model in sorted({r["model"] for r in table_rows}):
            mine = [r for r in table_rows if r["model"] == model]
            avg_score = _avg(mine, lambda r: r["score"])
            avg_solved = _avg(mine, lambda r: int(r["solved"]))
            model_scores.append((avg_score, avg_solved, model))
            a_stats = {"read": _avg(mine, lambda r: r["budget"]["read"]),
                       "written": _avg(mine, lambda r: r["budget"]["written"])}
            base_row = (
                f"| {_model_label(model, models)} | {len(mine)} | {avg_score:.0%} | "
                f"{avg_solved:.0%} | "
                f"{a_stats['written']:,.0f} | {a_stats['read']:,.0f} | {phone_minutes(a_stats):.0f} min"
            )
            if has_time_or_swaps:
                avg_sec = _avg(mine, lambda r: (r.get("budget") or {}).get("seconds") or 0.0)
                avg_swaps = _avg(mine, _swaps_of)
                out.append(f"{base_row} | {avg_sec:,.0f} | {avg_swaps:.1f} |")
            else:
                out.append(f"{base_row} |")
        out.append("")
        if sep and sub:
            for task in sorted({r["task"] for r in sep}):
                bits = []
                for model in sorted({r["model"] for r in sep if r["task"] == task}):
                    ms = [r for r in sep if r["task"] == task and r["model"] == model]
                    bits.append(f"{_model_label(model, models)}: {_avg(ms, lambda r: r['score']):.0%} ({sum(int(r['solved']) for r in ms)}/{len(ms)} solved)")
                out += [f"Separate (new app, excluded from average): **{task}** — " + "; ".join(bits), ""]
        reps = collections.Counter((r["model"], r["task"]) for r in table_rows)
        min_reps = min(reps.values()) if reps else 0
        if arm != "plan_only" and min_reps < 3:
            note = (f"Note ({min_reps} repeat(s) per job): seeds differed by ~23 points on average in the rematch. "
                    f"Treat gaps under {TIE_GAP_POINTS} points as a tie and rerun close models with 3 repeats before picking a winner.")
            if len(model_scores) >= 2:
                top, second = sorted(model_scores, reverse=True)[:2]
                gap_pts = round((top[0] - second[0]) * 100)
                if gap_pts < TIE_GAP_POINTS:
                    note += f" Current top gap ({_model_label(top[2], models)} vs {_model_label(second[2], models)}): {gap_pts} points — within the {TIE_GAP_POINTS}-point tie band."
                else:
                    note += f" Current top gap ({_model_label(top[2], models)} vs {_model_label(second[2], models)}): {gap_pts} points."
            out += [note, ""]

    # Job-kind breakdown for real Android jobs
    android_rows = [r for r in rows if r.get("valid") and r.get("kind") == "android"]
    if android_rows:
        out += ["## Real jobs by kind", "",
                "| Kind | Runs | Checks passed | Jobs fully right | Included in average |",
                "|---|---|---|---|---|"]
        grouped = collections.defaultdict(list)
        for r in android_rows:
            sep_flag = _is_separate(r, real_meta)
            grouped[(_job_kind(r, real_meta), sep_flag)].append(r)
        for (jkind, sep_flag) in sorted(grouped, key=lambda k: (k[1], k[0])):
            grp = grouped[(jkind, sep_flag)]
            out.append(
                f"| {jkind} | {len(grp)} | {_avg(grp, lambda r: r['score']):.0%} | "
                f"{_avg(grp, lambda r: int(r['solved'])):.0%} | {'No (separate)' if sep_flag else 'Yes'} |"
            )
        out.append("")

    # Round 1 Check suite
    check_rows = [r for r in rows if r["arm"] == "check_suite" and r["valid"] and r.get("check")]
    if check_rows:
        out += ["## Round 1 — Check suite (12 clean + 12 broken)", "",
                "| Model | Role | Bugs caught | Missed bugs | Wrong reason | Clean approved | False alarms | Balanced accuracy |",
                "|---|---|---|---|---|---|---|---|"]
        any_pending = False
        for r in sorted(check_rows, key=lambda x: (x["model"], x["seed"])):
            for role_key in ("reviewer", "referee"):
                part = r["check"].get(role_key)
                if not part:
                    continue
                pend = part.get("pending_review", 0)
                if pend:
                    any_pending = True
                caught_cell = f"{part['bugs_caught']}/{part['bugs_total']}" + (f" ({pend} pending)" if pend else "")
                out.append(
                    f"| {_model_label(r['model'], models)} | {role_key} | {caught_cell} | "
                    f"{part['missed_bugs']} | {part.get('wrong_reason_flags', 0)} | {part['clean_approved']}/{part['clean_total']} | "
                    f"{part['false_alarms']} | {part['balanced_accuracy']:.0%} |"
                )
        out.append("")
        if any_pending:
            out += ["Suggested bug matches stay pending (not counted as caught) until reviewed externally with a yes/no verdict and reason.", ""]

    # Real checker comparison: code-reading vs app-running (aggregate sharded jobs by model, arm, seed)
    real_chk_rows = [r for r in rows if r["arm"] in ("real_check_code", "real_check_app") and r["valid"] and r.get("check")]
    if real_chk_rows:
        out += ["## Real Checker Comparison — Code-reading vs App-running", "",
                "| Model | Mode | Caught | Missed | Wrong reason | Clean ok | False alarms | Couldn't check | Tokens | Guess min |",
                "|---|---|---|---|---|---|---|---|---|---|"]
        any_pending = False
        sum_fields = (
            "bugs_caught", "bugs_total", "missed_bugs", "pending_review", "wrong_reason_flags",
            "clean_approved", "clean_total", "false_alarms", "couldnt_check_cases", "couldnt_check_items",
        )
        grouped_chk = collections.defaultdict(list)
        for r in real_chk_rows:
            grouped_chk[(r["model"], r["arm"], r["seed"])].append(r)
        for (model, arm, _seed) in sorted(grouped_chk):
            grp = grouped_chk[(model, arm, _seed)]
            part = {k: sum(int((r["check"]).get(k, 0)) for r in grp) for k in sum_fields}
            read_sum = sum(int((r.get("budget") or {}).get("read") or 0) for r in grp)
            written_sum = sum(int((r.get("budget") or {}).get("written") or 0) for r in grp)
            mode_label = "App-running" if arm == "real_check_app" else "Code-reading"
            pend = part["pending_review"]
            if pend:
                any_pending = True
            caught_cell = f"{part['bugs_caught']}/{part['bugs_total']}" + (f" ({pend} pending)" if pend else "")
            tokens = written_sum + read_sum
            out.append(
                f"| {_model_label(model, models)} | {mode_label} | {caught_cell} | "
                f"{part['missed_bugs']} | {part['wrong_reason_flags']} | "
                f"{part['clean_approved']}/{part['clean_total']} | {part['false_alarms']} | "
                f"{part['couldnt_check_cases']} cases ({part['couldnt_check_items']} items) | "
                f"{tokens:,.0f} | {phone_minutes({'read': read_sum, 'written': written_sum}):.0f} min |"
            )
        out += ["", "Suggested bar for picking app-running over code-reading: catches at least 20 points more mistakes and gives false alarms on no more than 10% of right versions.", ""]
        if any_pending:
            out += ["Suggested bug matches stay pending (not counted as caught) until reviewed externally with a yes/no verdict and reason.", ""]

    if saw_provisional:
        out += ["Provisional models have not passed Step 1 on the Fold 8 (`SmolSwarm-9B` runs as `Q4_K_M` while `Qwen3.5-9B` and `Ornith-1.5-9B` run as `Q4_0`).", ""]

    return "\n".join(out)


def main():
    p = argparse.ArgumentParser()
    p.add_argument("folder")
    p.add_argument("--out")
    a = p.parse_args()
    t = text(load(a.folder))
    print(t)
    if a.out:
        pathlib.Path(a.out).write_text(t, encoding="utf-8")


if __name__ == "__main__":
    main()
