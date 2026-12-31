"""Works through a job that somebody else planned (jobs.py): one small step after the other, then the tests of the job.

The planner said where and what. So a model writes one step at a time, with only the code of that place in front of it. Code builds after
every step. After the last one it uses the app the way the tests say. What fails goes back in plain words. When that doesn't help,
everything starts over with other dice."""
import re
import textwrap

from . import coder, draft, jobs, model as M, kt as coder_kt

SYSTEM = """You change Kotlin code of an Android app made with Jetpack Compose. You do exactly what the step says, with the names it gives, and nothing else. You write only functions that really exist. Kotlin has no "a ? b : c", it is "if (a) b else c". In Compose the outermost thing of a function gets the function's own modifier, and what can be tapped has Modifier.clickable { }: Row, Icon and Text take no onClick. Look at how the app already does such things and do it the same way. Code adds the imports, never write any."""

ASK = """{wish}

Somebody planned the work in {n} steps:
{plan}

You do step {k} now, only this one: {goal}
{more}
{where}

What to do there, all of it:
{todo}{wrong}

Answer with {answer}: from its first line to its last line, every line that stays and every line that is new. Nothing from above or below it, no explanations."""

PLACE = """{name} in {file} that you write anew. These lines stand right above it and stay:
```kotlin
{above}
```
And these right below it, they stay too:
```kotlin
{below}
```
{name2} itself, as it reads now:
```kotlin
{code}
```"""


INSERT = """This is the place in {file}. Your new lines go in right above the line that is marked, and all of this stays:
```kotlin
{above}
{line}    // <- your new lines go above this one
{below}
```"""


REPAIR = """His wish: {wish}

The work was planned like this, and all of it is in:
{plan}

Code used the app, and not everything is right yet:
{said}

These are the places that were changed{others}, as they read now:
{code}

Find the reason in the code first: which lines make the app do that? Then say what to change, for a small helper that sees only one place and does exactly what you say. Answer as JSON:
"why": the reason, in one or two sentences, with the names from the code.
"place": the number of the one place that has to change.
"change": what to do there, 1 to 4 short sentences, with the exact names and values. It has to fit what was planned. Don't write the finished code."""

REPAIR_SCHEMA = {"type": "object", "additionalProperties": False, "required": ["why", "place", "change"], "properties": {
    "why": {"type": "string", "minLength": 10, "maxLength": 600}, "place": {"type": "integer"}, "change": {"type": "string", "minLength": 10, "maxLength": 900}}}


def _spans(text):
    return [tuple(map(int, s.split("-"))) for s in re.findall(r"\d+-\d+", str(text))]


def moved(before, after, line):
    """Where a line of the first version of a file is now."""
    import difflib
    a, b = before.split("\n"), after.split("\n")
    for tag, i1, i2, j1, j2 in difflib.SequenceMatcher(None, a, b, autojunk=False).get_opcodes():
        if i1 < line <= i2:
            return j1 + (line - i1) if tag == "equal" else min(j2, j1 + (line - i1)) or 1
    return min(line, len(b))


def places(ws, start_text, step, room=0):
    """The lines of a step, where they are now: [(first, last)]."""
    text, out = ws.read(step["file"]), []
    for a, b in sorted(_spans(step["lines"])):
        lo = max(1, moved(start_text, text, a) - room, out[-1][1] + 1 if out else 1)
        if step.get("insert") and a > 1:  # what was put in front belongs to it
            lo = moved(start_text, text, a - 1) + 1
        # Lines that were put in behind the last one belong to it too.
        after = start_text.split("\n")[b:b + 1]
        hi = max(lo, moved(start_text, text, b + 1) - 1 if after else text.count("\n") + 1)
        hi = min(text.count("\n") + 1, hi + room)
        out.append((lo, hi))
    return out


def fenced(text):
    """The blocks of code in an answer."""
    got = [c.strip("\n") for c in re.findall(r"```[a-zA-Z]*[ \t]*\n(.*?)(?:\n[ \t]*```|\Z)", text or "", re.S)]
    return [c for c in got if c.strip()] or ([text.strip("\n")] if (text or "").count("\n") > 2 and "```" not in text else [])


def lazy(code, had):
    """Does it leave lines out and only say so?"""
    had = {l.strip() for l in had.split("\n")}
    return any(re.match(r"(//\s*)?(\.\.\.|…)|//.*\b(rest of|existing code|unchanged|as before|remaining)\b", l.strip(), re.I) for l in code.split("\n") if l.strip() not in had)


def icons(repo, text):
    """A plan says "a Map icon", the app calls it ToolIcons.Map."""
    out = []
    for w in dict.fromkeys(re.findall(r"\b([A-Z][a-z]\w+)(?: |-)[Ii]con\b", text)):
        for f in repo.kotlin(True):
            for d in repo.decls(f):
                if d["name"] == w and d["kind"] == "val" and str(d.get("in") or "").split(".")[-1].endswith("Icons") and f"{w} icon is" not in " ".join(out):
                    out.append(f"The {w} icon is {str(d['in']).split('.')[-1]}.{w}.")
    return "\n" + " ".join(out) + "\n" if out else ""


def used(repo, step, shown, most=60):
    """How this app writes the things that the step names (Row, Icon, clickable, ...): a few places of the same file, or else of another one."""
    text = step["goal"] + " " + step.get("change", "")
    words = [w for w in dict.fromkeys(re.findall(r"[A-Za-z]\w{2,}", text)) if re.search(r"[a-z][A-Z]|^[A-Z][a-z]+$", w) or re.search(rf"\b{w}\(", text)]
    # The plan says it in his words, the app in its own: how a tap and a round shape are written here.
    words += [w for said, w in ((r"\b(tap|tapped|tapping|taps|button|pill)\b", "clickable"), (r"\b(pill|rounded|round)\b", "RoundedCornerShape")) if re.search(said, text, re.I) and w not in words]
    here = "\n".join("\n".join(repo.ws.read(step["file"]).split("\n")[lo - 1:hi]) for lo, hi in shown)
    words = [w for w in words if w not in ("Boolean", "String", "Float", "Int", "Unit", "Long", "List", step["file"].rsplit("/", 1)[-1][:-3]) and not re.search(rf"\b(fun|class|object|val|var) {w}\b", here)]
    picked, out = {step["file"]: []}, []
    files = [step["file"]] + [f for f in repo.kotlin(True) if f != step["file"] and "/ui/" in f]
    for w in words:
        for f in files if w[0].isupper() else files[:1]:
            # In another file only things that are called: names like "label" mean something else there.
            use = re.compile(rf"\b{w}\b\s*[({{=.]|\.{w}\b" if f == step["file"] else rf"\b{w}\s*[({{]")
            rows = repo.ws.read(f).split("\n")
            hits = [n for n, r in enumerate(rows, 1) if use.search(r) and not re.match(r"\s*(import|package|//|\*|/\*|(private |internal )?(fun|class|object) )", r)]
            if any(f == step["file"] and lo <= n <= hi for n in hits for lo, hi in shown):
                break  # it is in front of the model already
            if hits:
                picked.setdefault(f, []).append(min(hits, key=lambda n: min([abs(n - m) for m in picked.get(f, [])] or [n])))
                break
    for f, at in list(picked.items())[:3]:
        rows, spans = repo.ws.read(f).split("\n"), []
        for n in sorted(at):
            lo, hi = max(1, n - 3), min(len(rows), n + 3)
            if spans and lo <= spans[-1][1] + 2:
                spans[-1][1] = hi
            else:
                spans.append([lo, hi])
        for lo, hi in spans:
            if most <= 0:
                break
            out.append(f"{f}, lines {lo}-{min(hi, lo + most - 1)}:\n" + "\n".join(rows[lo - 1:min(hi, lo + most - 1)]))
            most -= hi - lo + 1
    return "\nThis is how the app already writes such things. Do it the same way, don't change it here:\n" + "\n".join(out) + "\n" if out else ""


AWAY = r"\b(take out|take away|remove|delete|drop|cut out|get rid of)\b"


def points(change):
    """The change as a numbered list, one sentence each: a small model skips less then."""
    said = [s.strip() for s in re.split(r"(?<=[\w)\"}][.!?])\s+", change.strip()) if s.strip()]
    return "\n".join(f"{i}. {s}" for i, s in enumerate(said, 1))


def missing(change, code):
    """What the step names and the new code doesn't have: words in quotes, calls like onFold(true), names like ToolIcons.Map or PREF_X, sizes.
    [(the sentence, the names)]"""
    out, flat = [], re.sub(r"\s+", "", code)
    for s in points(change).split("\n"):
        if re.search(r"\b(don't|do not|never|without|instead of|not|stays?|already)\b", s, re.I):
            continue  # it says what not to do, or names something that is there
        if re.search(AWAY, s, re.I):  # what goes away is named too: only what comes instead of it counts
            whole, also = s, re.search(r"\band (?:make|put|add|give|show|use|let)\b.*", s, re.I)
            s = also[0] if also else ""
        else:
            whole = s
        names = re.findall(r'"([^"]{3,60})"', s) + re.findall(r"\b[A-Za-z]\w*\((?:true|false|\d+|[A-Z_]{4,}[^()]*)\)", s) + re.findall(r"\b[A-Z]\w+\.[A-Z]\w+\b", s) + re.findall(r"\b[A-Z]+(?:_[A-Z]+)+\b", s) \
            + re.findall(r"\b\d+(?:\.\d+)?f?\.dp\b", s)
        gone = [n for n in dict.fromkeys(names) if re.sub(r"\s+", "", n) not in flat]
        if gone:
            out.append((re.sub(r"^\d+\. ", "", whole), gone))
    return out


def forbidden(change, code, old):
    """What the step says not to use, and the new lines have it."""
    had = {l.strip() for l in old.split("\n")}
    new = "\n".join(l for l in code.split("\n") if l.strip() not in had and not l.strip().startswith(("//", "*", "/*")))
    out, wanted = [], " ".join(s for s in re.split(r"(?<=[\w)\"}][.!?])\s+", change) if not re.search(r"\b(don't|do not|never|without)\b", s, re.I))
    # "Do not set nameBy to NameBy.YOU" is about a case, only "don't use X" is about the word.
    for part in re.findall(r"\b(?:(?:don't|do not|never) (?:use|call|add)|without(?: using| calling)?) ([^.:;]+)", change, re.I):
        out += [w for w in re.findall(r"\b[a-z]+[A-Z]\w*\b|\b[A-Z]\w*[a-z]\w*[A-Z]\w*\b", part) if re.search(rf"\b{w}", new) and w not in out and not re.search(rf"\b{w}\b", wanted)]
    return out


def lines_kept(change, code, start_text):
    """The step names lines by their numbers: "Remove lines 480-484. Keep the photo part in lines 485-489." Did that happen?"""
    rows, now = start_text.split("\n"), {re.sub(r"\s+", " ", l).strip() for l in code.split("\n")}
    for s in re.findall(r"[^.;]+", change):
        what = re.match(r"\s*(remove|delete|keep|leave)\b", s, re.I)
        ns = [n for a, b in re.findall(r"\blines? (\d+)(?:\s*(?:-|to)\s*(\d+))?", s) for n in range(int(a), int(b or a) + 1) if n <= len(rows)]
        # Only lines that stand there once say anything.
        told = [r for r in (re.sub(r"\s+", " ", rows[n - 1]).strip() for n in ns) if len(r) > 14 and sum(re.sub(r"\s+", " ", x).strip() == r for x in rows) == 1]
        if not what or not told:
            continue
        if what[1].lower() in ("remove", "delete"):
            still = [r for r in told if r in now]
            if still:
                return f"The step says: {s.strip()}. But it still has: {still[0]}"
        else:
            gone = [r for r in told if r not in now]
            if len(gone) > 0.34 * len(told):
                return f"The step says: {s.strip()}. But these lines are gone: " + " / ".join(gone[:4])
    return ""


CODE = r"((?:(?:private|internal|const|override|@\w+) )*(?:val|var|fun|import) .+?|[\w.]+\(.*\)|\w+ = .+?)"


def by_code(change, rows, first, last):
    """A step that only puts one written-out line somewhere needs no model: "After line 989 (PREF_X), add private const val Y = 1. Keep ..."
    Returns the place as it reads then, or None."""
    new = None
    for s in (x.strip() for x in re.split(r"(?<=[\w)\"}][.;]) (?=[A-Z])", change.strip()) if x.strip()):
        s = s.rstrip(".")
        m = re.fullmatch(r"(?:(?:After|Below|Behind) line (\d+)(?: \([^()]*\))?,? (?:add|insert|put|write)(?: a new line:?)? |(?:Add|Insert|Write) (?:a new line )?)`?" + CODE + r"`?(?: (?:after|below|behind) line (\d+)(?: \([^()]*\))?)?", s, re.I)
        if m and new is None and (m[1] or m[3]) and coder_kt.bracket_problem(m[2]) is None and not re.search(r"\b(and|which|that|so|with|then)\b(?![^(]*\))", re.sub(r'"[^"]*"', "", m[2])):
            new = (int(m[1] or m[3]), m[2])
        elif not re.match(r"(Keep|Leave)\b", s, re.I):
            return None
    if not new or not first - 1 <= new[0] <= last:
        return None
    n, code = new
    near = rows[n - 1]
    if near.rstrip().endswith(("{", "(", ",")) or not near.strip():
        return None  # it isn't clear how deep it belongs
    dent = re.match(r"\s*", near)[0]
    return "\n".join(rows[first - 1:n] + [dent + code] + rows[n:last])


def bare(code, above, below, old):
    """The answer without the lines around the place: a small model likes to copy them, two or more in a row. They are in the file already."""
    near, own, out, run = {l.strip() for l in above + below}, {l.strip() for l in old.split("\n")}, [], []
    for l in code.split("\n") + [None]:
        if l is not None and l.strip() and l.strip() in near and l.strip() not in own:
            run.append(l)
            continue
        if l is not None and not l.strip() and run:
            run.append(l)
            continue
        if len([r for r in run if r.strip()]) < 2:
            out += run
        run = []
        if l is not None:
            out.append(l)
    return "\n".join(out).strip("\n")


SAME = "Nothing is different in it."


SORT = """A step of a plan for this app has several places in one file. The step, as numbered points:
{points}

The places, as they read now:
{code}

{gone}Which points have to be done in which place? A place can also be there only to be read, because the step names something in it: then its list is empty. A point that only says what stays belongs to no place. Every point that changes something belongs to one place, seldom to two. Answer as JSON: "places": a list with one entry for each place, in their order, like [{{"place": 1, "points": [2, 3]}}, {{"place": 2, "points": []}}]."""

SORT_SCHEMA = {"type": "object", "additionalProperties": False, "required": ["places"], "properties": {"places": {"type": "array", "minItems": 2, "maxItems": 6, "items": {
    "type": "object", "additionalProperties": False, "required": ["place", "points"], "properties": {"place": {"type": "integer"}, "points": {"type": "array", "maxItems": 12, "items": {"type": "integer"}}}}}}}


def sort_out(t, me, step, start_text, less):
    """Which sentences of a step belong to which of its places. A small model that sees all of the step at every place does the wrong part there.
    Returns {number of the place: its sentences}, or None."""
    rows, at = t.ws.read(step["file"]).split("\n"), places(t.ws, start_text, step)
    said = points(step.get("change", "")).split("\n")
    if len(at) < 2 or len(said) < 2:
        return None
    code = "\n\n".join(f"Place {i}, lines {lo}-{hi}:\n```kotlin\n" + "\n".join(rows[lo - 1:hi]) + "\n```" for i, (lo, hi) in enumerate(at, 1))
    d = M.load(me.chat([{"role": "user", "content": SORT.format(points="\n".join(said), code=code, gone="What the step says to take out is out already, leave those points away unless something is left of them. " if less else "")}],
                       schema=SORT_SCHEMA, max_tokens=400, think=1200, role="sort", temperature=0.3)["content"])
    out = {p["place"]: sorted({n for n in p["points"] if 1 <= n <= len(said)}) for p in (d or {}).get("places") or [] if 1 <= p["place"] <= len(at)}
    if not d or not any(out.values()) and not less:
        return None
    stays = [n for n, l in enumerate(said, 1) if re.search(r"\b(don't|do not|never|stays?|keep|keeps|leave)\b", l, re.I)]
    return {k: [re.sub(r"^\d+\. ", "", said[n - 1]) for n in sorted(set(v) | set(stays))] if v else [] for k, v in ((i, out.get(i, [])) for i in range(1, len(at) + 1))}


def by_place(t, me, ask, step, at, rows, wrong, think, sorted_):
    """A step with several places: one question for each, because asked for all of them at once a small model mixes them up, and types those
    anew that only stand there to be read. Returns (the new places, what was wrong)."""
    out, old = [], ["\n".join(rows[lo - 1:hi]) for lo, hi in at]
    for i, ((lo, hi), had) in enumerate(zip(at, old), 1):
        mine = (sorted_ or {}).get(i)
        if sorted_ and not mine:
            out.append(had)
            continue
        where = PLACE.format(name="This is the place", name2="The place", file=step["file"], above="\n".join(rows[max(0, lo - 6):lo - 1]), below="\n".join(rows[hi:hi + 5]), code=had)
        answer, bad = "the whole place as it reads after this step, in one ```kotlin block", ""
        todo = {"todo": "\n".join(f"{n}. {x}" for n, x in enumerate(mine, 1)) + "\n(The step has more places in this file. Those are not yours.)"} if mine else {}
        for _ in range(3):
            r = me.chat([{"role": "system", "content": SYSTEM}, {"role": "user", "content": ask(where=where, answer=answer, wrong=wrong + (f"\n\nAn earlier answer could not be used. {bad}" if bad else ""), **todo)}],
                        max_tokens=3000, think=think, role="step", temperature=0.6, effort="low", watch=True, blocks=1)
            code = fenced(r["content"])
            if r["finish"] == "loop" or len(code) != 1:
                bad = "There was no code in it."
                continue
            new = coder_kt.same_ends(bare(code[0], rows[max(0, lo - 6):lo - 1], rows[hi:hi + 5], had) or code[0], had)
            if lazy(new, t.ws.read(step["file"])):
                bad = "It leaves lines out and only says so in a comment. Write every line."
            elif coder_kt.open_ends(new) != coder_kt.open_ends(had):
                bad = "Its brackets don't fit: it has to begin and end where your place begins and ends."
            else:
                out.append(new)
                break
        else:
            return None, bad
    return out, ""


def one_answer(t, me, ask, step, start_text, log, wrong="", think=0, strict=False, sorted_=None):
    """The model writes the places of a step anew. Returns what was wrong with the answer, or ''."""
    at, rows = places(t.ws, start_text, step), t.ws.read(step["file"]).split("\n")
    many, old = len(at), ["\n".join(rows[lo - 1:hi]) for lo, hi in at]
    where = "\n\n".join(PLACE.format(name=f"Place {i} of {many}" if many > 1 else "This is the place", name2=f"Place {i}" if many > 1 else "The place", file=step["file"], above="\n".join(rows[max(0, lo - 6):lo - 1]),
                                       below="\n".join(rows[hi:hi + 5]), code=c) for i, ((lo, hi), c) in enumerate(zip(at, old), 1))
    ready = by_code(step.get("change", ""), start_text.split("\n"), *_spans(step["lines"])[0]) if many == 1 and not wrong else None
    if ready and "\n".join(start_text.split("\n")[slice(_spans(step["lines"])[0][0] - 1, _spans(step["lines"])[0][1])]) == old[0]:
        ok, told = t.put(step["file"], [(at[0][0], at[0][1], ready)])
        log.append({"tool": "Edit", "args": {"file_path": step["file"], "edits": [(at[0][0], at[0][1], ready)], "by": "code"}, "told": told[:3000]})
        return "" if ok else told
    answer = "the whole place as it reads after this step, in one ```kotlin block" if many == 1 else \
        f"{many} ```kotlin blocks, one for each place in their order. A block is the whole place as it reads after this step, and nothing of the other places"
    if step.get("insert"):
        lo, hi = at[0]
        where = INSERT.format(file=step["file"], above="\n".join(rows[max(0, lo - 13):lo - 1]), line=rows[lo - 1], below="\n".join(rows[lo:lo + 6]))
        answer = "only your new lines, in one ```kotlin block, and don't write any line again that is there"
    if many > 1:
        code, bad = by_place(t, me, ask, step, at, rows, wrong, think, sorted_)
        if bad:
            return bad
    else:
        r = me.chat([{"role": "system", "content": SYSTEM}, {"role": "user", "content": ask(where=where, answer=answer, wrong=wrong)}], max_tokens=4500, think=think, role="step", temperature=0.6, effort="low", watch=True, blocks=many)
        code = fenced(r["content"])
        if r["finish"] == "loop" or not code:
            return "It said the same words over and over." if code else "There was no code in it."
        if len(code) != many:
            return f"There were {len(code)} blocks of code in it, there should be {many}."
        if any(lazy(c, t.ws.read(step["file"])) for c in code):
            return "It leaves lines out and only says so in a comment. Write every line."
        code = [bare(c, rows[max(0, lo - 6):lo - 1], rows[hi:hi + 5], o) or c for c, o, (lo, hi) in zip(code, old, at)]
        code = [coder_kt.same_ends(c, o) for c, o in zip(code, old)] if not step.get("insert") else code
    if step.get("insert"):
        code = [textwrap.indent(textwrap.dedent(code[0]), re.match(r"\s*", old[0])[0])]  # as deep as the line it stands in front of
        new = bare(code[0], rows[max(0, at[0][0] - 13):at[0][0] - 1], rows[at[0][0] - 1:at[0][0] + 6], "")
        left = missing(step["change"], new)
        if strict and left:
            return "Not in it: " + ", ".join(n for _, ns in left for n in ns)
        if strict and re.search(r"\breturn\b", new) and re.search(r"\(modifier\b|= modifier\b", old[0]) and not re.search(r"\(modifier\b|= modifier\b", new):
            return "The outermost thing in it has to get modifier, the one that the function was given, as in the line below: " + old[0].strip() + ". Without it, it stands in the wrong place."
        code = [new + "\n" + old[0]] if new.strip() else old
    edits = [(lo, hi, c) for (lo, hi), c, o in zip(at, code, old) if c != o]
    if not edits:
        return SAME
    if strict and (bad := lines_kept(step.get("change", ""), "\n".join(code + ["\n".join(rows[max(0, lo - 16):lo - 1] + rows[hi:hi + 15]) for lo, hi in at]), start_text)):
        return bad
    ok, told = t.put(step["file"], edits)
    log.append({"tool": "Edit", "args": {"file_path": step["file"], "edits": edits}, "told": told[:3000]})
    return "" if ok else told


MEND = """These lines of {file} were just written, and the app does not build:
```kotlin
{code}
```
{said}

They should do this: {goal}
{more}
Write these lines anew so that they build and still do the same, in one ```kotlin block, from the first to the last. Change only what is wrong. If a function doesn't exist, use one that does. No explanations."""


def mend_lines(t, me, step, more, said, log, most=24):
    """The compiler names the lines. So the model gets only those, with a line around them, and writes them anew. Returns True when it builds."""
    for _ in range(2):
        at = sorted({int(n) for f, n in re.findall(r"(\S+\.kt):(\d+):\d+", said) if f.endswith(step["file"].rsplit("/", 1)[-1])})
        if not at or at[-1] - at[0] > most:
            return False
        rows = t.ws.read(step["file"]).split("\n")
        lo, hi = max(1, at[0] - 2), min(len(rows), at[-1] + 2)
        old = "\n".join(rows[lo - 1:hi])
        r = me.chat([{"role": "system", "content": SYSTEM}, {"role": "user", "content": MEND.format(file=step["file"], code=old, said=said[:2500], goal=step["goal"], more=more)}],
                    max_tokens=1200, think=0, role="lines", temperature=0.6, effort="low", watch=True, blocks=1)
        code = fenced(r["content"])
        if len(code) != 1 or code[0] == old or lazy(code[0], old):
            return False
        if code[0].count("\n") > old.count("\n") + 8:
            continue  # it writes something of its own instead of mending
        ok, told = t.put(step["file"], [(lo, hi, code[0])])
        log.append({"tool": "Edit", "args": {"file_path": step["file"], "edits": [(lo, hi, code[0])]}, "told": told[:3000]})
        if not ok:
            return False
        said = t.builds()
        if not t.built[1]:
            return True
    return False


CUT = """A step of a plan for this app says that something goes away. The step:
{change}

This is the code, with its line numbers:
{code}

Which lines go away completely, with nothing in their place? Only what the step says to take out, as whole pieces with all their brackets. Not lines that only change, and nothing that the step doesn't name. Answer as JSON:
"why": one sentence, what goes and what stays.
"cut": the lines, like [{{"first": 12, "last": 20}}]. An empty list when nothing goes away as a whole."""

CUT_SCHEMA = {"type": "object", "additionalProperties": False, "required": ["why", "cut"], "properties": {"why": {"type": "string", "maxLength": 400}, "cut": {"type": "array", "maxItems": 6, "items": {
    "type": "object", "additionalProperties": False, "required": ["first", "last"], "properties": {"first": {"type": "integer"}, "last": {"type": "integer"}}}}}}

def cut_out(t, me, step, start_text, log):
    """To take something out, a small model would have to write everything else once more. So it only names the lines, and code takes them out.
    Returns True when something went and the brackets still fit."""
    change = " ".join(s for s in re.split(r"(?<=[\w)\"}][.!?])\s+", step.get("change", "")) if re.search(AWAY, s, re.I))
    if not change or step.get("insert"):
        return False
    rows, at = t.ws.read(step["file"]).split("\n"), places(t.ws, start_text, step)
    code = "\n...\n".join("\n".join(f"{n:5}\t{rows[n - 1]}" for n in range(lo, hi + 1)) for lo, hi in at)
    d = M.load(me.chat([{"role": "user", "content": CUT.format(change=step["change"], code=code)}], schema=CUT_SCHEMA, max_tokens=500, think=1200, role="cut", temperature=0.3)["content"])
    gone = []
    for c in (d or {}).get("cut") or []:
        a, b = c["first"], c["last"]
        # One line too few at the end is the usual slip: go on to where the piece ends.
        while b < len(rows) and b - c["last"] < 3 and coder_kt.open_ends("\n".join(rows[a - 1:b]))[1]:
            b += 1
        if a <= b and any(lo <= a and b <= hi for lo, hi in at) and coder_kt.open_ends("\n".join(rows[a - 1:b])) == ("", ""):
            gone.append((a, b))
    gone = [g for i, g in enumerate(sorted(gone)) if not any(g[0] <= h[1] and h[0] <= g[1] for h in sorted(gone)[:i])]
    if not gone or sum(b - a + 1 for a, b in gone) >= sum(hi - lo + 1 for lo, hi in at):
        return False
    ok, told = t.put(step["file"], [(a, b, "") for a, b in gone])
    log.append({"tool": "cut", "args": {"file_path": step["file"], "lines": gone, "why": (d or {}).get("why")}, "told": told[:2000]})
    return bool(ok)


def one_step(t, llms, ask, log, step, start_text, more="", fixes=5, think=0):
    """Lets the models write a step until it builds. Returns what is still wrong, or ''. Every answer is written from a clean page and the code
    as it was: with its own wrong answer in front of it, a small model writes the same thing again. llms: who writes, one after the other."""
    before, note, bad = t.ws.snapshot(), "", ""
    whole, less = before, cut_out(t, llms[-1](), step, start_text, log)
    if not less:
        sorted_ = sort_out(t, llms[-1](), step, start_text, False)
    else:
        before = t.ws.snapshot()
        sorted_ = sort_out(t, llms[-1](), step, start_text, True)
        ask = (lambda old: lambda **k: old(**{**k, "todo": k.get("todo") or points(step.get("change", "")) + "\n\nWhat has to go away is gone from the lines already. Do what is left of this."}))(ask)
    for go in range(fixes + 1):
        me = llms[min(go // 3, len(llms) - 1)]()
        if less and go == 3:  # maybe the wrong lines went
            before = whole
            t.ws.restore(whole)
        wrong, same = note, 0
        for i in range(3):
            bad = one_answer(t, me, ask, step, start_text, log, wrong, think, strict=i < 2, sorted_=sorted_)  # the third time it may be right after all
            same += bad == SAME
            if not bad:
                break
            if same == 2 and not missing(step.get("change", ""), start_text):
                return ""  # it is like that already, as far as code can tell, and the tests come later
            wrong = note + f"\n\nAn earlier answer could not be used. {bad[:1500]}"
        for _ in range(2 if not bad and not step.get("insert") else 0):
            # What it left out is a small step of its own, with its code so far as the start.
            rows = t.ws.read(step["file"]).split("\n")
            code = "\n".join("\n".join(rows[lo - 1:hi]) for lo, hi in places(t.ws, start_text, step))
            lost = missing(step.get("change", ""), code)
            todo = [f"- {s} Not in it yet: {', '.join(n)}" for s, n in lost]
            todo += [f"- The step says not to use {w} in what is new. Take it out there." for w in forbidden(step.get("change", ""), code, start_text)]
            if not todo or one_answer(t, me, lambda **k: ask(**{**k, "todo": "Most of it is there already. Only this is still wrong:\n" + "\n".join(todo)}), step, start_text, log, "", think,
                                      sorted_=sorted_ and {i: ["Most of it is there already. Only this is still wrong:"] + [f"{s} Not in it yet: {', '.join(n)}" for s, n in lost if s in v] if any(s in v for s, _ in lost) else [] for i, v in sorted_.items()}):
                break
        if not bad:
            bad = t.builds()
            if not t.built[1] or mend_lines(t, me, step, more, bad, log):
                return ""
            lines = dict.fromkeys(re.findall(r"^\s+\d+: (.+)$", bad, re.M))
            note = "\n\nAn earlier answer did not build. These lines were wrong, find another way for them:\n" + "\n".join(list(lines)[:4]) if lines else ""
        t.ws.restore(before)
    return bad


def telling(brief):
    """The places with the lines that do it, from the map: [(file, first, last)]. Of a long one only the part around those lines."""
    out = []
    for f, body in re.findall(r"^(\S+\.kt), lines \d+-\d+:\n((?:(?!\S+\.kt, lines ).*\n?)*)", brief, re.M):
        ns, hot = [int(n) for n in re.findall(r"^\s*(\d+)>?\t", body, re.M)], [int(n) for n in re.findall(r"^\s*(\d+)>\t", body, re.M)]
        if hot:
            lo, hi = (min(ns), max(ns)) if max(ns) - min(ns) < 45 else (max(min(ns), min(hot) - 10), min(max(ns), max(hot) + 10))
            if hi - lo < 90:
                out.append((f, lo, hi))
    return out[:3]


def mend(t, llms, job, plan, first, said, log, near=()):
    """The whole change is in, and something in the app is not right: the bigger model finds the reason and says what to change, then that is
    a step like the others. Returns what is still wrong, or ''."""
    at = [(s["file"], lo, hi) for s in job["steps"] for lo, hi in places(t.ws, first[s["file"]], s)]
    at = [x for i, x in enumerate(at) if x not in at[:i]]
    changed = len(at)
    for f, a, b in near:  # maybe the plan never went where it happens
        if f not in first:
            first[f] = t.ws.read(f)
        lo, hi = places(t.ws, first[f], {"file": f, "lines": f"{a}-{b}"})[0]
        if not any(f == g and lo <= y and x <= hi for g, x, y in at):
            at.append((f, lo, hi))
    rows = {f: t.ws.read(f).split("\n") for f, _, _ in at}
    code = "\n\n".join(f"PLACE {i}, {f}{' (not changed yet, runs at this touch)' if i > changed else ''}:\n```kotlin\n" + "\n".join(rows[f][lo - 1:hi]) + "\n```" for i, (f, lo, hi) in enumerate(at, 1))
    d = M.load(llms[-1]().chat([{"role": "user", "content": REPAIR.format(wish=job["wish"], plan="\n".join(f"{i}. {s['goal']} {s.get('change', '')}" for i, s in enumerate(job["steps"], 1)), said=said[:5000], code=code, others=", and others that run when he does this" if len(at) > changed else "")}], schema=REPAIR_SCHEMA, max_tokens=900, think=2000,
                               role="reason", temperature=0.6, effort="low")["content"])
    if not isinstance(d, dict) or not 1 <= d.get("place", 0) <= len(at):
        return "Nobody found the reason."
    f, lo, hi = at[d["place"] - 1]
    step = {"goal": d["why"], "file": f, "lines": f"{lo}-{hi}", "change": d["change"]}
    more = used(t.repo, step, [(lo, hi)])
    ask = lambda **here: ASK.format(wish=f"His wish: {job['wish']}", n=len(job["steps"]) + 1, plan=plan + f"\n{len(job['steps']) + 1}. Put right what is still wrong.", k=len(job["steps"]) + 1,
                                    goal=d["why"], more=more, **{"todo": points(d["change"]), **here})
    return one_step(t, llms, ask, log, step, t.ws.read(f), more, fixes=2)


def carry_out(job, t, llms, log, skip=False, enough=None):
    """All steps of a plan, one after the other. Returns (what is still wrong or '', the files as they were, the plan as text).
    skip: a step that never builds is left out, as long as another one does. A plan that Sema made may have steps that nobody needs.
    enough: looks at the app after each step. When it is right already, the steps that are left would only make it worse."""
    plan = "\n".join(f"{i}. {s['goal']}" for i, s in enumerate(job["steps"], 1))
    first, lost = {s["file"]: t.ws.read(s["file"]) for s in job["steps"]}, []
    later = []

    def do(k, s, **how):
        more = "\n" + draft.look_up(t.repo, s["also"]) + "\n" if s.get("also") else ""
        more += icons(t.repo, s["goal"] + " " + s.get("change", ""))
        more += used(t.repo, s, places(t.ws, first[s["file"]], s))
        ask = lambda **here: ASK.format(wish=f"His wish: {job['wish']}", n=len(job["steps"]), plan=plan, k=k, goal=s["goal"], more=more, **{"todo": points(s.get("change", "")), **here})
        return one_step(t, llms, ask, log, s, first[s["file"]], more, **how)

    for k, s in enumerate(job["steps"], 1):
        stuck = do(k, s, **({"fixes": 3} if skip else {}))
        if stuck:
            lost.append(f"Step {k} never built. {stuck}")
            if not skip or len(lost) == len(job["steps"]):
                return lost[0], first, plan
            later.append((k, s))
            log.append({"tool": "left out", "args": {"step": k}, "told": stuck[:1000]})
        elif enough and k < len(job["steps"]) and enough():
            log.append({"tool": "enough", "args": {"step": k, "of": len(job["steps"])}, "told": "The app does it already, the other steps are left out."})
            return "", first, plan
    for k, s in later:
        if k < len(job["steps"]):  # maybe it needed what came after it
            do(k, s, fixes=1)
    return "", first, plan


def work(job, task, ws, start, llms, old, log, out, most=3, repairs=4):
    """Returns True when every test of the job holds and the app's own tests too."""
    wrong = jobs.problems(job)
    if wrong:
        raise ValueError("The job can't be done like this: " + " ".join(wrong))
    out["rounds"], best = [], (-1, None)
    for n in range(most):
        ws.restore(start)
        rec = {"n": n + 1, "steps": "", "tests": []}
        out["rounds"].append(rec)
        t = coder.Try(task, ws, None, log, old=old)
        stuck, first, plan = carry_out(job, t, llms, log)
        rec["steps"] = stuck or "done"
        for r in range(repairs + 1):
            if stuck:
                break
            fine, all_, said = jobs.run(job, ws.work, old)
            if fine == all_:
                passed, report = t.check()
                if passed:
                    log.append({"tool": "job tests", "args": {"hold": fine, "of": all_}, "told": "all hold"})
                    rec["tests"].append([fine, all_, ""])
                    out["works"] = True
                    return True
                said = report[:3000]
            log.append({"tool": "job tests", "args": {"hold": fine, "of": all_}, "told": said})
            rec["tests"].append([fine, all_, said[:2000]])
            if fine > best[0]:
                best = (fine, ws.snapshot())
            if r == repairs:
                break
            if mend(t, llms, job, plan, first, said, log):
                ws.restore(best[1])  # a repair that doesn't build is thrown away
        rec["diff"] = ws.diff()[:9000]
    if best[1]:
        ws.restore(best[1])
    out["works"] = False
    return False
