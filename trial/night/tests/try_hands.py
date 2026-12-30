"""Opens the app as it was before a job and uses it, to see that the hands and eyes work. No model."""
import pathlib
import sys
import time

from sema_trial import android_repo, checks, run as trial

from .. import app

STEPS = [
    [{"do": "tap", "x": 128, "y": 420}, {"do": "tap", "target": "Undo"}, {"do": "drag", "x": 128, "y": 420, "dx": 60, "dy": 20}, {"do": "reopen"}, {"do": "unfold"}],
    [{"do": "tap", "x": 118, "y": 298}, {"do": "tap", "x": 30, "y": 480}],
    [{"do": "tap", "x": 298, "y": 418}, {"do": "tap", "x": 118, "y": 298}, {"do": "tap", "target": "No such button"}],
]


def main(name):
    task = trial.load_task(name)
    work = pathlib.Path("work").resolve() / name
    android_repo.prepare_android_workspace(task, work)
    t0 = time.time()
    try:
        got, wrong = app.play(work, STEPS)
        print(name, "took", round(time.time() - t0), "s", wrong or "")
        for s, g in zip(STEPS, got):
            print(app.tell(s, g), "\n" + "-" * 60)
        return 1 if wrong or not got else 0
    finally:
        checks.stop_gradle_daemon(work)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1]))
