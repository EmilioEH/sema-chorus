"""Puts all result files together and says, in plain words, who did better.

  python -m sema_trial.report results/ --out report.md
"""
import argparse
import collections
import json
import pathlib
import random

# Speeds used to guess the time on the phone. Qwen3.5-4B Q4_0 on the AI chip of a
# Galaxy S26+ (same chip family): llama.cpp pull request 32582, November 2026.
# Replace them with the numbers from the phone speed test.
PHONE_READ, PHONE_WRITE = 2000, 20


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
        if r["valid"]:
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


def text(rows):
    out = ["# Team against one agent", ""]
    for model in sorted({r["model"] for r in rows}):
        mine = [r for r in rows if r["model"] == model]
        c = compare(mine)
        s, t = c["arms"]["solo"], c["arms"]["chorus"]
        lost = sum(not r["valid"] for r in mine)
        out += [f"## {model}", "", verdict(c), "",
                "| | One agent | Team |", "|---|---|---|",
                f"| Checks passed | {s['score']:.0%} | {t['score']:.0%} |",
                f"| Jobs fully right | {s['solved']:.0%} | {t['solved']:.0%} |",
                f"| Tokens written | {s['written']:,.0f} | {t['written']:,.0f} |",
                f"| Tokens read | {s['read']:,.0f} | {t['read']:,.0f} |",
                f"| Model calls | {s['calls']:.0f} | {t['calls']:.0f} |",
                *([f"| Guess of the time on the phone | {phone_minutes(s):.0f} min | {phone_minutes(t):.0f} min |"]
                  if "4b" in model else []), "",  # the speeds above are only for the 4B model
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
