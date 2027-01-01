"""One try at a change: a model with a few good tools, and code that looks after everything that isn't judgment."""
import json
import re
import time

from sema_trial import checks

from . import app, glossary, model as M, saved
from .repo import Project

SYSTEM = """You are Sema. You change Emilio's Android app for him, alone, on his phone. He writes one short request in everyday words and can't answer questions now.

The app is written in Kotlin with Jetpack Compose. You work with tools:
- Grep, Outline and Read to find and understand the code. Read the whole function before you change it.
- Edit and Write to change it. Imports are added for you. Every edit is checked, and you see the lines as they are afterwards.
- Check compiles the app and runs its tests. Then it presses every button and drags every thing in the app before and after your change, and tells you what is different now.
- UseApp opens the real app and does steps with a finger, so you can see if the change works. It tells you what is on the screen and what the app saved on the phone.
- Finish when the change works.

How to work:
1. Picture what he would see and tap when the request is done. That is the goal. Something he can use must be there. A new button sits on the thing it changes, and its label says what the next tap does, so the label changes when the state does.
2. Find where that happens now, and how the app already does something similar. Follow the way this app does it, for state, for saving and for looks.
3. Make the whole change, in small edits. Never retype a whole function: old_string is one to five lines. To add something, take only the one line before it as old_string, and give that same line and then the new lines as new_string. Leave everything he didn't ask about as it is.
4. Check, and read what is different now: is it what he asked for, all of it? Use the app for what Check can't show, on the folded and on the unfolded screen when it matters, and after a reopen when something should be remembered.
5. If what you see is not what he asked for, fix it."""

ASK = """His request:
{request}

{spec}{map}
{notes}
Start now."""

NOTE = """Answer as JSON.
"places": every piece of code you need for this change, the most important first. "where" is the names of functions, or line numbers like 120-180.
"learned": how it works now, in a few short rows.
"decided": what he will see and tap when it is done. One simple choice that fits this app. No "or", no "maybe". For something that can be on or off, name both taps: where he taps to get there, and where he taps to get back.
"plan": the edits, one row each: file, function, and what exactly gets added or changed there. Only what "decided" needs."""

NOTE_SCHEMA = {"type": "object", "additionalProperties": False, "required": ["places", "learned", "decided", "plan"], "properties": {
    "places": {"type": "array", "minItems": 1, "maxItems": 8, "items": {"type": "object", "additionalProperties": False, "required": ["file", "where"], "properties": {
        "file": {"type": "string", "maxLength": 90}, "where": {"type": "string", "maxLength": 120}}}},
    "learned": {"type": "array", "maxItems": 6, "items": {"type": "string", "maxLength": 220}},
    "decided": {"type": "string", "minLength": 20, "maxLength": 450},
    "plan": {"type": "array", "minItems": 1, "maxItems": 8, "items": {"type": "object", "additionalProperties": False, "required": ["edit", "done"], "properties": {
        "edit": {"type": "string", "minLength": 15, "maxLength": 350}, "done": {"type": "boolean"}}}}}}


ACT = """You have looked enough. Don't use a tool now. Write down your next edit, and code makes it for you: the one that brings the change forward most, small enough to be sure of.
goal = what this edit changes for him, one sentence. file_path = the file. old_string = the exact lines to replace, as few as possible, as they are in the file, without line numbers. new_string = the new lines, whole. To add something, old_string is only the one line before it, and new_string is that same line and then the new lines.
Only if every part of the change is already in the code, leave the last three empty: then the app gets checked."""
FIXED = r"\.(requiredW|requiredH|requiredS|w|h|s)(idth|eight|ize)\("
ACT_SCHEMA = {"type": "object", "additionalProperties": False, "required": ["goal", "file_path", "old_string", "new_string"], "properties": {
    "goal": {"type": "string", "maxLength": 300}, "file_path": {"type": "string", "maxLength": 120},
    "old_string": {"type": "string", "maxLength": 1500}, "new_string": {"type": "string", "maxLength": 4000}}}


def note_text(d, changed=True):
    if not isinstance(d, dict) or not d.get("plan"):
        return ""
    return ("PLACES\n" + "\n".join(f"{p['file']}: {p['where']}" for p in d.get("places") or []) + "\nLEARNED\n" + "\n".join("- " + str(x) for x in d.get("learned") or [])
            + f"\nDECIDED\n{d.get('decided', '')}\nPLAN\n" + "\n".join(f"{n}. {'(done) ' if p.get('done') and changed else ''}{p['edit']}" for n, p in enumerate(d["plan"], 1)))


TOOLS = [
    ("Grep", "Search all source files. Shows each line that matches, with its file, line number and the function it is in.",
     {"pattern": ("string", "a regular expression, not case sensitive"), "path": ("string", "only in this file or folder")}, ["pattern"]),
    ("Outline", "Lists everything declared in one file, with line numbers and what it is for.", {"file_path": ("string", "the file")}, ["file_path"]),
    ("Read", "Reads lines of a file, 200 at a time. Give a name instead of lines to read one whole function or class.",
     {"file_path": ("string", "the file"), "name": ("string", "a function or class in the file"), "offset": ("integer", "first line"), "limit": ("integer", "how many lines")}, ["file_path"]),
    ("Edit", "Replaces text in a file. old_string must be the exact lines as they are in the file, and fit only one place.",
     {"file_path": ("string", "the file"), "old_string": ("string", "the lines to replace"), "new_string": ("string", "the new lines"), "replace_all": ("boolean", "replace every place")},
     ["file_path", "old_string", "new_string"]),
    ("Write", "Creates a new file.", {"file_path": ("string", "the file"), "content": ("string", "all of its text")}, ["file_path", "content"]),
    ("Check", "Compiles the app and runs the tests that were already there. Then it presses every button and drags every thing in the app before and after your change, and tells what is different now.", {}, []),
    ("Finish", "Say that the change is done and seen working.", {"summary": ("string", "what he can do now, in one or two sentences")}, ["summary"]),
]
USE_APP = {"type": "function", "function": {
    "name": "UseApp",
    "description": "Does steps in the real app, one after the other, and shows what each one changed. The app opens on a sample board. The next use goes on where the last one stopped. "
                   "Name a button by its words, or a thing on the board by its id or text, as target; or give x and y. It also tells you what was different before the change.",
    "parameters": {"type": "object", "required": ["steps"], "properties": {"fresh": {"type": "boolean", "description": "true starts over with a new sample board"}, "steps": {"type": "array", "items": {"type": "object", "required": ["do"], "properties": {
        "do": {"type": "string", "enum": ["tap", "double_tap", "long_press", "drag", "type", "scroll", "back", "reopen", "fold", "unfold", "wait"],
               "description": "reopen closes the app and opens it again, on the list of boards. fold and unfold change the phone's screen."},
        "target": {"type": "string", "description": "words on the button, field or thing"},
        "x": {"type": "number"}, "y": {"type": "number"},
        "dx": {"type": "number", "description": "drag: how far to the right"}, "dy": {"type": "number", "description": "drag: how far down"},
        "text": {"type": "string", "description": "type: the text"}, "direction": {"type": "string", "enum": ["up", "down", "left", "right"]},
        "from": {"type": "string", "enum": ["middle", "left", "right", "top", "bottom", "top left", "top right", "bottom left", "bottom right"], "description": "drag or tap: which edge or corner of the target. Handles of a picked thing sit there"}}}}}}}}


PAST = {"type": "function", "function": {
    "name": "Past",
    "description": "How this app was changed before, from its own history. Give words to search, like 'remember setting' or 'hide button', then an id from the list to see that change. "
                   "Good for finding how this app saves, draws or names things.",
    "parameters": {"type": "object", "properties": {"words": {"type": "string"}, "id": {"type": "string"}}}}}


def tools(with_app=True, past=False):
    out = [{"type": "function", "function": {"name": n, "description": d, "parameters": {
        "type": "object", "required": req, "properties": {k: {"type": t, "description": w} for k, (t, w) in props.items()}}}} for n, d, props, req in TOOLS]
    return out[:-1] + ([PAST] if past else []) + ([USE_APP] if with_app else []) + out[-1:]


class Try:
    def __init__(self, task, ws, llm, log, spec="", notes="", limit=26_000, max_turns=90, tests=None, reviewer=None, past=None, old=None, brief=("", "")):
        self.task, self.ws, self.llm, self.log, self.spec, self.notes = task, ws, llm, log, spec, notes
        self.brief = brief  # where the thing he means is in the app, and the code there. The code only until the first restart
        self.limit, self.max_turns, self.tests, self.reviewer = limit, max_turns, tests, reviewer
        self.repo, self.past = Project(ws), past
        self.checked = None      # (text of the change, passed, report)
        self.good = None         # the last files that compiled and passed
        self.used_app = None     # (text of the change, what was seen)
        self.refused = self.same_said = 0
        self.pinned, self.named, self.edited, self.again = False, [], False, 0
        self.no_fill = 0         # how often an edit that stretches something over the screen is still refused
        self.reads, self.toured, self.idle, self.trouble, self.effort, self.built, self.extra, self._facts, self.loose = [], None, 0, False, None, None, "", None, None
        self.phone = app.Phone(ws.work, old)
        self.stats = {"edits": 0, "refused_edits": 0, "checks": 0, "broken_builds": 0, "app": 0, "restarts": 0, "reviews": []}

    # ---- the conversation ----

    def start(self, extra=""):
        return [{"role": "system", "content": SYSTEM},
                {"role": "user", "content": ASK.format(request=self.task["request"], spec=self.spec, map=self.repo.map(), notes=self.facts() + self.brief[0] + ("" if self.stats["restarts"] else self.brief[1]) + self.notes) + extra}]

    def facts(self):
        if self._facts is None:
            self._facts = "\n" + glossary.words(self.task["request"]) + "\n" + glossary.saving(self.repo, self.task["request"]) + glossary.icons(self.repo)
        return self._facts

    def run(self):
        """Works until the model finishes, gives up or runs out of time. Returns why it ended."""
        messages, quiet, last, base = self.start(self.extra), 0, [], 0
        ts = tools(past=bool(self.past))
        self.effort = "low"  # it stands at the very top of the prompt: changing it halfway means rereading everything
        for turn in range(self.max_turns):
            try:
                # Once the plan is written down, following it needs little thought. A failed check needs more again.
                calm = self.stats["restarts"] > 0 and not self.trouble
                r = self.act(messages, ts) if self.brooding() else None
                r = r or self.llm.chat(messages, tools=ts, max_tokens=3000, think=900 if calm else 1500, effort=self.effort)
            except M.TooLong:
                messages, base = self.restart(messages), 0
                continue
            calls = r["tool_calls"]
            said = {"role": "assistant", "content": r["content"]}
            if r["thoughts"]:
                said["reasoning_content"] = r["thoughts"]
            if calls:
                said["tool_calls"] = calls
            messages.append(said)
            if not calls:
                quiet += 1
                if quiet >= 4:
                    return "stopped using its tools"
                cut = "Your reply was cut off because it was too long. Take a smaller step. " if r["finish"] == "length" else ""
                messages.append({"role": "user", "content": cut + "Go on with a tool. If the change is done and you saw it work in the app, use Finish."})
                continue
            quiet = 0
            for c in calls:
                name, args = c["function"]["name"], c["function"]["arguments"]
                try:
                    args = json.loads(args) if isinstance(args, str) else (args or {})
                except json.JSONDecodeError:
                    args = None
                key = (name, json.dumps(args, sort_keys=True), self.change() if name in ("Check", "UseApp") else "")
                last = (last + [key])[-6:]
                if args is None:
                    told = "Those arguments could not be read. Send the call again."
                elif last.count(key) >= 3 and name != "Finish":
                    told = "You already did exactly this and got the same answer. Do something different: what do you know now, and what is the next step?"
                else:
                    told = self.do(name, args)
                if told is True:
                    return "finished"
                told += self.nudge(name)
                messages.append({"role": "tool", "tool_call_id": c.get("id", ""), "content": told})
                self.log.append({"tool": name, "args": args, "told": told[:6000]})
            base = base or r["used"]
            # After a restart the code it needs is already there, so there has to be room left to work.
            # And once it has looked around enough, it has to make a plan: writing it down is what gets it going.
            if r["used"] > max(self.limit, base + 7000) or (self.idle >= (5 if self.brief[0] else 8) and not self.stats["restarts"] and not self.change()):
                base = 0
                messages = self.restart(messages)
        return "used all its turns"

    def brooding(self):
        """It has a plan or a change to repair, and has only been looking for a while."""
        there = bool(self.brief[1]) and not self.stats["restarts"]  # it started at the right place, with the code in front of it
        enough = (2 if there else 4) if not self.change() else 1 if self.pinned else 3
        return (self.change() or self.stats["restarts"] or there) and self.idle >= enough and (self.idle - enough) % 3 == 0

    def act(self, messages, ts):
        """A small model would rather read once more than decide. So now and then the only thing it can answer with is an edit."""
        self.stats["acts"] = self.stats.get("acts", 0) + 1
        try:
            r = self.llm.chat(messages + [{"role": "user", "content": ACT}], tools=ts, choice="none", schema=ACT_SCHEMA, max_tokens=2500, think=500, role="act", effort=self.effort)
        except RuntimeError:
            return None
        d = M.load(r["content"])
        look = isinstance(d, dict) and not d.get("old_string") and not d.get("new_string")
        if not isinstance(d, dict) or not (look or (d.get("file_path") and d.get("old_string"))) or (look and not self.change()):
            self.idle += 1  # nothing to use, go on the normal way
            return None
        name, args = ("Check", {}) if look else ("Edit", {k: d[k] for k in ("file_path", "old_string", "new_string")})
        return {**r, "content": d.get("goal") or "", "tool_calls": [{"id": f"act{self.stats['acts']}", "type": "function", "function": {"name": name, "arguments": json.dumps(args)}}]}

    def nudge(self, name):
        """Small models like to keep reading. After a while without an edit, code says so."""
        if name in ("Check", "Finish"):
            self.trouble = True  # there is something to work out now
        if name in ("Edit", "Write", "Check", "UseApp", "Finish"):
            self.pinned = self.pinned and name in ("Check", "Finish")
            self.idle = 0
            rest = [b for b in self.stretched(r"fillMax|" + FIXED) if b.split(": ", 1)[1] in self.named] if self.named and name == "Edit" else []
            if rest and self.again < 5:
                self.again += 1
                self.pinned, self.idle = True, 1  # the next answer is an edit again
                return "\n\n(Still there from what the check named: " + "; ".join(rest) + ". Change that now too.)"
            done = name == "Edit" and self.edited and self.named and not rest
            if name == "Edit":
                self.named = rest
            if done:  # everything the check named is changed, so code looks again by itself
                self.trouble = True
                return "\n\n(Everything the check named is changed, so the app was checked again.)\n" + self.do("Check", {})
            return ""
        self.idle += 1
        if self.change() and (not self.built or self.built[0] != self.change()):
            return "\n\n(" + self.builds() + ")"
        if self.change() and self.idle >= 2 and not self.pinned and self.built[1] == "" and self.phone.old and not (self.checked and self.checked[0] == self.change()):
            # It compiles, nothing is loose, and it reads on: what the app does now says more than any reading.
            told = self.do("Check", {})
            self.idle, self.trouble = 0, True
            return "\n\n(Your change compiles, so the app was checked and tried right away:)\n" + told
        enough = 14 if not self.stats["restarts"] else 6
        if self.change() and self.idle >= 5 and self.idle % 3 == 2:
            return "\n\n(You don't have to read your own change again. If a part is missing, make that edit now. If it's all there, use Check: it builds the app, tries it and tells you what is wrong.)"
        if self.idle >= enough and (self.idle - enough) % 4 == 0:
            return f"\n\n(That was look number {self.idle} without an edit. If you know enough for one part of the change, make that edit now. You can look at more later.)"
        return ""

    def restart(self, messages):
        """The conversation got too long for the phone's memory. The model says which code matters and what comes next; then it
        starts over with exactly that code in front of it, so nothing has to be read twice."""
        self.stats["restarts"] += 1
        self.idle = 0
        note = ""
        ask = "Pause. Everything above will be cleared to make room. Don't use a tool now. Write a note to yourself. " + NOTE
        try:
            r = self.llm.chat(messages + [{"role": "user", "content": ask}], tools=tools(past=bool(self.past)), choice="none", schema=NOTE_SCHEMA, max_tokens=1300, think=600 if self.change() else 1500, temperature=0.4, role="note", effort=self.effort)
            note = note_text(M.load(r["content"]), bool(self.change()))
        except (M.TooLong, RuntimeError):
            pass
        if len(note) < 40:
            try:
                r = self.llm.chat(messages[:2] + [{"role": "user", "content": "This is what you did so far:\n" + self.story(messages[2:]) + "\n\nWrite a note to yourself. " + NOTE}],
                                  max_tokens=1300, think=0, schema=NOTE_SCHEMA, temperature=0.3, role="note")
                note = note_text(M.load(r["content"]))
            except (M.TooLong, RuntimeError):
                pass
        note = note[:4500]
        diff = self.change()
        extra = "\n\nYou already worked on this.\nYour note:\n" + (note or "(none)")
        extra += f"\n\nYour change so far:\n{diff[:9000]}\n\nThese edits are saved, don't read them again. Make the next one of your plan. If nothing is left, use Check." if diff else "\n\nNothing is changed yet. You have read enough to begin: start with the first edit of your plan."
        if diff and not (self.checked and self.checked[0] == diff):
            extra += "\n\n" + (self.builds() if not self.built or self.built[0] != diff else ("It does not compile yet:\n" + self.built[1] if self.built[1] else "It compiles."))
        code = self.shown(note)
        if code:
            extra += "\n\nThe code you need, as it is now. Don't read it again:\n" + code
        if self.checked and self.checked[0] == diff:
            extra += f"\n\nThe last check said: {self.checked[2][:1200]}"
        return self.start(extra)

    def stretched(self, what=r"fillMax"):
        """The new lines that say how big something is, by default those that make it as big as the screen."""
        out, path, n = [], "", 0
        for l in self.change().split("\n"):
            if l.startswith("+++ "):
                path = l[4:].strip().removeprefix("b/")
            elif l.startswith("@@"):
                n = int(re.search(r"\+(\d+)", l).group(1)) - 1
            elif not l.startswith("-"):
                n += 1
                if l.startswith("+") and re.search(what, l) and not l.startswith("+import"):
                    out.append(f"{path}, line {n}: {l[1:].strip()}")
        return out[:6]

    def changed_code(self):
        """The places of the change so far, as they are now, for whoever goes on with it."""
        rows, path = [], ""
        for l in self.change().split("\n"):
            if l.startswith("+++ "):
                path = l[4:].strip().removeprefix("b/")
            m = re.match(r"@@ -\S+ \+(\d+)(?:,(\d+))? @@", l)
            if m and path:
                rows.append(f"{path}: {m.group(1)}-{int(m.group(1)) + int(m.group(2) or 1)}")
        code = self.shown("\n".join(rows)) if rows else ""
        return "\n\nThe places you changed, as they are now. Don't read them again:\n" + code if code else ""

    def shown(self, note, size=17_000):
        """The text of every place the note names. Without any, the last places that were read."""
        places = []
        for row in note.split("\n"):
            for f in re.findall(r"[\w/.\-]+\.kts?\b", row):
                p = self.repo.find_path(f)
                if not p:
                    continue
                rest = row.split(f, 1)[1]
                names = {d["name"]: d for d in self.repo.decls(p)} if p.endswith(".kt") else {}
                got = [(p, names[w]["start"], names[w]["end"]) for w in dict.fromkeys(re.findall(r"\w+", rest)) if w in names and names[w]["kind"] in ("fun", "class", "object", "interface")]
                small = [g for g in got if g[2] - g[1] <= 130]
                lines_ = [(p, max(1, int(x) - 8), int(y or int(x) + 30) + 8) for x, y in re.findall(r"(\d+)(?:\s*(?:-|–|to)\s*(\d+))?", rest) if int(x) > 0]
                got = lines_ or small or got[:1]
                places += got
        if not places:
            places = self.reads[-4:]
        elif len(places) < 4:
            # A change to one function nearly always touches the place that calls it.
            for p, a, b in list(places):
                for d in self.repo.decls(p) if p.endswith(".kt") else []:
                    if d["kind"] == "fun" and a <= d["line"] <= b:
                        for f in self.repo.kotlin(True):
                            places += [(f, max(1, n - 8), n + 10) for n, l in enumerate(self.ws.read(f).split("\n"), 1)
                                       if re.search(r"(?<!fun )\b" + d["name"] + r"\(", l) and not (f == p and a <= n <= b)][:2]
        joined = []  # places that touch each other are shown as one
        for p, a, b in places[:14]:
            for k, (q, x, y) in enumerate(joined):
                if q == p and a <= y + 6 and b >= x - 6 and max(b, y) - min(a, x) <= 130:
                    joined[k] = (p, min(a, x), max(b, y))
                    break
            else:
                joined.append((p, a, b))
        out, done, room = [], {}, size
        for p, a, b in joined:
            lines = self.ws.read(p).split("\n")
            cut = b - a > 130
            b = min(len(lines), a + 90 if cut else b)
            if any(x <= a and b <= y for x, y in done.get(p, [])):
                continue
            text = "\n".join(f"{n:>5}\t{lines[n - 1]}" for n in range(max(1, a), b + 1))
            if len(text) > room:
                continue
            room -= len(text)
            done.setdefault(p, []).append((a, b))
            out.append(f"{p}, lines {a} to {b}" + (" (it goes on)" if cut else "") + f"\n{text}")
        return "\n\n".join(out)

    @staticmethod
    def story(messages, size=9000):
        rows = []
        for m in messages:
            if m["role"] == "assistant":
                if m.get("content"):
                    rows.append("You said: " + m["content"][:300])
                for c in m.get("tool_calls") or []:
                    rows.append(f"You used {c['function']['name']}: {str(c['function']['arguments'])[:300]}")
            elif m["role"] == "tool":
                rows.append("  -> " + m["content"][:260].replace("\n", " / "))
        text = "\n".join(rows)
        return text[-size:]

    # ---- the tools ----

    def change(self):
        return self.ws.diff()

    def do(self, name, a):
        try:
            return getattr(self, "t_" + name.lower())(**{k: v for k, v in a.items()})
        except AttributeError:
            return f"There is no tool called {name}."
        except TypeError as e:
            return f"{name} was called with the wrong arguments: {e}"

    def _path(self, file_path):
        p = self.repo.find_path(file_path)
        return p, None if p else f"There is no file {file_path}. Use Grep to find the right one."

    def t_grep(self, pattern, path="", **_):
        if re.fullmatch(r"\^?\s*import\b[^|]*", str(pattern)):
            return "You don't need the imports: code adds the ones your edits need, and an error about a name is never about a missing import."
        try:
            rx = re.compile(pattern, re.I)
        except re.error:
            rx = re.compile(re.escape(pattern), re.I)
        where = path.strip().strip("/") if path else ""
        hits, total = [], 0
        for f in self.ws.files():
            if where and where not in f:
                continue
            if not where and ("/src/test" in f or f.startswith(("gradle", "licenses"))):
                continue
            for n, line in enumerate(self.ws.read(f).split("\n"), 1):
                if rx.search(line) and not line.startswith("import "):
                    total += 1
                    if len(hits) < 40:
                        inside = self.repo.around(f, n) if f.endswith(".kt") else ""
                        hits.append(f"{f.replace(self.repo.base(), '')}:{n}: {line.strip()[:150]}" + (f"   (in {inside})" if inside else ""))
        if not hits:
            return f"Nothing matches {pattern}." + (" Try it without a path." if where else " Try a shorter or different word.")
        return "\n".join(hits) + (f"\n... and {total - 40} more" if total > 40 else "")

    def t_past(self, words="", id="", **_):
        if not self.past:
            return "There is no tool called Past."
        return self.past.show(id, words) if id else self.past.find(words)

    def t_outline(self, file_path="", path="", **_):
        p, wrong = self._path(file_path or path)
        return wrong or f"{p}\n{self.repo.outline(p)}"[:9000]

    def t_read(self, file_path="", name="", offset=None, limit=None, path="", **_):
        p, wrong = self._path(file_path or path)
        if wrong:
            return wrong
        lines = self.ws.read(p).split("\n")
        a, b = int(offset or 1), None
        if name:
            fits = [d for d in self.repo.decls(p) if d["name"] == str(name).strip("`() ")]
            if not fits:
                return f"{p} declares nothing called {name}. Use Outline to see what is there."
            a, b = fits[0]["start"], fits[0]["end"]
            if offset:
                a = max(a, int(offset))
        if a > len(lines):
            return f"{p} has only {len(lines)} lines."
        # The list of imports says nothing and costs a lot of reading, so it is one line here.
        where = [i for i, l in enumerate(lines, 1) if l.startswith("import ")]
        first, last = (where[0], where[-1]) if len(where) > 5 else (0, -1)
        end, most = b or len(lines), min(int(limit or 200), 250)
        out, n, told = [], max(1, a), 0
        while n <= min(end, len(lines)) and told < most:
            if first <= n <= last:
                out.append(f"{n:>5}\t(only imports up to line {last}. You never need to see or change them, code adds what your edits use)")
                n = last
            else:
                out.append(f"{n:>5}\t{lines[n - 1]}")
            n, told = n + 1, told + 1
        b, out = n - 1, "\n".join(out)
        self.reads.append((p, a, b))
        return f"{p}, lines {a} to {b} of {len(lines)}\n{out}"

    def t_edit(self, file_path="", old_string="", new_string="", replace_all=False, path="", **_):
        p, wrong = self._path(file_path or path)
        if wrong:
            return wrong
        if self.ws.clean(p) is None or p in getattr(self.ws, "locked", ()):
            return f"{p} can't be changed."
        if self.no_fill and str(new_string).count("fillMax") > str(old_string).count("fillMax"):
            self.no_fill -= 1
            self.edited = False
            return ("Not saved: fillMax... would stretch this over the whole screen, which hides his board. "
                    "Send the edit again and leave the size out, with nothing in its place: then the part is as big as what is in it.")
        ok, told = self.repo.edit(p, old_string, new_string, bool(replace_all))
        self.stats["edits" if ok else "refused_edits"] += 1
        self.edited = ok
        return told

    def put(self, path, edits):
        """Like t_edit, but by line numbers and several at once. Returns (saved, what to tell the model)."""
        rows = self.ws.read(path).split("\n")
        if self.no_fill and any(new.count("fillMax") > "\n".join(rows[a - 1:b]).count("fillMax") for a, b, new in edits):
            self.no_fill -= 1
            return False, ("Not saved: fillMax... would stretch this over the whole screen, which hides his board. "
                           "Send the edit again and leave the size out, with nothing in its place: then the part is as big as what is in it.")
        ok, told = self.repo.put(path, edits)
        self.stats["edits" if ok else "refused_edits"] += 1
        return ok, told

    def t_write(self, file_path="", content="", path="", **_):
        p = self.repo.find_path(file_path or path) or self.ws.clean(file_path or path)
        if p is None or p in getattr(self.ws, "locked", ()):
            return f"{file_path} can't be written."
        if p.endswith(".kt") and not p.startswith("app/"):
            p = self.repo.base() + p.lstrip("/")
        ok, told = self.repo.write(p, content)
        self.stats["edits" if ok else "refused_edits"] += 1
        return told

    def _now(self):
        return saved.code_of(self.ws.work) if saved.os.environ.get("NIGHT_SAVED") else None

    def builds(self):
        """Only compiles, about 20 seconds. Code does it by itself when the model looks around after an edit."""
        gradlew = self.ws.work / "gradlew"
        if not gradlew.is_file():
            self.built = (self.change(), "")
            return "Saved."
        errors = ""
        for _ in range(3):
            code, out, err = saved.once("build", self._now(), lambda: checks._run([str(gradlew), "-p", str(self.ws.work), ":app:compileDebugKotlin", "--console=plain", *checks.SMALL_GRADLE], 600, env=checks._android_env()))
            errors = "" if code == 0 else self.repo.explain(checks._shorten_gradle_error(out + "\n" + err, self.ws.work))
            if not errors or not self.repo.fix_imports(errors):
                break
        self.built = (self.change(), errors)
        self.log.append({"tool": "builds", "args": {}, "told": errors or "compiles"})
        loose = "" if errors else "; ".join(self.repo.loose_ends(self.change())[:5])
        self.pinned = bool(errors or loose)  # the lines are named, so the next answer is an edit
        if errors:
            return "Your change so far does not compile yet. What is still missing or wrong:\n" + errors
        return f"Your change so far compiles, but it is not finished: {loose}." if loose else "Your change so far compiles. Make the next edit of your plan, or use Check if nothing is left."

    def check(self):
        """Compiles and runs the old tests, once for each version. Missing imports are added first. Returns (passed, report)."""
        now = self.change()
        if self.checked and self.checked[0] == now:
            return self.checked[1], self.checked[2]
        self.stats["checks"] += 1
        passed, report = saved.once("check", self._now(), lambda: checks.visible(self.task, self.ws.work))
        for _ in range(2):
            added = self.repo.fix_imports(str(report)) if not passed else []
            if not added:
                break
            passed, report = saved.once("check", self._now(), lambda: checks.visible(self.task, self.ws.work))
            report = "Imports added for you: " + ", ".join(sorted(set(added))) + "\n" + str(report)
        report = str(report)
        if "It does not compile" in report:
            self.stats["broken_builds"] += 1
            report = self.repo.explain(report)
        self.checked = (self.change(), passed, report)
        if passed:
            self.good = self.ws.snapshot()
        return passed, report

    def t_check(self, **_):
        passed, report = self.check()
        loose = self.repo.loose_ends(self.change()) if passed else []
        self.pinned = not passed or bool(loose)  # code can name the very lines: then one look is enough
        if loose:
            report += "\n\nNot finished: " + "; ".join(loose[:5]) + "."
            if loose != self.loose:  # trying the app takes minutes, so the first time this is enough
                self.loose = loose
                return report
        if passed and self.phone.old and self.change():
            told, n = self.tour()
            told = re.sub(r'\+ \[(\w+)\] ("[^"]*")', r'then there is a \1 \2 that was not there before', told)
            report += "\n\nWhat he would notice:\n" + told
            report += self.hints(told, n)
        return report

    def hints(self, told, n):
        """What code can say about the reason when the app does something odd: the very lines, and what to do with them."""
        report = ""
        big = self.stretched() if re.search(r"[Ss]omething new.* lies over", told) else []
        if big:
            self.again, self.pinned, self.named = 0, True, [b.split(": ", 1)[1] for b in big]
            self.no_fill = 3
            report += "\nThe likely reason, in your own new lines:\n" + "\n".join(big) + "\nfillMax... stretches a part as far as it can, here over the whole screen. Take it out, or give the part a width and height of its own. Make that edit first."
        tight = self.stretched(FIXED) if not big and "don't fit in their place" in told else []
        if tight:
            self.again, self.pinned, self.named = 0, True, [b.split(": ", 1)[1] for b in tight]
            self.no_fill = 3
            report += "\nThe likely reason, in your own new lines:\n" + "\n".join(tight) + "\nA fixed width or height leaves too little room for the words, their icon and the padding. Delete those .width and .height pieces and put nothing in their place: without them a part is as big as what is in it. (Not fillMax..., that stretches it over the whole screen.) Make that edit first."
        grows = [l for l in self.stretched(r"\*=|\*\s*(?:\w+\.)?(?:w|h|width|height|size)\b|\b(?:w|h|width|height|size)\s*\*|/\s*(?:\w+\.)?(?:w|h|width|height|size)\b") if not re.match(r"[*/]", l.split(": ", 1)[1])] if not big and not tight and ", far too much" in told else []
        if grows:
            self.pinned = True
            report += "\nThe likely reason, in your own new lines:\n" + "\n".join(grows) + "\nThis works out the new size from the size it already has, so it grows again at every small move of the finger. Take the size straight from where the finger is, for each side on its own, with limits that are sizes too. Often the lines right above already work that size out: then use it as it is. Make that edit first."
        if not n:
            report += "\nSo nothing on the screen leads to what you made. If it needs a button or a tap to start, that is missing: it has to be there on the screen as he sees it when he opens the app."
        return report

    def tour(self):
        """Plain code tries everything in the app before and after the change. The answer is kept until the code changes."""
        now = self.change()
        if not self.toured or self.toured[0] != now:
            from . import tester
            self.toured = (now, tester.look_around(self.ws.work, self.phone.old, self.log))
        return self.toured[1]

    def t_useapp(self, steps=None, fresh=False, **_):
        self.stats["app"] += 1
        steps = clean_steps(steps)
        for _ in range(3):
            told, wrong = self.phone.use(steps, self.change(), str(fresh).lower() == "true")
            if not wrong:
                break
            if not self.repo.fix_imports(wrong):
                return self.repo.explain(wrong)
        if wrong:
            return self.repo.explain(wrong)
        if steps:
            self.used_app = (self.change(), told)
        return told

    def t_finish(self, summary="", **_):
        """The model says it is done. Code decides if that can be true."""
        now = self.change()
        if not now:
            return "Nothing is changed yet, so it can't be done."
        passed, report = self.check()
        if not passed:
            return "Not done yet.\n" + report
        if (not self.used_app or self.used_app[0] != now) and not (self.phone.old and self.tour()[1]):
            if self.refused < 4:
                self.refused += 1
                return "Not done yet: you haven't used the app since your last change. Use UseApp to do what he asked for, step by step, and look at what it shows."
        if self.phone.old and self.phone.differs is not True and self.tour()[1] == 0 and self.same_said < 2:
            self.same_said += 1
            return ("Not done yet: in everything you did, the app behaves exactly as it did before your change. Do the steps where he would notice the difference. "
                    "If there is none, the change doesn't work yet.")
        if self.reviewer and len(self.stats["reviews"]) < 3:
            missing = self.reviewer(self, summary)
            self.stats["reviews"].append(missing)
            if missing:
                return "Not done yet. Someone else looked at your change and at what the app showed:\n" + missing + "\nFix it and use the app again. If they are wrong, show it by using the app, then use Finish again."
        self.summary = summary
        return True


def clean_steps(steps):
    if isinstance(steps, str):
        steps = M.load(steps) or []
    if isinstance(steps, dict):
        steps = [steps]
    return [s for s in (steps or []) if isinstance(s, dict) and s.get("do")][:20]


def keep_best(t):
    """Leaves the try with files that at least compile and pass the old tests."""
    passed, _ = t.check() if t.change() else (True, "")
    if not passed and t.good is not None:
        t.ws.restore(t.good)
        return "went back to the last version that worked"
    return "" if passed else "does not work"
