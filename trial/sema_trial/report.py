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


def _load_models():
    try:
        return json.loads(MODELS_JSON.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        return {}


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


def text(rows):
    models = _load_models()
    saw_provisional = any(models.get(r.get("model"), {}).get("provisional") for r in rows)
    out = ["# Team against one agent", ""]

    # Round 2: Solo vs Team pairs
    pair_rows = [r for r in rows if r["arm"] in ("solo", "chorus")]
    for model in sorted({r["model"] for r in pair_rows}):
        mine = [r for r in pair_rows if r["model"] == model]
        c = compare(mine)
        s, t = c["arms"]["solo"], c["arms"]["chorus"]
        lost = sum(not r["valid"] for r in mine)
        out += [f"## {_model_label(model, models)}", "", verdict(c), "",
                "| | One agent | Team |", "|---|---|---|",
                f"| Checks passed | {s['score']:.0%} | {t['score']:.0%} |",
                f"| Jobs fully right | {s['solved']:.0%} | {t['solved']:.0%} |",
                f"| Tokens written | {s['written']:,.0f} | {t['written']:,.0f} |",
                f"| Tokens read | {s['read']:,.0f} | {t['read']:,.0f} |",
                f"| Model calls | {s['calls']:.0f} | {t['calls']:.0f} |",
                f"| Guess of the time on the phone | {phone_minutes(s):.0f} min | {phone_minutes(t):.0f} min |", "",
                f"Team minus one agent: {c['diff'] * 100:+.0f} points, likely between {c['low'] * 100:+.0f} and "
                f"{c['high'] * 100:+.0f}. {c['tasks']} tasks, {c['pairs']} pairs of runs, {lost} runs thrown out. "
                f"The team won {c['wins']} tasks and lost {c['losses']}.", "",
                "| Task | Size | One agent | Team |", "|---|---|---|---|"]
        for task in sorted({r["task"] for r in mine}):
            of = {a: [r["score"] for r in mine if r["task"] == task and r["arm"] == a and r["valid"]] for a in ("solo", "chorus")}
            show = lambda v: " ".join(f"{x:.0%}" for x in v) or "-"
            out.append(f"| {task} | {next(r['size'] for r in mine if r['task'] == task)} | {show(of['solo'])} | {show(of['chorus'])} |")
        ends = collections.Counter((r["arm"], r["end"]) for r in mine)
        out += ["", "How runs ended: " + "; ".join(f"{a}: {e} ({n})" for (a, e), n in sorted(ends.items())), ""]

    # Round 1 & Round 3: single-step arms (build_only, build_from_plan, plan_eval, plan_only, mix)
    step_arms = ("plan_only", "plan_eval", "build_only", "build_from_plan", "mix")
    for arm in step_arms:
        sub = [r for r in rows if r["arm"] == arm and r["valid"]]
        if not sub:
            continue
        title = {
            "plan_only": "Round 1 — Plan only (valid plans)",
            "plan_eval": "Round 1 — Plan quality (built by fixed builder)",
            "build_only": "Round 1 — Build from same good plan",
            "build_from_plan": "Round 1 — Plan quality (built by fixed builder)",
            "mix": "Round 3 — Best-role Mix",
        }[arm]
        out += [f"## {title}", "",
                "| Model | Runs | Checks passed | Jobs fully right | Tokens written | Tokens read | Guess min |",
                "|---|---|---|---|---|---|---|"]
        model_scores = []
        for model in sorted({r["model"] for r in sub}):
            mine = [r for r in sub if r["model"] == model]
            avg_score = _avg(mine, lambda r: r["score"])
            avg_solved = _avg(mine, lambda r: int(r["solved"]))
            model_scores.append((avg_score, avg_solved, model))
            a_stats = {"read": _avg(mine, lambda r: r["budget"]["read"]),
                       "written": _avg(mine, lambda r: r["budget"]["written"])}
            out.append(
                f"| {_model_label(model, models)} | {len(mine)} | {avg_score:.0%} | "
                f"{avg_solved:.0%} | "
                f"{a_stats['written']:,.0f} | {a_stats['read']:,.0f} | {phone_minutes(a_stats):.0f} min |"
            )
        out.append("")
        reps = collections.Counter((r["model"], r["task"]) for r in sub)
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
