"""Every word the agents are told. Both arms get the same rules for changing files."""
from .actions import APP_HELP, HELP, LOOKUP_HELP

ENV = {
    "web": "The project is a small static web app: plain HTML, CSS and JavaScript, opened from index.html. "
           "There is no build step and no internet, so use no outside libraries, fonts or images.",
    "kotlin": "The project is plain Kotlin (standard library only, no Android classes, no coroutines). "
              "Every .kt file is compiled together.",
    "android": "The project is an Android app in Kotlin and Jetpack Compose. Changes are checked with Gradle unit "
               "and screen tests (Robolectric). Use the lookup tags to explore files before editing.",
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

APP_CHECK_PLAN_SYS = """You are the checker in a small team. Write a short test checklist from the user's request alone. You have not seen any code."""

APP_CHECK_PLAN_ASK = """The request:
{request}

Write 3 to 6 short, checkable lines covering what the request asks for and that existing behavior still works."""

CHECKLIST_SCHEMA = {
    "type": "object",
    "additionalProperties": False,
    "required": ["checks"],
    "properties": {
        "checks": {
            "type": "array",
            "minItems": 3,
            "maxItems": 6,
            "items": {"type": "string"},
        }
    },
}

APP_CHECK_USE_SYS = """You are the checker in a small team. Use the live Android app to test each item on the checklist.
Reply with ONE <app .../> tag at a time to interact with the app, or <done/> when you have tested everything you can.
{app_help}"""

APP_CHECK_USE_ASK = """Checklist to test:
{checklist}

Initial screen:
{screen}

Reply with ONE <app .../> action now."""

APP_CHECK_REPORT_ASK = """Based ONLY on what the app actually showed during testing, mark every checklist item as:
- "works" (you saw it work on screen)
- "broken" (you saw it fail on screen; you MUST quote concrete screen evidence)
- "couldnt_check" (you could not reach or verify it; never mark it as works)

Checklist:
{checklist}"""

APP_CHECK_RESULTS_SCHEMA = {
    "type": "object",
    "additionalProperties": False,
    "required": ["results"],
    "properties": {
        "results": {
            "type": "array",
            "items": {
                "type": "object",
                "additionalProperties": False,
                "required": ["check", "status", "evidence"],
                "properties": {
                    "check": {"type": "string"},
                    "status": {"type": "string", "enum": ["works", "broken", "couldnt_check"]},
                    "evidence": {"type": "string"},
                },
            },
        }
    },
}

APP_FIX_ASK = """The request:
{request}

{files}

The live app check and existing tests found these problems:
{problems}

Fix them, then write <done/>."""

NOTHING = "Nothing was changed. Use the tags to change files, or write <done/> if the work is finished."
LOOKED_ENOUGH = ("You have looked around for a while and changed nothing. Decide now how you will do it, "
                 "then make the change with the tags.")
CUT = "Your reply was cut off because it was too long. Parts with complete tags were saved. Continue with smaller pieces."


def env(task):
    return ENV[task["kind"]]


def show_files(ws, paths=None, limit=30000):
    """The current files as text, or a concise overview for large projects when paths is None."""
    every = ws.files()
    if not every:
        return "The project is empty."
    if paths is None:
        total_chars = sum(len(ws.read(f)) for f in every)
        if total_chars > limit:
            top = sorted({f.split("/", 1)[0] + ("/" if "/" in f else "") for f in every})
            shown = ", ".join(top[:40]) + (f", ... ({len(top) - 40} more)" if len(top) > 40 else "")
            kb = max(1, round(total_chars / 1024))
            return (
                f'This project has {len(every)} files (~{kb} KB). '
                'Start with <search query="..."/> to find relevant code, or <list path="app/src"/> and <read path="..." start="1" end="120"/> before editing.'
                f'\nTop-level entries: {shown}'
            )
    chosen = [f for f in every if paths is None or f in paths]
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


def changes_so_far(ws, limit=12_000):
    """What the agent has changed. Android projects are too big to show whole, so without this an
    agent that starts a new page has no idea what it already did."""
    diff = ws.diff()
    if not diff:
        return "You have not changed any file yet."
    if len(diff) > limit:
        diff = diff[:limit] + "\n... (cut, there is more)"
    return "Your changes so far, as a diff:\n" + diff


def request_tests(task):
    """Told only to the group that gets tests it can run."""
    if not task.get("with_tests"):
        return ""
    return ("\n\nTests for this request are already in the project: " + ", ".join(task["with_tests"]) + "\n"
            "They use the app like a person would. They run after every change, and you are told in plain words which "
            "ones fail and why. You can read them but not change them. The work is finished when all of them pass.")


def system(template, task):
    text = template.format(env=env(task), help=HELP)
    if task["kind"] == "android":
        text += "\n\n" + LOOKUP_HELP
        if template is SOLO:
            text += "\n\n" + APP_HELP
    return text
