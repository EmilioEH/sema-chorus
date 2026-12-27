"""Arm A: one agent does everything, with the same budget, checks and rules as the team."""
from . import prompts as P
from .actions import apply, parse
from .checks import visible

CONTEXT_CHARS = 38_000  # about 12,000 tokens, which leaves room for a reply in 16,000


def run(task, ws, llm, keep_good):
    system = {"role": "system", "content": P.system(P.SOLO, task)}

    def fresh(note=""):
        body = P.SOLO_FIRST.format(request=task["request"], files=P.show_files(ws))
        return [system, {"role": "user", "content": body + note}]

    messages = fresh()
    think, idle, fails, reviews = 3000, 0, 0, 0
    passed, report = None, ""
    while True:
        text, finish = llm.chat("solo", messages, think=think)
        think = 0
        actions, done, problems = parse(text)
        notes, changed = apply(ws, actions)
        if finish == "length":
            problems.append(P.CUT)
        if changed or passed is None:
            passed, report = visible(task, ws.work)
            keep_good(passed)
            fails = 0 if passed else fails + 1
            if fails and fails % 2 == 0:
                think = 1500  # stuck twice: allow it to think again
        idle = 0 if changed else idle + 1

        if done and passed and finish != "length":
            if (reviews and not changed) or reviews >= 3:
                return "finished"
            reviews += 1
            messages = [system, {"role": "user", "content": P.SOLO_REVIEW.format(
                request=task["request"], files=P.show_files(ws))}]
            continue
        if idle >= 4:
            return "stopped: no changes four times in a row"

        said = "\n".join(notes + problems + [report if changed or done else P.NOTHING])
        messages += [{"role": "assistant", "content": text}, {"role": "user", "content": said}]
        if sum(len(m["content"]) for m in messages) > CONTEXT_CHARS:
            # Too long to keep: start again from the files as they are now.
            messages = fresh("\n\nYou have already done part of this. The files above are your work so far.\n"
                             f"Result of running the project: {report}")
