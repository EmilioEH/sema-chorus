"""Many fresh tries at one job: how often is one fully right, and can the right one be found?

  python -m sema_trial.many_tries results/ --out many-tries.md
"""
import argparse
import collections
import pathlib
import random

from .report import PHONE_READ, PHONE_WRITE, load

GROUPS = {"solo": "As before", "solo_tests": "With tests it can run"}


def tests_say_yes(r):
    t = r.get("request_tests") or {}
    return bool(t.get("total")) and t["passed"] == t["total"]


def hit_the_cap(r):
    return r["end"].startswith(("budget used up", "time used up"))


def phone_minutes(r):
    b = r["budget"]
    return (b["read"] / PHONE_READ + b["written"] / PHONE_WRITE) / 60


def own_score(r):
    v = r.get("own_verdict") or {}
    return {"yes": 1, "no": -1}.get(v.get("says"), 0) * (v.get("sure") or 0)


def chance_of_picking_right(rows, score, n, rounds=4000):
    """Takes n tries by luck of the draw, lets `score` pick one, and counts how often that one is right."""
    rng = random.Random(1)
    n = min(n, len(rows))
    hits = 0.0
    for _ in range(rounds):
        some = rng.sample(rows, n)
        top = max(score(r) for r in some)
        best = [r for r in some if score(r) == top]
        hits += sum(r["solved"] for r in best) / len(best)
    return hits / rounds


def chance_one_is_right(rows, n):
    wrong, left, p = sum(not r["solved"] for r in rows), len(rows), 1.0
    for _ in range(min(n, left)):
        p *= wrong / left if left else 0
        wrong, left = max(0, wrong - 1), left - 1
    return 1 - p


def median(v):
    v = sorted(v)
    return (v[len(v) // 2] + v[(len(v) - 1) // 2]) / 2 if v else 0


def text(rows):
    out = ["# Many fresh tries at one job", ""]
    by = {a: sorted((r for r in rows if r["arm"] == a), key=lambda r: r["seed"]) for a in GROUPS}
    good = {a: [r for r in v if r["valid"]] for a, v in by.items()}
    line = lambda name, f: out.append(f"| {name} | " + " | ".join(str(f(good[a])) if good[a] else "-" for a in GROUPS) + " |")
    out += ["| | " + " | ".join(GROUPS.values()) + " |", "|---|---|---|"]
    line("Tries that count", len)
    line("Everything right (hidden tests)", lambda v: sum(r["solved"] for r in v))
    line("Best score", lambda v: f"{max(r['passed'] for r in v)} of {v[0]['total']}")
    line("Scores", lambda v: ", ".join(f"{k} of {v[0]['total']}: {n}" for k, n in sorted(collections.Counter(r["passed"] for r in v).items())))
    line("The tests it can run all pass", lambda v: sum(map(tests_say_yes, v)))
    line("Hit a cap (writing, reading or time)", lambda v: sum(map(hit_the_cap, v)))
    line("Said it was finished", lambda v: sum(r["end"].startswith("finished") for r in v))
    line("Tokens written, middle try", lambda v: f"{median([r['budget']['written'] for r in v]):,.0f}")
    line("Tokens read, middle try", lambda v: f"{median([r['budget']['read'] for r in v]):,.0f}")
    line("Minutes on GitHub's computer, middle try", lambda v: f"{median([r['budget']['seconds'] / 60 for r in v]):.0f}")
    line("Guess for the model's part on the Fold, minutes", lambda v: f"{median([phone_minutes(r) for r in v]):.0f}")

    every = [r for v in good.values() for r in v]
    out += ["", "## Do the tests it can run agree with the hidden tests?", "",
            "| | Hidden tests: right | Hidden tests: wrong |", "|---|---|---|"]
    for says, name in ((True, "Its tests say right"), (False, "Its tests say wrong")):
        n = [sum(tests_say_yes(r) == says and r["solved"] == s for r in every) for s in (True, False)]
        out.append(f"| {name} | {n[0]} | {n[1]} |")
    same = sum(tests_say_yes(r) == r["solved"] for r in every)
    out += ["", f"They agree on {same} of {len(every)} tries."]

    out += ["", "## Can the right try be found?", ""]
    for a, v in good.items():
        if not any(r["solved"] for r in v):
            out.append(f"- **{GROUPS[a]}:** no try was fully right, so there was nothing to find.")
            continue
        for n in (5, 10, len(v)):
            out.append(f"- **{GROUPS[a]}, {n} tries:** one is right {chance_one_is_right(v, n):.0%} of the time. The model picks a right one "
                       f"{chance_of_picking_right(v, own_score, n):.0%}, the tests pick a right one "
                       f"{chance_of_picking_right(v, lambda r: (r.get('request_tests') or {}).get('passed', 0), n):.0%}.")
    said = collections.Counter(((r.get("own_verdict") or {}).get("says", "unclear"), r["solved"]) for r in every)
    out += ["", "What the model said about its own finished work: " +
            "; ".join(f"said {k[0]}, was {'right' if k[1] else 'wrong'}: {n}" for k, n in sorted(said.items())) + "."]

    fails = collections.Counter(h["name"].split(".")[-1] for r in every for h in r["hidden"] if not h["ok"])
    out += ["", "## Hidden tests that failed most", ""] + [f"- {k}: {n} of {len(every)}" for k, n in fails.most_common()]

    out += ["", "## Every try", "", "| Group | Try | Hidden | Its tests | Model says | Written | Minutes | How it ended |", "|---|---|---|---|---|---|---|---|"]
    for a, v in by.items():
        for r in v:
            t, w = r.get("request_tests") or {}, r.get("own_verdict") or {}
            out.append(f"| {GROUPS[a]} | {r['seed']} | {r['passed']} of {r['total']} | {t.get('passed', '-')} of {t.get('total', '-')} | "
                       f"{w.get('says', '-')}, {w.get('sure', 0)}% sure | {r['budget']['written']:,} | {r['budget']['seconds'] / 60:.0f} | "
                       f"{r['end']}{'' if r['valid'] else ' (not counted)'} |")
    return "\n".join(out) + "\n"


def main():
    p = argparse.ArgumentParser()
    p.add_argument("folder")
    p.add_argument("--out")
    a = p.parse_args()
    t = text([r for r in load(a.folder) if r["arm"] in GROUPS])
    if a.out:
        pathlib.Path(a.out).write_text(t, encoding="utf-8")
    print(t)


if __name__ == "__main__":
    main()
