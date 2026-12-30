"""Proves the tests that an agent may run (real_tasks/<job>/run_tests):

  - they fail on the original code
  - they pass on the real change, and on a second right answer written another way (other_way.json)
  - they fail on both broken copies of the real change (checker_cases.json)

Also shows what the hidden tests say about each, to see if the two agree.
"""
import json
import pathlib
import shutil
import sys
import tempfile
import time

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
from sema_trial import android_repo, checks, run  # noqa: E402
from sema_trial.workspace import Workspace  # noqa: E402


def change(work, edits):
    for e in edits:
        f = work / e["file"]
        text = f.read_text(encoding="utf-8")
        if text.count(e["find"]) != 1:
            raise SystemExit(f"{e['file']}: the text to change appears {text.count(e['find'])} times")
        f.write_text(text.replace(e["find"], e["replace"], 1), encoding="utf-8")


def main(name):
    task = run.load_task(name)
    folder = pathlib.Path(task["dir"])
    real = task["real_commit"]
    broken = json.loads((folder / "checker_cases.json").read_text(encoding="utf-8"))
    other = json.loads((folder / "other_way.json").read_text(encoding="utf-8"))["edits"]
    cases = [("original", None, [], False), ("real change", real, [], True), ("another right answer", None, other, True)]
    cases += [(b["id"].split("__")[1], real, [b], False) for b in broken]
    root = pathlib.Path(tempfile.gettempdir()) / "prove-run-tests"
    work, fresh = root / "work", root / "fresh"
    failed = False
    try:
        for title, commit, edits, should_pass in cases:
            t0 = time.time()
            android_repo.prepare_android_workspace(task, fresh, commit_override=commit)
            if work.exists():
                Workspace(work, work).restore(Workspace(fresh, fresh).snapshot())  # keeps Gradle's build folder
            else:
                shutil.copytree(fresh, work)
            change(work, edits)
            given = {**task, "with_tests": run.add_request_tests(task, work)}
            passed, told = checks.visible(given, work)
            hidden = checks.hidden(task, work)
            ok = passed == should_pass and not told.startswith(("It does not compile", "The tests took"))
            failed |= not ok
            print(f"{'ok  ' if ok else 'BAD '} {title}: tests to run {'pass' if passed else 'fail'}, "
                  f"hidden {hidden['passed']}/{hidden['total']}, {time.time() - t0:.0f} s\n{told}", flush=True)
            for r in hidden["results"]:
                if not r["ok"]:
                    print(f"     hidden: {r['name'].split('.')[-1]}: {r['error'][:200]}")
            print(flush=True)
    finally:
        checks.stop_gradle_daemon(work)
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1]))
