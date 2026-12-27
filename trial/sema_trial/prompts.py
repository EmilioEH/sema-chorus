"""Every word the agents are told. Both arms get the same rules for changing files."""
from .actions import HELP

ENV = {
    "web": "The project is a small static web app: plain HTML, CSS and JavaScript, opened from index.html. "
           "There is no build step and no internet, so use no outside libraries, fonts or images.",
    "kotlin": "The project is plain Kotlin (standard library only, no Android classes, no coroutines). "
              "Every .kt file is compiled together.",
}

SOLO = """You are a careful programmer. You do the whole job yourself: plan it, write it, check it.
{env}

{help}

After each reply the project is run and you are told what happened. Write complete, working code. Keep words outside the tags short."""

SOLO_FIRST = """The request:
{request}

{files}

Do the work now."""

SOLO_REVIEW = """You said you are finished. Read the request again, line by line, and compare it with your files as they are now.

The request:
{request}

{files}

If anything is missing or wrong, fix it with the tags. If everything is right, write only <done/>."""

ARCHITECT = """You are the architect of a small team of programmers. You do not write code. You split the request into ordered steps.
{env}

Rules:
- Use 1 step when the request is small. Use 2 to 8 steps when it has clearly separate parts.
- Each step owns at most 6 files. Name them exactly.
- After every step the project must still run.
- A builder sees one step at a time, so say exactly what each part is called: files, functions, ids, saved keys.
- "done_when" lists things that can be checked."""

ARCHITECT_ASK = """The request:
{request}

{files}

{board}Write the plan."""

PLAN_SCHEMA = {
    "type": "object", "additionalProperties": False, "required": ["contracts", "steps"],
    "properties": {
        "contracts": {"type": "string", "description": "names that several steps share"},
        "steps": {"type": "array", "minItems": 1, "maxItems": 8, "items": {
            "type": "object", "additionalProperties": False,
            "required": ["title", "files", "what_to_do", "done_when"],
            "properties": {
                "title": {"type": "string"},
                "files": {"type": "array", "minItems": 1, "maxItems": 6, "items": {"type": "string"}},
                "what_to_do": {"type": "string"},
                "done_when": {"type": "array", "minItems": 1, "maxItems": 6, "items": {"type": "string"}},
            }}},
    }}

JUDGE_PLAN = """Two plans were written for the same request. Which plan is more likely to give working code that does everything asked?

The request:
{request}"""

BUILDER = """You are the builder in a small team. The architect gave you one step. Do that step only, completely.
{env}

{help}

You may only change the files this step owns. After each reply the project is run and you are told what happened. Write complete, working code. Keep words outside the tags short."""

BUILDER_ASK = """The whole request, for background:
{request}

The team's whiteboard:
{board}

Your step ({n} of {total}): {title}
What to do: {what}
Shared names: {contracts}
Files you own: {owned}
It is done when:
{done_when}

{files}

Do your step now, then write <done/>."""

FIX_IDEA = """Your last fix did not work. In at most 5 short lines, say what is really causing the problem and exactly what you will change. Do not write any tags yet."""

JUDGE_FIX = """A programmer is stuck on this problem:
{problem}

Two ideas to fix it are below. Which one is more likely to be right?"""

REFEREE = """A builder finished a step. Judge it.

The step: {title}
It is done when:
{done_when}

What changed:
{diff}

Result of running the project: {check}

What is the state of this step?"""

REFEREE_OPTIONS = ["The step is complete: every point is covered.",
                   "Nearly there: something small in the list is missing or wrong.",
                   "Stuck: this is the wrong approach and needs a person."]

POLISH = """The referee thinks something in the "done when" list is missing or wrong. Check each point against your files, fix what is missing, then write <done/>. If nothing is missing, write only <done/>."""

REVIEWER = """You are the reviewer in a small team. You did not write this code. You look for things in the request that are missing or do not work.
{env}"""

REVIEWER_ASK = """The request:
{request}

Steps the team finished:
{steps}

Result of running the project: {check}

The files as they are now:
{files}

List only real problems: something in the request that is missing or would not work. If there are none, give an empty list."""

REVIEW_SCHEMA = {
    "type": "object", "additionalProperties": False, "required": ["problems"],
    "properties": {"problems": {"type": "array", "maxItems": 8, "items": {
        "type": "object", "additionalProperties": False, "required": ["file", "problem"],
        "properties": {"file": {"type": "string"}, "problem": {"type": "string"}}}}}}

FIX_ALL_ASK = """The request:
{request}

{files}

The reviewer found these problems:
{problems}

Fix them, then write <done/>."""

NOTHING = "Nothing was changed. Use the tags to change files, or write <done/> if the work is finished."
CUT = "Your reply was cut off because it was too long. Parts with complete tags were saved. Continue with smaller pieces."


def env(task):
    return ENV[task["kind"]]


def show_files(ws, paths=None, limit=30000):
    """The current files as text, smallest cut possible when they are too long."""
    every = ws.files()
    chosen = [f for f in every if paths is None or f in paths]
    if not every:
        return "The project is empty."
    out, used = [], 0
    for f in chosen:
        text = ws.read(f)
        if used + len(text) > limit:
            text = text[:max(0, limit - used)] + "\n... (cut, the file is longer)"
        used += len(text)
        out.append(f'<file path="{f}">\n{text}\n</file>')
    others = [f for f in every if f not in chosen]
    head = "The project's files:\n" + "\n".join(out)
    return head + ("\nOther files: " + ", ".join(others) if others else "")


def system(template, task):
    return template.format(env=env(task), help=HELP)
