"""Opens the app as it was before a job and uses it, to see that the hands and eyes work. No model."""
import pathlib
import sys
import time

from sema_trial import android_repo, checks, run as trial

from .. import app

USES = [
    [{"do": "tap", "target": "Sample note"}, {"do": "tap", "target": "Undo"}, {"do": "drag", "target": "s1", "dx": 60, "dy": 20}],
    [{"do": "reopen"}, {"do": "unfold"}],
    [{"do": "tap", "target": "Box b1"}, {"do": "tap", "x": 30, "y": 480}],
    [{"do": "tap", "target": "Hello Cudo board"}, {"do": "tap", "target": "No such button"}],
    [{"do": "tap", "target": "Hello Cudo board"}],
    [{"do": "back"}, {"do": "tap", "target": "Frame 1"}],
]
# The name of the board, or its menu: opens a field with a blinking cursor, which once looked like a crash.
NAME = [{"do": "tap", "target": "Sample Board"}]


def main(name):
    task = trial.load_task(name)
    work = pathlib.Path("work").resolve() / name
    android_repo.prepare_android_workspace(task, work)
    t0 = time.time()
    try:
        phone, bad = app.Phone(work), 0
        for steps, fresh in [(u, i == 2) for i, u in enumerate(USES)] + [(NAME, True)]:
            t0 = time.time()
            told, wrong = phone.use(steps, fresh=fresh)
            bad += bool(wrong) or "crashed" in told
            print(f"{steps}\n({name}, {time.time() - t0:.0f} s)\n{wrong or told}\n" + "-" * 60, flush=True)
        return 1 if bad else 0
    finally:
        checks.stop_gradle_daemon(work)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1]))
