"""Arm A: one agent does everything, with the same budget, checks and rules as the team."""
import time

from . import app_driver, prompts as P
from .actions import apply, has_app_actions, has_lookups, parse
from .checks import BuildGuard, visible

CONTEXT_CHARS = 38_000  # about 12,000 tokens, which leaves room for a reply in 16,000


def run(task, ws, llm, keep_good):
    system = {"role": "system", "content": P.system(P.SOLO, task)}
    guard = BuildGuard(ws, task)

    def fresh(note=""):
        body = P.SOLO_FIRST.format(request=task["request"] + P.request_tests(task), files=P.show_files(ws))
        return [system, {"role": "user", "content": body + note}]

    messages = fresh()
    is_android = task["kind"] == "android"
    think, idle, fails, reviews = 3000, 0, 0, 0
    passed, report = None, ""
    session = None

    def close_session():
        nonlocal session
        if session is not None:
            session.close()
            session = None

    try:
        while True:
            text, finish = llm.chat("solo", messages, think=think)
            think = 0
            actions, done, problems = parse(text)
            notes, changed = apply(ws, actions)
            looked_up = has_lookups(actions)
            used_app = has_app_actions(actions)
            if changed and session is not None:
                close_session()
            app_notes = []
            if is_android and used_app and not changed:
                for _, attrs in (a for a in actions if a[0] == "app"):
                    if session is None:
                        try:
                            session = app_driver.open_session(task, ws.work)
                            screen = session.last_screen
                            if str(attrs.get("action", "")).lower() == "open":
                                app_notes.append(f"App opened.\n{screen}")
                                continue
                        except app_driver.AppSessionError as exc:
                            app_notes.append(str(exc))
                            break
                    app_notes.append(session.act(attrs))
            elif is_android and used_app and changed:
                app_notes.append("Files were edited; send <app .../> on the next reply to open the updated app.")
            if finish == "length":
                problems.append(P.CUT)
            revert_note = ""
            should_check = changed or (passed is None and not is_android and not looked_up and not used_app) or (done and passed is None)
            if should_check:
                started = time.time()
                passed, report = visible(task, ws.work)
                llm_log = getattr(llm, "log", None)
                if llm_log:
                    llm_log[-1]["check_seconds"] = round(time.time() - started)
                if task.get("with_tests"):
                    keep_good(passed, getattr(report, "rank", (0, 0)))
                else:
                    keep_good(passed)
                if changed:
                    _, revert_note = guard.handle(passed, report)
                fails = 0 if passed else fails + 1
                if fails and fails % 2 == 0:
                    think = 1500  # stuck twice: allow it to think again
            idle = 0 if (changed or looked_up or used_app) else idle + 1

            if done and passed and finish != "length":
                if (reviews and not changed) or reviews >= 3:
                    return "finished"
                reviews += 1
                files = P.show_files(ws) + ("\n\n" + P.changes_so_far(ws) if is_android else "")
                messages = [system, {"role": "user", "content": P.SOLO_REVIEW.format(
                    request=task["request"] + P.request_tests(task), files=files)}]
                continue
            if idle >= 4:
                return "stopped: no changes four times in a row"

            extra = ([report] + ([revert_note] if revert_note else [])) if (changed or done) else ([] if (looked_up or used_app) else [P.NOTHING])
            said = "\n".join(notes + app_notes + problems + extra)
            messages += [{"role": "assistant", "content": text}, {"role": "user", "content": said}]
            if sum(len(m["content"]) for m in messages) > CONTEXT_CHARS:
                # Too long to keep: start again from the files as they are now.
                so_far = P.changes_so_far(ws) if is_android else "The files above are your work so far."
                messages = fresh(f"\n\nYou have already done part of this. {so_far}\n\n"
                                 f"Result of running the project: {report}")
    finally:
        close_session()
