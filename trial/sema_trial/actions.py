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

When the work is finished, write <done/>."""

_TOKEN = re.compile(
    r'<write\s+path="([^"]+)"\s*>\n?(.*?)\n?</write>'
    r'|<edit\s+path="([^"]+)"\s*>\s*<find>(.*?)</find>\s*<replace>(.*?)</replace>\s*</edit>'
    r'|<delete\s+path="([^"]+)"\s*/?>',
    re.S)


def parse(text):
    """Returns (actions, done, problems)."""
    actions = []
    for m in _TOKEN.finditer(text):
        if m.group(1) is not None:
            actions.append(("write", m.group(1), _unfence(m.group(2)) + "\n"))
        elif m.group(3) is not None:
            actions.append(("edit", m.group(3), _trim(m.group(4)), _trim(m.group(5))))
        else:
            actions.append(("delete", m.group(6)))
    rest = _TOKEN.sub("", text)
    problems = []
    if re.search(r"<(write|edit)\s+path=", rest):
        problems.append("One tag was not closed, so that part was ignored. Send it again, complete.")
    return actions, bool(re.search(r"<done\s*/?>", rest)), problems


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
        path = ws.clean(a[1])
        if path is None:
            notes.append(f"{a[1]}: refused, that place is off limits")
            continue
        if allowed is not None and path not in allowed and not (on_scope and on_scope(path)):
            notes.append(f"{path}: refused, this step does not own that file")
            continue
        if a[0] == "write":
            note = ws.write(path, a[2])
        elif a[0] == "edit":
            note = ws.edit(path, a[2], a[3])
        else:
            note = ws.delete(path)
        notes.append(note)
        changed += any(note.endswith(w) for w in ("edited", "deleted", "lines"))
    return notes, changed
