"""Whole changes, several of them, each tried at once in the app.

With the map a model starts at the right place, with the code in front of it. So it doesn't have to look around: it writes the whole
change in one go. Code puts it in, builds it, and does only the touch he talks about, in the old app and in the new one: half a minute
instead of five. The checker judges what it does. What goes wrong goes back to the model, twice at most. Then a fresh version, with
other dice."""
import difflib
import re

from . import coder, model as M, tester, tour

SYSTEM = """You are Sema. You change Emilio's Android app for him, alone, on his phone. It is written in Kotlin with Jetpack Compose. He writes one short request in everyday words and can't answer questions now.
You get the place in the app he talks about and the code that runs there. You write the whole change as edits. Code puts them in, builds the app and tries it.

- Picture what he does and what he should see then. The simple, usual meaning of his words. Everything he didn't ask about stays as it is.
- Do it the way this app does such things: its colors, its shapes, its way to keep a setting.
- Small edits, only the lines that really change. An edit replaces the lines from first_line to last_line, both included, with new_string. first_text and last_text are those two lines as they stand in the code, so that code can check the numbers. For one line they are the same.
- To add something, take only the one line before it, and give that same line and then the new lines as new_string. To put something around a piece of code, make two small edits, one before it and one after it. Never repeat lines that come after last_line.
- If he needs something to tap, it has to be there on the screen, with a label that says what the tap does. What goes away needs a way back.
- Imports are added for you, never write any."""

ASK = """His request:
{request}

{facts}{where}
Write the whole change now, as JSON:
"sees": what he does and what he sees then, when it is done. One or two sentences.
"look": only if you can't write it without seeing more code: up to three names of functions or classes. Else an empty list.
"edits": every edit the change needs: "file" as it is written above, "first_line", "first_text", "last_line", "last_text", "new_string". The texts are how those two lines start, up to the first quote mark in them. The numbers are the ones above, also after an earlier edit. Empty only if you asked to look at something first."""

# How a line starts, up to its first quote mark: no line break, nothing to escape. Longer texts were cut off in the middle and copied like that
# into the new code, and with escaped quotes allowed the model could not find the end of it.
LINE = {"type": "string", "pattern": r'^[^"\\\n]{0,90}$'}

SCHEMA = {"type": "object", "additionalProperties": False, "required": ["sees", "look", "edits"], "properties": {
    "sees": {"type": "string", "minLength": 15, "maxLength": 400},
    "look": {"type": "array", "maxItems": 3, "items": {"type": "string", "maxLength": 60}},
    "edits": {"type": "array", "maxItems": 8, "items": {"type": "object", "additionalProperties": False, "required": ["file", "first_line", "first_text", "last_line", "last_text", "new_string"], "properties": {
        "file": {"type": "string", "maxLength": 120}, "first_line": {"type": "integer"}, "first_text": LINE, "last_line": {"type": "integer"}, "last_text": LINE, "new_string": {"type": "string", "maxLength": 4000}}}}}}

ODD = re.compile(r"far too much|The app crashed|FAILED|lies over|don't fit in their place|does NOT stay like that|nothing happens here any more|did exactly the same as before")


AGAIN = "Keep it short, with only the lines that are needed. An earlier answer said the same words over and over and could not be used."


def look_up(repo, names, limit=70):
    """The code of a few names, wherever they are."""
    out = []
    for name in names[:3]:
        name = re.sub(r"[^\w.]", "", name.split("(")[0]).split(".")[-1]
        hits = [(f, d) for f in repo.kotlin(True) for d in repo.decls(f) if d["name"] == name]
        hits.sort(key=lambda x: x[1]["kind"] not in ("fun", "class", "object", "interface"))
        for f, d in hits[:2]:
            rows = repo.ws.read(f).split("\n")
            end = min(d["end"], d["start"] + limit)
            out.append(f"{f}, lines {d['start']}-{end}:\n" + "\n".join(f"{n:5}\t{rows[n - 1]}" for n in range(d["start"], end + 1)))
        if not hits:
            out.append(f"The app has nothing called {name}.")
    return "\n".join(out)


def find_line(rows, n, text, first=1):
    """The number of the line that reads like text, the closest one to n, or None. Models are off by a few now and then."""
    want = re.sub(r"\s+", " ", re.sub(r"^\s*\d+>?\t", "", text)).strip()
    flat = [re.sub(r"\s+", " ", r).strip() for r in rows]
    if not want:
        return n if first <= n <= len(rows) and (not flat[n - 1] or flat[n - 1].startswith('"')) else None
    same = [i for i, r in enumerate(flat, 1) if r == want and i >= first] or [i for i, r in enumerate(flat, 1) if r.startswith(want) and i >= first and abs(i - n) <= 12] or [i for i, r in enumerate(flat, 1) if i >= first and len(want) > 12 and (want in r or len(r) > 12 and r in want)]
    if not same:
        near = [(difflib.SequenceMatcher(None, r, want).ratio(), -abs(i - n), i) for i, r in enumerate(flat, 1) if i >= first and r]
        best = max(near, default=(0, 0, 0))
        same = [best[2]] if best[0] > 0.85 else []
    return min(same, key=lambda i: abs(i - n), default=None)


def put_in(t, edits, log, within=None):
    """Makes the edits, those of one file all at once. Returns what was refused.
    within: {file: [(first line, last line)]}, when only those places are to be changed. What lies outside is left out."""
    refused, todo = [], []
    for i, e in enumerate(edits, 1):
        p, wrong = t._path(e.get("file", ""))
        if wrong or t.ws.clean(p) is None or p in getattr(t.ws, "locked", ()):
            refused.append(f"Edit {i} was not made. {wrong or p + ' can not be changed.'}")
            continue
        rows = t.ws.read(p).split("\n")
        first, last = ((e.get(k) or "").strip("\n").split("\n") for k in ("first_text", "last_text"))
        a = find_line(rows, e.get("first_line", 0), first[0])
        b = a and (a if e.get("last_line") == e.get("first_line") and len(last) == 1 else find_line(rows, e.get("last_line", 0) + len(last) - 1, last[-1], a))
        if within is not None and not any(lo <= (a or e.get("first_line", 0)) and (b or e.get("last_line", 0)) <= hi for lo, hi in within.get(p, [])):
            log.append({"tool": "left out", "args": e, "told": "This is not a place of this step."})
            continue
        if not a or not b:
            n, what = (e.get("first_line", 0), e.get("first_text", "")) if not a else (e.get("last_line", 0), e.get("last_text", ""))
            lo = max(1, min(n, len(rows)) - 6)
            refused.append(f"Edit {i} was not made. {p} has no line like {what.strip()!r} near line {n}. It reads there:\n" + "\n".join(f"{k:5}\t{r}" for k, r in enumerate(rows[lo - 1:lo + 12], lo)))
            continue
        todo.append((p, a, b, i, e))
    for p in dict.fromkeys(x[0] for x in todo):
        mine, last = [], 0
        for _, a, b, i, e in sorted((x for x in todo if x[0] == p), key=lambda x: x[1:4]):
            new = e.get("new_string", "")
            if a <= last and mine[-1][:2] == (a, b) and new.split("\n")[0].strip() == mine[-1][2].split("\n")[0].strip():
                mine[-1] = (a, b, mine[-1][2].rstrip("\n") + "\n" + "\n".join(new.split("\n")[1:]))  # twice something new after the same line
            elif a <= last:
                refused.append(f"Edit {i} was not made. It changes lines that another edit of yours changes too.")
            else:
                mine.append((a, b, new))
                last = b
        ok, told = t.put(p, mine)
        if not ok:
            refused.append(f"The edits in {p} were not made. {told}\nAn edit replaces only first_line to last_line. All lines below stay in the file: never write them again.")
        log.append({"tool": "Edit", "args": {"file_path": p, "edits": mine}, "told": told[:3000]})
    return refused


class Version:
    def __init__(self, n):
        self.n, self.files, self.told, self.odd, self.ok, self.sees, self.diff, self.rounds = n, None, "", True, False, "", "", 0
        self.yes, self.problems = False, []


def _try_out(t, old, ways, log, reads=False, quiet=()):
    """Builds the change and does the touches. Returns (ok, what to tell the model, what was seen)."""
    said = t.builds()
    if t.built[1]:
        return False, said, ""
    loose = [x for x in t.repo.loose_ends(t.change()) if not any(x in q for q in quiet)]
    if loose:
        return False, "It builds, but it is not finished: " + "; ".join(loose[:5]) + ".", ""
    if not ways:  # no way in the map comes there: that it builds is all that can be said here, the rest of the app is looked at later
        return True, "", ""
    try:
        r = tour.run(t.ws.work, old, only=ways)
    except ValueError as e:
        return False, "It does not build: " + str(e)[:1500], ""
    told = tour.words(r)
    log.append({"tool": "quick tour", "args": {"scripts": r.count, "differences": len(r.rows)}, "told": told})
    if reads and not r.rows:  # nothing that code can see: then whoever checks it reads the change
        return True, "", tester.SAME
    odd = ODD.search(told)
    return not odd and bool(r.rows), told + t.hints(told, len(r.rows)), told


def by_plan(task, ws, start, llms, checker_for, brief, ways, old, log, out, most=4, fixes=3, given=None, look=None):
    """Like write, but the bigger model plans, the faster one writes the steps, and the bigger one finds the reason when something is wrong."""
    from . import planned, planner
    versions, judge, lessons, memory, near = [], Judge(task, ws, old, log, checker_for), [], {}, planned.telling("".join(brief))
    out["versions"] = []
    for n in range(most):
        v = Version(n + 1)
        ws.restore(start)
        t = coder.Try(task, ws, None, log, brief=brief, old=old)
        job = given if given and not n else planner.make(t, task, brief, llms[-1](), lessons, memory=memory, look=look)  # given: a plan of an earlier run, to test what comes after it
        if job:
            v.sees = job["sees"]
            def enough():  # halfway a change that nobody can see is never enough
                v.ok, _, v.told = _try_out(t, old, ways, log) if ways else (False, "", "")
                if v.ok:
                    judge.closer(t, v)
                return v.yes

            quiet = []
            stuck, first, text = planned.carry_out(job, t, llms, log, skip=True, enough=enough)
            said = stuck
            if v.yes:
                v.rounds, v.files, v.diff, v.problems = 1, ws.snapshot(), ws.diff(), []
            for r in range(fixes + 1 if not stuck and not v.yes else 0):
                v.rounds = r + 1
                v.ok, said, v.told = _try_out(t, old, ways, log, bool(look), quiet)
                if v.ok:
                    said = judge.closer(t, v)
                v.files, v.diff = ws.snapshot(), ws.diff()
                lessons += [p for p in v.problems if p not in lessons]
                if v.yes or r == fixes or planned.mend(t, llms, job, text, first, said, log, near, quiet=quiet):
                    break
            if not v.yes and not v.problems:  # the next plan has to be another one
                lessons.append(f"This was tried: {' '.join(s['goal'] for s in job['steps'])[:500]} It ended with: {said[:500]}")
        versions.append(v)
        out["versions"].append({"n": v.n, "yes": v.yes, "ok": v.ok, "rounds": v.rounds, "sees": v.sees, "job": job, "told": v.told[:3000], "problems": v.problems, "diff": v.diff[:6000]})
        if v.yes:
            return v
    return closest(versions)


class Judge:
    """Looks at a version that builds and does something. The same thing told twice is judged once."""

    def __init__(self, task, ws, old, log, checker_for):
        self.task, self.ws, self.old, self.log, self.checker_for, self.judged = task, ws, old, log, checker_for, {}

    def __call__(self, told, diff=""):
        if (told, diff) not in self.judged:
            self.judged[(told, diff)] = tester.judge_each(self.task, told, self.checker_for(), diff=diff)
        return self.judged[(told, diff)]

    def closer(self, t, v):
        """What is wrong with it: the touch itself, the app's own tests, then everything else in the app. Sets v.yes and v.problems."""
        got = self(v.told, self.ws.diff())
        if got["works"]:
            passed, report = t.check()
            if not passed:
                return report
            told, n = tester.look_around(self.ws.work, self.old, self.log)
            if n:
                v.told, got = told, self(told, self.ws.diff())
        v.problems = got["problems"]
        if got["works"]:
            v.yes = True
            return ""
        return v.told + "\nSomeone looked at that and says it is not right yet:\n" + "\n".join("- " + p for p in v.problems)


def closest(versions):
    """None is right. Closest is one that does something in the app, best one that several came to on their own."""
    good = [v for v in versions if v.ok]
    return max(good, key=lambda v: sum(w.told == v.told for w in good), default=None) or next((v for v in versions if v.files), None)


def write(task, ws, start, llm_for, checker_for, brief, ways, old, log, out, most=5, fixes=2, facts=None):
    """Returns the best Version, with .yes when the checker said yes to it. out: a dict that keeps the count of things.
    Each version that does something is judged at once: what is wrong goes back while the change is fresh."""
    versions, judge, lessons = [], Judge(task, ws, old, log, checker_for), []
    out["versions"] = []

    for n in range(most):
        v, me = Version(n + 1), llm_for()
        ws.restore(start)
        t = coder.Try(task, ws, me, log, brief=brief, old=old)
        ask = ASK.format(request=task["request"], facts=t.facts(), where="".join(brief)) + (
            "\n\nEarlier versions were thrown away. Someone used them and said:\n" + "\n".join("- " + p for p in lessons[-5:]) + "\nThink of that before you write." if lessons else "")
        # Every answer is written from a clean page. With its own wrong answer in front of it, a small model writes the same thing again.
        seen, wrong, looked, cut, lost = "", "", 0, False, False
        while v.rounds <= fixes:
            r = me.chat([{"role": "system", "content": SYSTEM}, {"role": "user", "content": ask + seen + wrong}], schema=SCHEMA, max_tokens=3500, think=1500, role="draft", temperature=0.7, effort="low")
            d = M.load(r["content"])
            if not isinstance(d, dict):
                if lost:
                    break
                lost, wrong = True, wrong + "\n\n" + AGAIN
                continue
            if d.get("look") and not d.get("edits") and looked < 2:
                looked += 1
                seen += "\n\nYou asked to see this:\n" + look_up(t.repo, d["look"]) + "\nNow write the edits."
                continue
            v.sees = d.get("sees") or v.sees
            if not d.get("edits") and r["thoughts"] and not cut:
                # The time to think ran out before the edits: go on from the notes instead of starting over.
                cut, wrong = True, wrong + f"\n\nYou already thought about it, this far:\n{r['thoughts'][-2500:]}\n\nThat is enough thinking. Write the edits now."
                continue
            refused = put_in(t, d.get("edits") or [], log)
            v.rounds += 1
            if not t.change():
                wrong = "\n\nAn earlier answer could not be used:\n" + ("\n".join(refused) or "There was no edit in it, so nothing changed.")[:3000]
                continue
            v.ok, said, v.told = (False, "", "") if refused else _try_out(t, old, ways, log)
            if v.ok:
                said = judge.closer(t, v)
            v.files, v.diff = ws.snapshot(), ws.diff()
            if v.yes:
                break
            if v.ok:
                lessons += [p for p in v.problems if p not in lessons]
                me = llm_for()  # the checker had its place
            now = t.changed_code()[:7000]
            wrong = (f"\n\nA first version is in the app already: {v.sees}{now}\n\nFor these places only the text and the line numbers here at the end count, not the ones above.\n\n"
                     f"Code tried that version. This is still wrong:\n{(chr(10).join(refused) or said)[:6000]}\n\nWrite only the edits that put it right.")
        versions.append(v)
        out["versions"].append({"n": v.n, "yes": v.yes, "ok": v.ok, "rounds": v.rounds, "sees": v.sees, "told": v.told[:3000], "problems": v.problems, "diff": v.diff[:6000]})
        if v.yes:
            return v
    return closest(versions)
