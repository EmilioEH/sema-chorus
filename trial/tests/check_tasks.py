"""Slow check with the real browser and the real Kotlin compiler:
the reference solutions pass everything, and the starting points do not."""
import pathlib
import sys
from concurrent.futures import ThreadPoolExecutor

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
from sema_trial import checks, run  # noqa: E402


def one(name):
    task = run.load_task(name)
    folder = pathlib.Path(task["dir"])
    bad = []
    ok, text = checks.visible(task, folder / "solution")
    if not ok:
        bad.append(f"the solution does not run: {text}")
    r = checks.hidden(task, folder / "solution")
    if r["passed"] != r["total"] or len(r["results"]) != r["total"]:
        bad.append(f"the solution passes {r['passed']} of {r['total']}: {[x for x in r['results'] if not x['ok']]}")
    start = 0
    if (folder / "start").exists():
        ok, text = checks.visible(task, folder / "start")
        if not ok:
            bad.append(f"the starting point does not run: {text}")
        start = checks.hidden(task, folder / "start")["passed"]
        if start > r["total"] / 4:
            bad.append(f"the starting point already passes {start} of {r['total']}")
    return name, r["total"], start, bad


names = sys.argv[1:] or run.all_tasks()
failed = False
with ThreadPoolExecutor(3) as pool:
    for name, total, start, bad in pool.map(one, names):
        print(f"{'BAD ' if bad else 'ok  '} {name}: {total} checks, the starting point passes {start}", *bad, sep="\n     ")
        failed |= bool(bad)
sys.exit(failed)
