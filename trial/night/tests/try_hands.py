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
    [{"do": "tap", "target": "t1"}, {"do": "drag", "target": "t1", "from": "bottom right", "dx": 50, "dy": 0}],
]
# Names are typed into a small window with a blinking cursor. The test tools never call that one "still", which once looked like a crash.
NAMES = {
    "cudo-text-box": [{"do": "tap", "target": "Sample Board"}, {"do": "type", "target": "Sample Board", "text": "Trip"}, {"do": "tap", "target": "Save"}],
    "cudo-group-box": [{"do": "tap", "target": "Frame 1"}, {"do": "tap", "target": "Name frame"}, {"do": "type", "text": "Home"}, {"do": "tap", "target": "Save"}],
}


def main(name, change=""):
    task = trial.load_task(name)
    work = pathlib.Path("work").resolve() / name
    android_repo.prepare_android_workspace(task, work)
    old = None
    if change:  # the real change beside the app before it
        old = work.with_name(name + "-old")
        work.rename(old) if not old.exists() else None
        android_repo.prepare_android_workspace(task, work, commit_override=task["real_commit"])
    try:
        phone, bad = app.Phone(work, old), 0
        for steps, fresh in [(u, i == 2) for i, u in enumerate(USES if name not in NAMES else USES[:2])] + ([(NAMES[name], True)] if name in NAMES else []):
            t0 = time.time()
            told, wrong = phone.use(steps, fresh=fresh)
            bad += bool(wrong) or "crashed" in told
            print(f"{steps}\n({name}, {time.time() - t0:.0f} s)\n{wrong or told}\n" + "-" * 60, flush=True)
        return 1 if bad else 0
    finally:
        checks.stop_gradle_daemon(work)


if __name__ == "__main__":
    sys.exit(main(*sys.argv[1:]))
