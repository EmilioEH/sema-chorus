"""The one way both arms change files: plain tags in the reply."""
import re

HELP = """You change files by writing these tags in your reply. Nothing else changes a file.

To create a file or replace all of it:
<write path="index.html">
the full text of the file
</write>

To change one part of a file (the text to find must appear exactly once):
<edit path="app.js">
<find>old text</find>
<replace>new text</replace>
</edit>

To remove a file:
<delete path="old.js"/>

When the work is finished, write <done/>.

Duplicate imports in .kt/.java files are cleaned up automatically. If a change breaks the build, the files revert to the last version that compiled."""

LOOKUP_HELP = """To explore the project before editing (read-only, does not change files):
<list/>
<list path="app/src/main"/>
<search query="MiniMap"/>
<search query="MiniMap" path="app/src/main"/>
<read path="app/src/main/java/Example.kt" start="1" end="120"/>"""

APP_HELP = """To open and use the live app (at most 25 actions per check; opens automatically on first call):
<app action="open"/>
<app action="tap" target="#3"/>
<app action="type" target="#2" text="Tacos"/>
<app action="drag" x1="200" y1="300" x2="360" y2="300"/>
<app action="scroll" direction="down"/>
<app action="back"/>
<app action="reopen"/>
<app action="fold"/>
<app action="unfold"/>"""

_TOKEN = re.compile(
    r'<write\s+path="([^"]+)"\s*>\n?(.*?)\n?</write>'
    r'|<edit\s+path="([^"]+)"\s*>\s*<find>(.*?)</find>\s*<replace>(.*?)</replace>\s*</edit>'
    r'|<delete\s+path="([^"]+)"\s*/?>'
    r'|<list(?:\s+path="([^"]*)")?\s*/?>'
    r'|<search\s+([^>]*?)\s*/?>'
    r'|<read\s+([^>]*?)\s*/?>'
    r'|<app\s+([^>]*?)\s*/?>',
    re.S)
_ATTR = re.compile(r'(\w+)="([^"]*)"')
_APP_KEYS = {"action", "target", "text", "direction", "x1", "y1", "x2", "y2", "dx", "dy"}


def parse(text):
    """Returns (actions, done, problems)."""
    actions = []
    for m in _TOKEN.finditer(text):
        if m.group(1) is not None:
            actions.append(("write", m.group(1), _unfence(m.group(2)) + "\n"))
        elif m.group(3) is not None:
            actions.append(("edit", m.group(3), _trim(m.group(4)), _trim(m.group(5))))
        elif m.group(6) is not None:
            actions.append(("delete", m.group(6)))
        elif m.group(8) is not None:
            attrs = dict(_ATTR.findall(m.group(8)))
            if attrs.get("query"):
                actions.append(("search", attrs["query"], attrs.get("path", "")))
        elif m.group(9) is not None:
            attrs = dict(_ATTR.findall(m.group(9)))
            if attrs.get("path"):
                start = int(attrs["start"]) if attrs.get("start", "").isdigit() else 1
                end = int(attrs["end"]) if attrs.get("end", "").isdigit() else start + 119
                actions.append(("read", attrs["path"], start, end))
        elif m.group(10) is not None:
            attrs = {k: v for k, v in _ATTR.findall(m.group(10)) if k in _APP_KEYS}
            if attrs.get("action"):
                actions.append(("app", attrs))
        else:
            actions.append(("list", m.group(7) or ""))
    rest = _TOKEN.sub("", text)
    problems = []
    if re.search(r"<(write|edit)\s+path=", rest):
        problems.append("One tag was not closed, so that part was ignored. Send it again, complete.")
    return actions, bool(re.search(r"<done\s*/?>", rest)), problems


def has_lookups(actions):
    """Returns True if any parsed action is a read-only lookup tag."""
    return any(a[0] in ("list", "search", "read") for a in actions)


def has_app_actions(actions):
    """Returns True if any parsed action interacts with the live app."""
    return any(a[0] == "app" for a in actions)


def _unfence(body):
    m = re.fullmatch(r"\s*```[\w+-]*\n(.*?)\n?```\s*", body, re.S)
    return m.group(1) if m else body


def _trim(s):
    if s.startswith("\n"):
        s = s[1:]
    if s.endswith("\n"):
        s = s[:-1]
    return s


def apply(ws, actions, allowed=None, on_scope=None):
    """Applies actions. `allowed` is the set of files this milestone owns (None = all)."""
    notes, changed = [], 0
    for a in actions:
        kind = a[0]
        if kind == "app":
            continue
        if kind == "list":
            notes.append(ws.list_files(a[1]))
            continue
        if kind == "search":
            notes.append(ws.search_code(a[1], a[2]))
            continue
        if kind == "read":
            notes.append(ws.read_lines(a[1], a[2], a[3]))
            continue
        path = ws.clean(a[1])
        if path is None:
            notes.append(f"{a[1]}: refused, that place is off limits")
            continue
        if allowed is not None and path not in allowed and not (on_scope and on_scope(path)):
            notes.append(f"{path}: refused, this step does not own that file")
            continue
        if kind == "write":
            note = ws.write(path, a[2])
        elif kind == "edit":
            note = ws.edit(path, a[2], a[3])
        else:
            note = ws.delete(path)
        notes.append(note)
        changed += any(note.endswith(w) for w in ("edited", "deleted", "lines"))
    return notes, changed
