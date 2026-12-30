"""Arm A: one agent does everything, with the same budget, checks and rules as the team."""
import time

from . import app_driver, prompts as P
from .actions import apply, has_app_actions, has_lookups, parse
from .checks import BuildGuard, visible

CONTEXT_CHARS = 50_000  # about 16,000 tokens, which leaves room to think and reply in 24,000
PAGES_AT_ONCE = 20_000
LOOKS_BEFORE_A_WORD = 8  # looking things up this often in a row, without changing anything
LEFT_OUT = " ... (left out to save room, look it up again if you need it)"


def size(messages):
    return sum(len(m["content"]) for m in messages)


def make_room(messages, limit=CONTEXT_CHARS):
    """Shortens the oldest pages first, so the newest ones and the thread of the work stay.

    Before, the whole conversation was thrown away. An agent that had only read code by then forgot all
    of it and read the same pages again, over and over.
    """
    out = [dict(m) for m in messages]
    for m in out[2:-4]:
        if size(out) <= limit * 0.4:
            break
        keep = 160 if m["role"] == "user" else 500
        if len(m["content"]) > keep + len(LEFT_OUT) and not m["content"].endswith(LEFT_OUT):
            m["content"] = m["content"][:keep].rstrip() + LEFT_OUT
    return out


def run(task, ws, llm, keep_good):
    system = {"role": "system", "content": P.system(P.SOLO, task)}
    guard = BuildGuard(ws, task)

    def fresh(note=""):
        body = P.SOLO_FIRST.format(request=task["request"] + P.request_tests(task), files=P.show_files(ws))
        return [system, {"role": "user", "content": body + note}]

    is_android = task["kind"] == "android"
    start = ""
    if task.get("with_tests"):
        start = "\n\nHow the project does now:\n" + visible(task, ws.work)[1]
    messages = fresh(start)
    think, idle, fails, reviews, looks = 3000, 0, 0, 0, 0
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
            looks = 0 if changed else looks + 1
            if is_android and looks and looks % LOOKS_BEFORE_A_WORD == 0:
                extra = [*extra, P.LOOKED_ENOUGH]
                think = 1500  # its only other plan was made before it had seen any code
            pages = "\n".join(notes)
            if len(pages) > PAGES_AT_ONCE:
                pages = pages[:PAGES_AT_ONCE] + "\n... (the rest was left out, that was too much to show at once)"
            said = "\n".join([pages] * bool(notes) + app_notes + problems + extra)
            messages += [{"role": "assistant", "content": text}, {"role": "user", "content": said}]
            if is_android and size(messages) > CONTEXT_CHARS:
                messages = make_room(messages)
                messages[-1]["content"] += "\n\nOlder pages were shortened to save room. " + P.changes_so_far(ws)
            if size(messages) > CONTEXT_CHARS:
                # Too long to keep: start again from the files as they are now.
                so_far = P.changes_so_far(ws) if is_android else "The files above are your work so far."
                messages = fresh(f"\n\nYou have already done part of this. {so_far}\n\n"
                                 f"Result of running the project: {report}")
    finally:
        close_session()
