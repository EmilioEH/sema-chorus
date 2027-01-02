"""Works through a job that somebody else planned (jobs.py): one small step after the other, then the tests of the job.

The planner said where and what. So a model writes one step at a time, with only the code of that place in front of it. Code builds after
every step. After the last one it uses the app the way the tests say. What fails goes back in plain words. When that doesn't help,
everything starts over with other dice."""
import difflib
import re
import textwrap

from . import coder, draft, guide, jobs, model as M, kt as coder_kt, written

SYSTEM = """You change Kotlin code of an Android app made with Jetpack Compose. You do exactly what the step says, with the names it gives, and nothing else. You write only functions that really exist. Kotlin has no "a ? b : c", it is "if (a) b else c". In Compose the outermost thing of a function gets the function's own modifier, and what can be tapped has Modifier.clickable { }: Row, Icon and Text take no onClick. Look at how the app already does such things and do it the same way. Code adds the imports, never write any."""

ASK = """{wish}

Somebody planned the work in {n} steps:
{plan}

You do step {k} now, only this one: {goal}
{more}
{where}

What to do there, all of it:
{todo}{wrong}

Answer with {answer}. No explanations."""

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

ALARM = """
"false_alarm", first of all: code only read the change, it didn't try it, and it can be wrong. true when the lines above do already what it misses, then nothing is changed. Else false."""

REPAIR_SCHEMA = {"type": "object", "additionalProperties": False, "required": ["why", "place", "change"], "properties": {
    "why": {"type": "string", "minLength": 10, "maxLength": 600}, "place": {"type": "integer"}, "change": {"type": "string", "minLength": 10, "maxLength": 900}}}


def _spans(text):
    return [(int(a), int(b or a)) for a, b in re.findall(r"(\d+)(?:-(\d+))?", str(text))]


def moved(before, after, line):
    """Where a line of the first version of a file is now."""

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
        if (step.get("insert") or step.get("alone")) and a > 1:  # what was put in front belongs to it
            lo = moved(start_text, text, a - 1) + 1
        # Lines that were put in behind the last one belong to it too.
        after = start_text.split("\n")[b:b + 1]
        hi = max(lo, moved(start_text, text, b + 1) - 1 if after else text.count("\n") + 1)
        hi = min(text.count("\n") + 1, hi + room)
        out.append((lo, hi))
    return out


def fenced(text):
    """The blocks of code in an answer. Names that small models like to make up get their real one."""
    text = re.sub(r"\bmutable(?:Boolean|String|Bool)StateOf\b", "mutableStateOf", text or "")
    got = [c.strip("\n") for c in re.findall(r"```[a-zA-Z]*[ \t]*\n(.*?)(?:\n[ \t]*```|\Z)", text or "", re.S)]
    return [c for c in got if c.strip()] or ([text.strip("\n")] if (text or "").count("\n") > 2 and "```" not in text else [])


def lazy(code, had):
    """Does it leave lines out and only say so?"""
    had = {l.strip() for l in had.split("\n")}
    return any(re.match(r"(//\s*)?(\.\.\.|…)|//.*\b(rest of|existing (?:\w+ ){0,3}(?:code|logic|here)|unchanged|as before|remaining)\b", l.strip(), re.I) for l in code.split("\n") if l.strip() not in had)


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
    words = [w for w in dict.fromkeys(re.findall(r"[A-Za-z]\w{2,}", text)) if re.search(r"[a-z][A-Z]|^[A-Z][a-z]+$", w) or re.search(rf"\b{w}\(|`{w}`", text)]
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
    held = re.sub(r"`[^`\n]*`", lambda m: re.sub(r"\s", "\0", m[0]), change.strip())  # what stands in `...` stays in one piece
    said = [s.strip().replace("\0", " ") for s in re.split(r"(?<=[\w)\"}`][.!?])\s+", held) if s.strip()]
    return "\n".join(f"{i}. {s}" for i, s in enumerate(said, 1))


def missing(change, code):
    """What the step names and the new code doesn't have: words in quotes, calls like onFold(true), names like ToolIcons.Map or PREF_X, sizes.
    [(the sentence, the names)]"""
    out, flat = [], re.sub(r"\s+", "", code)
    for s in points(change).split("\n"):
        if re.search(r"\b(don't|do not|never|without|instead of|not|stays?|already)\b", re.sub(r"\b(?:is|are|isn't) not (?:null|empty)\b", "", s), re.I):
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
    for part in re.findall(r"\b(?:(?:don't|do not|never) (?:use|call|add)|without(?: using| calling)?) ((?:[^.:;]|\.(?=\w))+)", change, re.I):
        out += [w for w in re.findall(r"\b[a-z]\w*(?:\.[a-zA-Z]\w*)+\b(?!\()|\b[a-z]+[A-Z]\w*\b|\b[A-Z]\w*[a-z]\w*[A-Z]\w*\b", part) if re.search(rf"\b{re.escape(w)}", new) and w not in out and not re.search(rf"\b{re.escape(w)}\b", wanted)]
    return out


def built_again(was, now, outside):
    """New lines that build something that stands outside of this place already, by its own words ("Less corners"), go away with the piece they are in."""
    call = re.compile(r'\b([A-Z]\w+)\(.*?"([^"\n]{5,})"')
    there = {m.groups() for l in outside.split("\n") for m in call.finditer(l)}
    a, b, out = was.split("\n"), now.split("\n"), []
    for tag, i1, i2, j1, j2 in difflib.SequenceMatcher(None, a, b, autojunk=False).get_opcodes():
        piece = b[j1:j2]
        if tag == "insert" and coder_kt.open_ends("\n".join(piece)) == ("", "") and any(m.groups() in there for l in piece for m in call.finditer(l)):
            continue
        out += piece
    return "\n".join(out)


def slips(code):
    """Small slips that are never right: "else {" in a when, and a Modifier that stands on its own and belongs to nothing."""
    rows, out = code.split("\n"), []
    for i, r in enumerate(rows):
        last = next((x.strip() for x in reversed(out) if x.strip()), "")
        if re.fullmatch(r"\s*else \{\s*", r) and " -> " in last and not last.endswith("{"):
            r = r.replace("else {", "else -> {")
        if re.match(r"\s*Modifier\.\w+.*\S$", r) and (not last or last == "}") and coder_kt.open_ends(r) == ("", "") and any(x.strip() for x in rows[:i]) and not (rows[i + 1:] and rows[i + 1].strip().startswith((".", ")", ","))):
            continue
        out.append(r)
    return "\n".join(out)


def only_made(code, change):
    """New lines for "add a function X": just that function, when nothing else that the step names is lost with the rest."""
    names = re.findall(r"\badd (?:a |an |the |one )?(?:\w+ ){0,3}function `?(?:private )?(?:fun )?(\w+)\(", change, re.I)
    rows = code.split("\n")
    got = [next((d for d in coder_kt.declarations(textwrap.dedent(code)) if d["kind"] == "fun" and d["name"] == n), None) for n in names]
    if not names or not all(got):
        return code
    less = "\n\n".join("\n".join(rows[d["start"] - 1:d["end"]]) for d in got)
    return less if coder_kt.open_ends(less) == ("", "") and not [n for n in missing(change, less) if n not in missing(change, code)] else code


def own_function(was, now, names=()):
    """When the place is one whole function, the answer is that function, or None when it isn't in there. What a small model writes before or after it is made up, or stands in
    the file already. names: what the step asks for, in case something new belongs beside it."""
    flat = lambda c: coder_kt.declarations(textwrap.dedent(c.strip("\n")))
    had = flat(was)
    if len(had) != 1 or had[0]["kind"] != "fun" or had[0]["end"] - had[0]["start"] + 1 < len(was.strip("\n").split("\n")):
        return now
    rows = now.strip("\n").split("\n")
    heads = [i for i, r in enumerate(rows) if re.match(rf"\s*(?:\w+ )*fun (?:<[^>]*> )?(?:\w+\.)?{re.escape(had[0]['name'])}\s*\(", r)]
    if not heads:
        return None
    if len(heads) > 1:
        return now
    for end in range(heads[0] + 1, len(rows) + 1):
        piece = "\n".join(rows[heads[0]:end])
        if coder_kt.open_ends(piece) == ("", "") and "{" in piece:
            break
    else:
        return now
    rest = "\n".join(rows[:heads[0]] + rows[end:])
    if any(re.search(rf"\b(?:fun|val|var) {re.escape(n)}\b", rest) for n in names):
        return now
    return "\n".join([r for r in rows[:heads[0]] if r.strip().startswith(("@", "//", "/*", "*"))] + [piece])


def same_head(was, now, mine):
    """The line that begins a function stays as it was when nobody asked for other parameters."""
    if re.search(r"\b(parameters?|returns?|rename|type)\b", mine.split("\nGood to know:")[0], re.I):
        return now
    rows = now.split("\n")
    for old in was.split("\n"):
        if (m := re.match(r"\s*(?:\w+ )*fun (?:\w+\.)?(\w+)\(.*[{=]\s*$", old)) and coder_kt.open_ends(old)[0] == "":
            hits = [i for i, r in enumerate(rows) if re.match(rf"\s*(?:\w+ )*fun (?:\w+\.)?{m[1]}\(.*[{{=]\s*$", r)]
            if len(hits) == 1 and rows[hits[0]][-1:] == old[-1:]:
                rows[hits[0]] = old
    return "\n".join(rows)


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
    near, own = {l.strip() for l in above + below}, {l.strip() for l in old.split("\n")}

    def without(fits):
        out, run = [], []
        for l in code.split("\n") + [None]:
            if l is not None and l.strip() and l.strip() in near and l.strip() not in own:
                run.append(l)
                continue
            if l is not None and not l.strip() and run:
                run.append(l)
                continue
            if len([r for r in run if r.strip()]) < 2 or not fits(run):
                out += run
            run = []
            if l is not None:
                out.append(l)
        return "\n".join(out).strip("\n")

    less, whole = without(lambda run: True), lambda c: coder_kt.open_ends(c) == ("", "")
    if less != code and not whole(less) and whole(old):  # the "}" lines in a new function look like those around it, but they are its own
        ends = lambda run: code.strip("\n").startswith("\n".join(run).strip("\n")) or code.strip("\n").endswith("\n".join(run).strip("\n"))
        for fits in (ends, lambda run: whole("\n".join(run)) and any(re.search(r"\w", r) for r in run)):
            if whole(some := without(fits)):
                return some
    return less


def edges(code, above, below):
    """New lines without the ones that stand right above or below their spot already. Only at the ends: in the middle a line may well look like one of those."""
    rows, up, down = code.strip("\n").split("\n"), [x.strip() for x in above if x.strip()], [x.strip() for x in below if x.strip()]
    first = [k for k in range(min(len(rows) - 1, len(up)), 0, -1) if [x.strip() for x in rows[:k]] == up[-k:]] + [0]
    last = [k for k in range(min(len(rows) - 1, len(down)), 0, -1) if [x.strip() for x in rows[-k:]] == down[:k]] + [0]
    for k in first:
        for n in last:
            rest = rows[k:len(rows) - n]
            if rest and coder_kt.open_ends("\n".join(rest)) == ("", ""):
                rows = rest
                break
        else:
            continue
        break
    # A line that makes something and stands right there already can't come a second time, wherever it is in the answer.
    core = lambda x: re.sub(r"\s*//.*$", "", x.strip())
    makes = {core(x) for x in up + down if re.match(r"(?:\w+ )*va[lr] \w+", core(x)) and coder_kt.open_ends(x) == ("", "")}
    rows = [x for x in rows if core(x) not in makes] or rows
    # A comment from up there, a little changed, at the start or the end: it doesn't belong here.
    said = [x for x in up + down if x.startswith("//")]
    old = lambda x: x.strip().startswith("//") and any(difflib.SequenceMatcher(None, x.strip(), y).ratio() > 0.65 for y in said)
    while len(rows) > 1 and old(rows[-1]):
        rows.pop()
    while len(rows) > 1 and old(rows[0]):
        rows.pop(0)
    return "\n".join(rows)


SAME = "Nothing is different in it."


PUT_IN = """These lines of a Kotlin file are almost right:
```kotlin
{code}
```
One thing is still missing in them.
{todo}

Write these lines again with that put in, in one ```kotlin block, from the first to the last. Where something else stands in its place, put it there instead. Change nothing else. No explanations."""


def put_in(t, me, code, change, there=(), rounds=2):
    """New lines that leave out something the step names: a small question about only that, with the lines as they are, instead of all of it anew."""
    open_ = lambda c: [(s, ns) for s, names in missing(change, c) if (ns := [n for n in names if n not in there])]
    for _ in range(rounds):
        left = open_(code)
        # "The same divider again" can only be written by who sees the rest.
        if not left or any(re.search(r"\b(same|again|like|another|one more)\b", x, re.I) for x, _ in left) or sum(len(ns) for _, ns in left) > 3 or len(code.split("\n")) > 60:
            break
        r = me.chat([{"role": "system", "content": SYSTEM + guide.add("write")}, {"role": "user", "content": PUT_IN.format(code=code, todo="\n".join(f"- {x} Not in it yet: {', '.join(ns)}" for x, ns in left))}],
                    max_tokens=3000, think=0, role="put in", temperature=0.6, effort="low", watch=True)
        got = fenced(r["content"])
        if len(got) == 1 and len(open_(got[0])) < len(left) and coder_kt.open_ends(got[0]) == coder_kt.open_ends(code) and \
                len(set(re.findall(r"\w+", code)) - set(re.findall(r"\w+", got[0]))) < 6 and \
                len(got[0].split("\n")) < len(code.split("\n")) + 4 and not set(re.findall(r'"[^"\n]+"', got[0])) - set(re.findall(r'"[^"\n]+"', code + change)):
            code = got[0]
    return code


def one_answer(t, me, ask, step, start_text, log, wrong="", think=0, strict=False):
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
    answer = ("the whole place as it reads after this step, in one ```kotlin block" if many == 1 else
              f"{many} ```kotlin blocks, one for each place in their order. A block is the whole place as it reads after this step, and nothing of the other places") + \
        ": from its first line to its last line, every line that stays and every line that is new. Nothing from above or below it"
    if step.get("insert"):
        lo, hi = at[0]
        where = INSERT.format(file=step["file"], above="\n".join(rows[max(0, lo - 1 - step.get("show", 12)):lo - 1]), line=rows[lo - 1], below="\n".join(rows[lo:lo + 6]))
        answer = "only your new lines, in one ```kotlin block. Don't write any line again that stands there already, not above them and not below them"
    r = me.chat([{"role": "system", "content": SYSTEM + guide.add("write")}, {"role": "user", "content": ask(where=where, answer=answer, wrong=wrong)}], max_tokens=min(4500, int(len(where) / 2.5) + 1200), think=think, role="step", temperature=0.6, effort="low", watch=True, blocks=many)
    code = [re.sub(r"[ \t]*// <- your new lines.*", "", c) for c in fenced(r["content"])]
    code = [slips(c) for c in code]
    if step.get("insert") and len(code) == 1:
        code = [only_made(code[0], step["change"])]
    if not step.get("insert") and len(code) == many:
        code = [own_function(o, c, re.findall(r"\w+", step.get("all", "") + step.get("change", ""))) for o, c in zip(old, code)]
        if None in code:
            head = next(r.strip() for r in old[code.index(None)].split("\n") if re.search(r"\bfun\b", r))
            return f"The place is only this function: `{head}`. Write this function anew, from that line to its last bracket, and nothing else."
    if r["finish"] == "length":
        return "It was much too long. Write only what was asked for, no imports and nothing of the rest of the file."
    if r["finish"] == "loop" or not code:
        return "It said the same words over and over." if code else "There was no code in it."
    if len(code) != many:
        return f"There were {len(code)} blocks of code in it, there should be {many}."
    if any(lazy(c, t.ws.read(step["file"])) for c in code):
        return "It leaves lines out and only says so in a comment. Write every line."
    code = code if step.get("insert") else [bare(c, rows[max(0, lo - 6):lo - 1], rows[hi:hi + 5], o) or c for c, o, (lo, hi) in zip(code, old, at)]
    if step.get("insert") and (more := coder_kt.typed_again(rows, at[0][0], step.get("show", 12), code[0])):
        ok, told = t.put(step["file"], [more])  # it wrote the whole piece with the new lines in it, and nothing got lost
        log.append({"tool": "Edit", "args": {"file_path": step["file"], "edits": [more]}, "told": told[:3000]})
        return "" if ok else told
    if not step.get("insert"):
        code = [coder_kt.same_ends(coder_kt.without_copies(c, o, rows[max(0, lo - 6):lo - 1], rows[hi:hi + 5]), o) for c, o, (lo, hi) in zip(code, old, at)]
        if step.get("change"):
            right = [miscopied(o, c, step["change"]) for c, o in zip(code, old)]
            if right != code:
                log.append({"tool": "Edit", "args": {"by": "code, copied wrong"}, "told": "As it was: " + " / ".join(x.strip() for r_, c in zip(right, code) for x in r_.split("\n") if x not in c.split("\n"))})
                code = right
    if step.get("insert"):
        code = [textwrap.indent(textwrap.dedent(code[0]), step.get("dent", re.match(r"\s*", old[0])[0]))]  # as deep as the line it stands in front of
        new = edges(code[0], rows[max(0, at[0][0] - 61):at[0][0] - 1], rows[at[0][0] - 1:at[0][0] + 20])
        there = set(re.findall(r'"([^"\n]{3,60})"', "\n".join(rows)))  # words that stand there already only say where or what like
        gaps = lambda: [(x, ns) for x, names in missing(step["change"], new) if (ns := [n for n in names if n not in there])]
        left = gaps()
        if left and step["change"]:
            new = textwrap.indent(textwrap.dedent(put_in(t, me, new, step["change"], there)), re.match(r"\s*", new)[0])
            left = gaps()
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
An example only shows how it is written. Sizes, places and names come from the step. Write these lines anew so that they build and still do the same, in one ```kotlin block, from the first to the last. Change only what is wrong. If a function doesn't exist, use one that does. No explanations."""


def set_later(t, step, said, log):
    """'val' cannot be reassigned, and the file itself makes that state with val: then it is var, no model has to think about it."""
    text = now = t.ws.read(step["file"])
    rows = text.split("\n")
    for n in re.findall(re.escape(step["file"].rsplit("/", 1)[-1]) + r":(\d+):\d+[: ]+'val' cannot be reassigned", said):
        for w in re.findall(r"\b(\w+) (?:[-+]?=)(?!=)", rows[int(n) - 1])[:2]:
            made = re.findall(rf"^[ \t]*(?:private )?val {w}\b.* by (?:remember|mutable\w*StateOf).*$", now, re.M)
            if not made:  # a plain value of the same function, a few lines further up
                made = [x for x in rows[max(0, int(n) - 30):int(n) - 1] if re.match(rf"[ \t]+val {w}\b[^=]* = ", x)]
            if len(made) == 1 and now.count(made[0]) == 1:
                now = now.replace(made[0], made[0].replace("val ", "var ", 1))
    if now == text:
        return False
    news = now.split("\n")
    edits = [(i, i, b) for i, (a, b) in enumerate(zip(rows, news), 1) if a != b]
    ok, told = t.put(step["file"], edits)
    log.append({"tool": "Edit", "args": {"by": "code, set later", "edits": edits}, "told": told[:600]})
    return ok


def no_such_argument(t, step, said, log):
    """An argument that the function doesn't take, on a line of its own, and the step says nothing about it: it goes."""
    rows, out = t.ws.read(step["file"]).split("\n"), []
    for n, name in re.findall(re.escape(step["file"].rsplit("/", 1)[-1]) + r":(\d+):\d+[: ]+No parameter with name '(\w+)' found", said):
        line = rows[int(n) - 1]
        if re.fullmatch(rf"\s*{name} = [^\n]*,?", line) and coder_kt.open_ends(line) == ("", "") and not re.search(rf"\b{name}\b", step.get("all", step.get("change", ""))):
            out.append(int(n))
    if not out:
        return False
    ok, _ = t.put(step["file"], [(n, n, "") for n in sorted(set(out))])
    log.append({"tool": "Edit", "args": {"by": "code, no such argument"}, "told": "Taken out: " + " / ".join(rows[n - 1].strip() for n in sorted(set(out)))})
    return ok


def misnamed(t, step, said, log):
    """A constant that the plan names, written with another name: when the plan has just one that could be meant, code puts the right one in."""
    rows, edits, names = t.ws.read(step["file"]).split("\n"), {}, set(re.findall(r"\b[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+\b", step.get("all", step.get("change", ""))))
    for n, x in re.findall(re.escape(step["file"].rsplit("/", 1)[-1]) + r":(\d+):\d+[: ]+Unresolved reference '([A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+)'", said):
        line = edits.get(int(n), rows[int(n) - 1])
        could = [y for y in names if y not in line]
        if x not in names and len(could) == 1:
            edits[int(n)] = re.sub(rf"\b{x}\b", could[0], line)
    if not edits:
        return False
    ok, _ = t.put(step["file"], [(n, n, line) for n, line in edits.items()])
    log.append({"tool": "Edit", "args": {"by": "code, the name from the plan"}, "told": " / ".join(x.strip() for x in edits.values())})
    return ok


def own_place(t, step, said, log):
    """StyleRail.RAIL_STOP, when RAIL_STOP stands outside of everything in one of the app's files: the name in front of it goes."""
    rows, edits = t.ws.read(step["file"]).split("\n"), {}
    for n, x in re.findall(re.escape(step["file"].rsplit("/", 1)[-1]) + r":(\d+):\d+[: ]+Unresolved reference '(\w+)'", said):
        line = edits.get(int(n), rows[int(n) - 1])
        top = re.compile(rf"^(?:(?:internal|public|const) )*(?:val|var|fun) {x}\b", re.M)
        if re.search(rf"\b[A-Z]\w*\.{x}\b", line) and any(top.search(t.ws.read(f)) for f in t.repo.kotlin(True)):
            edits[int(n)] = re.sub(rf"\b(?:[A-Z]\w*\.)+{x}\b", x, line)
    if not edits:
        return False
    ok, _ = t.put(step["file"], [(n, n, line) for n, line in edits.items()])
    log.append({"tool": "Edit", "args": {"by": "code, stands outside of everything"}, "told": " / ".join(x.strip() for x in edits.values())})
    return ok


def made_twice(t, step, said, log):
    """Two lines that make the same thing in the same words: one of them goes."""
    rows, seen, out = t.ws.read(step["file"]).split("\n"), {}, []
    for n in sorted({int(n) for n in re.findall(re.escape(step["file"].rsplit("/", 1)[-1]) + r":(\d+):\d+[: ]+Conflicting (?:declarations|overloads)", said)}):
        line = re.sub(r"\s*//.*$", "", rows[n - 1].strip())
        if coder_kt.open_ends(line) != ("", "") or not re.match(r"(?:\w+ )*va[lr] \w+", line):
            continue
        out += [n] if line in seen else []
        seen[line] = n
    if not out:
        return False
    ok, _ = t.put(step["file"], [(n, n, "") for n in out])
    log.append({"tool": "Edit", "args": {"by": "code, there twice"}, "told": "Taken out: " + " / ".join(rows[n - 1].strip() for n in out)})
    return ok


def mend_lines(t, me, step, more, said, log, most=24):
    """The compiler names the lines. So the model gets only those, with a line around them, and writes them anew. Returns True when it builds."""
    if misnamed(t, step, said, log) or own_place(t, step, said, log) or made_twice(t, step, said, log) or no_such_argument(t, step, said, log) | set_later(t, step, said, log):
        said = t.builds()
        if not t.built[1]:
            return True
    for _ in range(2):
        at = sorted({int(n) for f, n in re.findall(r"(\S+\.kt):(\d+):\d+", said) if f.endswith(step["file"].rsplit("/", 1)[-1])})
        if not at or at[-1] - at[0] > most:
            return False
        rows = t.ws.read(step["file"]).split("\n")
        lo, hi = max(1, at[0] - 2), min(len(rows), at[-1] + 2)
        old = "\n".join(rows[lo - 1:hi])
        r = me.chat([{"role": "system", "content": SYSTEM + guide.add("write")}, {"role": "user", "content": MEND.format(file=step["file"], code=old, said=said[:2500], goal=step["goal"] + ("\nThey are a part of this:\n" + points(step["change"])[:1500] if step.get("change") else ""), more=more)}],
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


SPLIT = """A step of a plan for this app:
{points}

The places it is about, with their line numbers:
{code}

Split the step into the smallest edits, for a small helper that writes one edit at a time and sees only the lines of that edit. Lines that stay as they are belong to no edit, and a place can also be there only to be read. When all edits are done, the whole step is done. Answer as JSON, "edits", in the order of the lines:
"do": "away" when lines go away completely and nothing comes in their place, "change" when they are written anew, "new" when new lines come in below a line and all the old ones stay.
"first", "last": the lines, always whole pieces with all of their brackets. For "new" both are the line above the new ones.
"new": the new lines themselves, as Kotlin code, every line that stands there afterwards and with every name, size and text that the step gives. Empty for "away". No imports.{note}"""

SPLIT_SCHEMA = {"type": "object", "additionalProperties": False, "required": ["edits"], "properties": {"edits": {"type": "array", "minItems": 1, "maxItems": 9, "items": {
    "type": "object", "additionalProperties": False, "required": ["do", "first", "last", "new"], "properties": {"do": {"type": "string", "enum": ["away", "change", "new"]}, "first": {"type": "integer"}, "last": {"type": "integer"},
                                                                                                               "new": {"type": "string", "maxLength": 3500}}}}}}


def worth_splitting(step, piece=None):
    """Small steps at one place go well as they are. Several places at once, or something to take out, are too much to type anew.
    A short [piece] that is whole in itself is typed anew all the same: thinking about line numbers took four times as long there."""
    spans = _spans(step["lines"])
    if len(spans) == 1 and piece and piece.count("\n") < 45 and coder_kt.open_ends(piece) == ("", ""):
        return False
    return not step.get("insert") and (len(spans) > 1 or bool(re.search(AWAY, step.get("change", ""), re.I)) and spans[0][1] - spans[0][0] > 5)


def split(t, me, step, start_text, log, note="", more=""):
    """The checker model writes a step as small edits. Returns [(what kind, first, last, the new lines)] with only those that code can use, or None.
    It is slower than the small one, but here hardly anything has to be written."""
    rows, at = t.ws.read(step["file"]).split("\n"), places(t.ws, start_text, step)
    code = "\n...\n".join("\n".join(f"{n:5}\t{rows[n - 1]}" for n in range(lo, hi + 1)) for lo, hi in at)
    d = M.load(me.chat([{"role": "user", "content": SPLIT.format(points=points(step.get("change", "")), code=code, note=note) + more}], schema=SPLIT_SCHEMA, max_tokens=2500, think=1800, role="split", temperature=0.3)["content"])
    out, last = [], 0
    for e in sorted((d or {}).get("edits") or [], key=lambda e: (e["first"], e["last"])):
        kind, a, b, new = e["do"], e["first"], e["last"], e["new"].strip("\n")
        if kind == "new":
            b = a
        else:
            # One line too few at the end is the usual slip: go on to where the piece ends.
            while b < len(rows) and b - e["last"] < 3 and coder_kt.open_ends("\n".join(rows[a - 1:b]))[1]:
                b += 1
            if coder_kt.open_ends("\n".join(rows[a - 1:b])) != ("", "") and kind == "away":
                continue
        if a > b or a <= last - (kind == "new") or not any(lo - 1 <= a and b <= hi for lo, hi in at) or kind != "away" and not new.strip():
            continue
        out.append((kind, a, b, new))
        last = b
    log.append({"tool": "split", "args": {"edits": out}, "told": str(d)[:1500]})
    return out or None


def small_edits(t, step, edits, log):
    """Puts the edits of a step in, all at once. Returns what was wrong, or ''."""
    rows, ready = t.ws.read(step["file"]).split("\n"), []
    for kind, a, b, new in edits:
        had = "\n".join(rows[a - 1:b])
        if kind == "away":
            ready.append((a, b, ""))
            continue
        new = coder_kt.same_ends(bare(new, rows[max(0, a - 9):a - (kind == "change")], rows[b:b + 6], had if kind == "change" else "") or new, had if kind == "change" else "")
        if coder_kt.open_ends(new) != (coder_kt.open_ends(had) if kind == "change" else ("", "")):
            return f"The new lines for {a}-{b} have brackets that don't fit: they have to begin and end like the old ones."
        # As deep as the line it stands for, or below.
        deep = re.match(r"\s*", had)[0] + ("    " if kind == "new" and had.rstrip().endswith(("{", "(")) else "")
        new = textwrap.dedent(new)
        first, _, rest = new.partition("\n")
        if rest and first == first.lstrip() and min((len(l) - len(l.lstrip()) for l in rest.split("\n") if l.strip()), default=0) >= len(deep) > 0:
            new = first + "\n" + textwrap.dedent(rest)  # only its first line was moved to the edge
        new = textwrap.indent(new, deep)
        ready.append((a, b, new if kind == "change" else had + "\n" + new))
    ready = [(a, b, n) for a, b, n in ready if n != "\n".join(rows[a - 1:b])]
    if not ready:
        return SAME
    ok, told = t.put(step["file"], ready)
    log.append({"tool": "Edit", "args": {"file_path": step["file"], "edits": ready, "by": "split"}, "told": told[:3000]})
    return "" if ok else told


def by_edits(t, me, step, start_text, log, more="", rounds=3):
    """A step that is too much to type anew: as small edits, until nothing of it is missing and the app builds. Returns True when it does."""
    before, note = t.ws.snapshot(), ""
    for n in range(rounds):
        edits = split(t, me, step, start_text, log, note, more)
        bad = small_edits(t, step, edits, log) if edits else "No edit could be used: first and last have to be whole pieces inside of the places."
        for _ in range(0 if bad else 2):  # what it left out is a small step of its own
            code = "\n".join("\n".join(t.ws.read(step["file"]).split("\n")[lo - 1:hi]) for lo, hi in places(t.ws, start_text, step))
            left = [f"{s} Not in it yet: {', '.join(names)}." for s, names in missing(step.get("change", ""), code)]
            left += [f"Take out {w} again, the step says not to use it." for w in forbidden(step.get("change", ""), code, start_text)]
            edits = left and split(t, me, {**step, "change": "\n".join(left)}, start_text, log, "\nMost of the step is done already. These points are what is still wrong.", more)
            if not edits or small_edits(t, step, edits, log):
                break
        if not bad:
            bad = t.builds()
            if not t.built[1] or mend_lines(t, me, step, more, bad, log):
                return True
            bad = "It did not build:\n" + bad[:1500]
        t.ws.restore(before)
        note = f"\n\nAn earlier answer could not be used. {bad[:1800]}\nWrite all edits anew."
    return False


SHARE = """A step of a plan for this app, in numbered points:
{points}

It is about these places in {file}:
{code}

Which points say to change something, and in which place? For each place give the numbers of the points that change its own lines, and of those that say how. A place that only shows how something is done, or that stays as it is, gets an empty list. Most points belong to one place."""
SHARE_SCHEMA = {"type": "object", "additionalProperties": False, "required": ["places"], "properties": {"places": {"type": "array", "maxItems": 6, "items": {
    "type": "object", "additionalProperties": False, "required": ["place", "points"], "properties": {"place": {"type": "integer"}, "points": {"type": "array", "maxItems": 9, "items": {"type": "integer"}}}}}}}


NAME = re.compile(r"\b(?:[A-Za-z]\w*[a-z][A-Z]\w*|[A-Z][A-Z0-9]*_[A-Z0-9_]+)\b")


def by_name(said, code, got):
    """Adds what the names give away: what goes away has to go in every place that has it."""
    for n, line in enumerate(said, 1):
        if not re.search(AWAY, line, re.I):
            continue
        names = re.findall(r'"([^"]{3,60})"', line) + [w for w in re.findall(r"\b[A-Za-z]\w{3,}\b", line) if re.search(r"[a-z][A-Z]|[A-Z]_[A-Z]", w)]
        for w in dict.fromkeys(names):
            has = [i for i, c in enumerate(code, 1) if re.search(r"(?<!\w)" + re.escape(w) + r"(?!\w)", c)]
            if 0 < len(has) < len(code):
                for i in has:
                    got[i] = sorted({*got.get(i, []), n})
    return got


def idle(line):
    """A point that only says what stays or what is there: good to know, nothing to do."""
    doing = r"\b(build|make|makes|add|adds|put|puts|take|remove|change|give|set|sets|pass|call|calls|write|move|replace|show|shows|use|turn|rename|work out|works out|compute|calculate|round|draw|draws|save|saves|hide|hides|remember)\b"
    line = re.sub(r"(?<!don't )(?<!not )\bleave out\b", "remove", line, flags=re.I)
    if re.match(r"(?:\d+\. )?(?:Leave (?!out\b)|Keep\b|Nothing else\b)", line, re.I) and not re.search(r"\b(?:but|and|then) (?:\w+ )?" + doing, line, re.I):
        return True
    rest = re.sub(r"\b(?:don't|do not|never|without|nothing)\b[^,;.]*", "", line, flags=re.I)
    return bool(re.search(r"\b(stays?|keeps?|don't|do not|leave|never|already|same)\b", line, re.I)) and not re.search(doing, rest, re.I)


def share_out(t, me, step, start_text):
    """Which points of a step belong to which of its places: [the points as text, '' for a place that stays], or None."""
    rows, at, said = t.ws.read(step["file"]).split("\n"), places(t.ws, start_text, step), points(step.get("change", "")).split("\n")
    # Where the words of a point say its place ("Under X", "Where Y is called", "Give Z a parameter"), code knows it better than any model.
    text, sure, cut_ = t.ws.read(step["file"]), {}, ["\n".join(rows[lo - 1:hi]) for lo, hi in at]
    for n, line in enumerate(said, 1):
        if not idle(line):
            on = [[i for i, (lo, hi) in enumerate(at, 1) if a <= hi and lo <= b] for a, b in written.spots(text, re.sub(r"^\d+\. ", "", line))]
            if any(on):
                sure[n] = {i for x in on for i in x}, all(len(x) == 1 for x in on)
            elif n - 1 in sure:  # it goes on about the same place, unless what it names stands only at another one
                names = [w for w in dict.fromkeys(NAME.findall(line)) if any(re.search(rf"(?<!\w){re.escape(w)}(?!\w)", c) for c in cut_)]
                if re.match(r"\d+\. (?:\w+ ){0,2}(?:it|its|them|they|their)\b", line, re.I) or all(any(re.search(rf"(?<!\w){re.escape(w)}(?!\w)", cut_[i - 1]) for i in sure[n - 1][0]) for w in names):
                    sure[n] = sure[n - 1]
    if all(n in sure and sure[n][1] for n in range(1, len(said) + 1) if not idle(said[n - 1])):
        got = {}
    else:
        code = "\n\n".join(f"PLACE {i}{', in ' + n if (n := coder_kt.around(rows, lo)) else ''}:\n```kotlin\n" + "\n".join(rows[lo - 1:hi]) + "\n```" for i, (lo, hi) in enumerate(at, 1))
        d = M.load(me.chat([{"role": "user", "content": SHARE.format(points="\n".join(said), file=step["file"], code=code)}], schema=SHARE_SCHEMA, max_tokens=900, think=600, role="share", temperature=0.3)["content"])
        got = {p["place"]: sorted({n for n in p["points"] if 0 < n <= len(said)}) for p in (d or {}).get("places") or []}
    for n, (here, only) in sure.items():
        here = here if only else {i for i in here if n in got.get(i, [])} or here
        got = {i: sorted({*(x for x in got.get(i, []) if x != n), *([n] if i in here else [])}) for i in range(1, len(at) + 1)}
    got = {i: ns if any(not idle(said[n - 1]) for n in ns) else [] for i, ns in got.items()}
    if not any(got.values()):
        return None
    by_name(said, ["\n".join(rows[lo - 1:hi]) for lo, hi in at], got)
    free = [n for n in range(1, len(said) + 1) if not any(n in ns for ns in got.values())]  # what nobody takes is mostly a warning, and good to know everywhere
    return ["\n".join([said[n - 1] for n in ns] + (["Good to know:"] + [said[n - 1] for n in free] if free else [])) if (ns := got.get(i)) else "" for i in range(1, len(at) + 1)]


ONE = """

This is one of {n} places of this step{names}. Do only the points above here.{others}"""
OTHERS = """ These names are made at the other places. Use them here as they are, and don't make them here: {names}."""


KIND = r"(constant|parameter|argument)"


def goes(line):
    """What a point takes out by kind and name, when code can do all of it: [(kind, name)], or []."""
    m = re.search(AWAY + r"\s+(.*)", line, re.I | re.S)
    if not m or re.search(r"\b(make|put|add|give|replace|instead|change)\b", m[2], re.I):
        return []
    said, out = re.split(r",? (?:but|which|because|so that|so|that)\b|\.\s*$", m[2])[0], []
    for piece in (x for x in re.split(r",\s+(?:and\s+)?|\s+and\s+(?=the\b)", said) if x.strip()):
        a = re.search(rf"`?(\w+)`?\s+{KIND}\b", piece) if not re.search(rf"\bthe\s+{KIND}\b", piece) else None
        b, c = re.search(rf"\b{KIND}\s+`?(\w+)`?", piece), re.search(r"\b([A-Z]\w+)\s+\"([^\"]+)\"", piece)
        if a:
            out.append((a[2], a[1]))
        elif b:
            out.append((b[1], b[2]))
        elif c:
            out.append((c[1], c[2]))
        else:
            return []
    return out


def cut(code, kind, name):
    """The code without that constant, parameter, argument or that call with these words in it, when it stands on lines of its own. None when it isn't there."""
    rows, n = code.split("\n"), re.escape(name)
    start = {"constant": rf"\s*(?:\w+ )*val {n}\b", "parameter": rf"\s*(?:va[lr] )?{n}\s*:", "argument": rf"\s*{n}\s*=(?!=)"}.get(kind, rf"\s*{kind}\(")
    for i, r in enumerate(rows):
        if re.match(start, r):
            for j in range(i, min(i + 40, len(rows))):
                piece = "\n".join(rows[i:j + 1])
                if coder_kt.open_ends(piece) == ("", ""):
                    if kind in ("constant", "parameter", "argument") and (kind == "constant" or r.count(",") <= 1 or j > i) or f'"{name}"' in piece:
                        return "\n".join(rows[:i] + rows[j + 1:])
                    break
    return None


def take_out(t, step, start_text, log):
    """Does what code can do of a step by itself: things that go away and have a kind and a name. Returns the step with the points that are left."""
    left, new = [], t.ws.read(step["file"]).split("\n")
    at = places(t.ws, start_text, step)
    code = ["\n".join(new[lo - 1:hi]) for lo, hi in at]
    was = list(code)
    for line in (re.sub(r"^\d+\. ", "", x) for x in points(step.get("change", "")).split("\n")):
        items, trial = goes(line), list(code)
        for kind, name in items:
            i, got = next(((i, g) for i, c in enumerate(trial) if (g := cut(c, kind, name)) is not None), (0, None))
            if got is None:
                items = []
                break
            trial[i] = got
        if items:
            code = trial
        else:
            left.append(line)
    if code == was:
        return step
    ok, told = t.put(step["file"], [(lo, hi, c) for (lo, hi), c, w in zip(at, code, was) if c != w])
    log.append({"tool": "Edit", "args": {"file_path": step["file"], "by": "code, what goes away"}, "told": told[:3000]})
    return {**step, "change": " ".join(left)} if ok else step


def by_itself(t, step, start_text, log):
    """Writes what the step says word for word (written.py). Returns the step with the points that are left."""
    before = text = t.ws.read(step["file"])
    line, left = places(t.ws, start_text, step)[0][0], []
    for s in (re.sub(r"^\d+\. ", "", x) for x in points(step.get("change", "")).split("\n")):
        text, rest = written.do(text, line, s)
        left += [rest] if rest else []
    if text == before:
        return step
    had = before.split("\n")
    new = [x.strip() for x in text.split("\n") if x.strip() and x not in had]
    ok, told = t.repo._save(step["file"], before, text)
    log.append({"tool": "Edit", "args": {"file_path": step["file"], "by": "code, as the plan says it", "new": new}, "told": told[:3000]})
    return {**step, "change": " ".join(left), "made": new} if ok else step


def remade(code, names):
    """Names that belong to another place and are made in this code all the same."""
    return [w for w in names if re.search(rf"\b(?:var|val|fun|class|object)\s+(?:\w+\.)?{re.escape(w)}\b", code)]


def lost(was, now, text):
    """Lines that made a name, are gone from the place, and the file still uses that name."""
    out = []
    for line in was.split("\n"):
        m = re.match(r"\s*(?:\w+ )*(?:val|var|fun) (?:\w+\.)?(\w+)", line)
        if m and not remade(now, [m[1]]) and not remade(text, [m[1]]) and re.search(rf"\b{m[1]}\b", text):
            out.append(line.strip())
    return out


STAYS = r"\b(?:stays?|keeps?|as (?:it is|they are|it was)|leave|alone|don't change|do not change|untouched)\b"
MAKES = re.compile(r"(\s*)((?:private |internal )?)va([lr]) (\w+)((?:: [^=]+?)?) (by|=) (.*)")


def as_it_was(was, now, change):
    """The new place, with a value made the way it was made before, where the step says that it stays, or where only val and var or by and = are
    different: a small model writes such a line from its head, and then nothing else in the file fits."""
    old = {m[4]: m for m in map(MAKES.fullmatch, was.split("\n")) if m}
    said = [(bool(re.search(STAYS, x, re.I)), set(re.findall(r"\w+", x))) for x in re.split(r"(?<=[.;])\s+", change)]
    stay = set().union(*(w for keep, w in said if keep)) - set().union(*(w for keep, w in said if not keep))
    out = []
    for line in now.split("\n"):
        m = MAKES.fullmatch(line)
        o = old.get(m[4]) if m else None
        if o and line.strip() != o[0].strip() and coder_kt.open_ends(line) == coder_kt.open_ends(o[0]) and (m[4] in stay or m[7] == o[7] and m[4] not in change):
            line = m[1] + o[0].strip()
        out.append(line)
    return "\n".join(out)


def dropped(was, now, mine):
    """Conditions that stood in the place, are gone, and the points say nothing about it: the model wrote that line from its own head."""
    if re.search(AWAY, mine, re.I):
        return []
    flat, out = re.sub(r"\s+", "", now), []
    for line in was.split("\n"):
        m = re.search(r"\b(?:if|when|while) \((.*)\)", line.split("//")[0])
        if m and re.sub(r"\s+", "", m[1]) not in flat:
            names = {w for w in re.findall(r"\w*[a-z]\w*", m[1]) if not re.search(rf"\b{w}\b", now)}
            if names and not any(re.search(rf"\b{w}\b", mine) for w in names):
                out.append(line.strip())
    return out


def traded(was, now, mine):
    """A small model that turns a value around in one branch likes to turn it around in the other one too. The new place with every such line as
    it was, when the points say "set X to V instead of W" and the line went from V to W."""
    old, new = was.split("\n"), now.split("\n")
    asked = re.findall(r"\b(?:set|make) `?([\w.]+)`? (?:to )?`?([\w.]+)`? instead of `?([\w.]+)`?", mine)
    for x, v, w in asked:
        x, v, w = x, v.rstrip("."), w.rstrip(".")
        for i, line in enumerate(old):
            if line.strip() != f"{x} = {v}" or not i or old.count(old[i - 1]) != 1 or new.count(old[i - 1]) != 1:
                continue
            j = new.index(old[i - 1]) + 1
            if j < len(new) and new[j].strip() == f"{x} = {w}":
                new[j] = new[j].replace(f"{x} = {w}", f"{x} = {v}")
    return "\n".join(new)


def put_back(was, now, gone):
    """The new place with the lost lines where they were: right behind the last old line that is still there."""
    old, new = was.split("\n"), now.split("\n")
    for i, line in reversed(list(enumerate(old))):
        if line.strip() in gone:
            before = next((new.index(x) for x in reversed(old[:i]) if x.strip() and new.count(x) == 1), None)
            at = before + 1 if before is not None else next((new.index(x) for x in old[i + 1:] if x.strip() and new.count(x) == 1), None)
            if at is None:
                continue
            new.insert(at, line)
    return "\n".join(new)


def no_second_fun(was, now, outside):
    """The new place without functions that stand somewhere else in the file already: the model went on writing what it knows comes later."""
    rows, old, i = now.split("\n"), {x.strip() for x in was.split("\n")}, 0
    while i < len(rows):
        m = re.match(r"\s*(?:@\w+ )*(?:(?:private|internal|public|override|inline|suspend) )*fun (?:<[^>]*> )?(\w+)\s*\(", rows[i])
        if m and not re.search(rf"\bfun (?:<[^>]*> )?{m[1]}\s*\(", was) and re.search(rf"^[ \t]*(?:\w+ )*fun (?:<[^>]*> )?{m[1]}\s*\(", outside, re.M):
            end = next((j for j in range(i, len(rows)) if coder_kt.open_ends("\n".join(rows[i:j + 1])) == ("", "") and ("{" in "\n".join(rows[i:j + 1]) or "=" in rows[j])), None)
            if end is not None:
                while i and re.match(r"\s*(@\w+|//|/\*|\*)", rows[i - 1]) and rows[i - 1].strip() not in old:
                    i -= 1
                del rows[i:end + 1]
                while i and i <= len(rows) and not rows[i - 1].strip():
                    del rows[i - 1]
                    i -= 1
                continue
        i += 1
    return "\n".join(rows)


def again_made(was, now, outside, made=()):
    """The new place without lines that make a value that the file makes elsewhere, in the same depth or less: the model wrote it because it didn't see it."""
    out, rows, known = [], no_second_fun(was, now, outside).split("\n"), {x.strip() for x in made} - {x.strip() for x in was.split("\n")}
    while rows and (not rows[0].strip() or rows[0].strip() in known) and any(r.strip() in known for r in rows):  # it began with the lines it was only shown
        rows.pop(0)
    for line in rows:
        m = re.match(r"([ \t]+)(?:private )?va[lr] (\w+)\b.*[=:]", line)
        if m and not remade(was, [m[2]]) and coder_kt.open_ends(line) == ("", "") and \
                any(len(x) <= len(m[1]) for x in re.findall(rf"^([ \t]+)(?:private )?va[lr] {m[2]}\b", outside, re.M)):
            continue
        out.append(line)
    return "\n".join(out)


COMMON = {"null", "true", "false", "unit", "modifier", "when", "else", "this", "with", "then", "that", "from", "only", "last", "first", "given"}


TOKEN = re.compile(r"\w+|[^\w\s]")


def miscopied(was, now, change):
    """The new place with the lines as they were that the model only copied, and copied wrong: one name in it became another one of the same place
    (c became s), and the step says nothing about either of them."""
    old, rows, words = was.split("\n"), now.split("\n"), set(re.findall(r"\w+", change))
    gone = [x for x in old if x.strip() and x not in rows]
    for i, x in enumerate(rows):
        if not x.strip() or x in old or x.strip().startswith(("//", "*", "/*")):
            continue
        a = TOKEN.findall(x)
        if len(a) < 6:
            continue
        like = []
        for o in gone:
            b = TOKEN.findall(o)
            off = [(p, q) for p, q in zip(a, b) if p != q] if len(a) == len(b) else []
            if len(off) == 1 and re.fullmatch(r"[A-Za-z_]\w*", off[0][0]) and re.fullmatch(r"[A-Za-z_]\w*", off[0][1]) and off[0][0] and not {"true", "false", "null"} & set(off[0]):
                if re.match(r"\s*(?:\w+ )*?(?:va[lr] )?\w+\s*(?::[^=]+)?[-+*/]?=(?!=)", o) and not set(off[0]) & words:
                    like.append(o)
        if len(like) == 1:
            rows[i] = like[0]
    return "\n".join(rows)


def without_made(now, had, names):
    """The new place without the values of these names, each with its get() and set(): they are made at another place."""
    out, rows, i = [], now.split("\n"), 0
    while i < len(rows):
        x = rows[i]
        m = re.match(r"(\s*)(?:\w+ )*va[lr] (\w+)\b", x)
        i += 1
        if x in had or not m or m[2] not in names or coder_kt.open_ends(x) != ("", ""):
            out.append(x)
            continue
        while i < len(rows):
            j = i
            while j < len(rows) and not rows[j].strip():
                j += 1
            if j == len(rows) or not re.match(rf"{m[1]}\s+(?:private )?[gs]et\b", rows[j]):
                break
            end = next((k for k in range(j, len(rows)) if coder_kt.open_ends("\n".join(rows[j:k + 1])) == ("", "")), None)
            if end is None:
                break
            i = end + 1
    return "\n".join(out)


def copied(was, now, shown, mine):
    """The new place without a block that was copied from an example, when the points don't name what it calls."""
    seen, old = {x.strip() for x in shown.split("\n")}, {x.strip() for x in was.split("\n")}
    rows, i = now.split("\n"), 0
    if coder_kt.open_ends(now) != coder_kt.open_ends(was):
        return now
    while i < len(rows):
        m = re.match(r"\s*([A-Z]\w*)\s*[({]", rows[i])
        if m and rows[i].strip() in seen - old and not re.search(rf"\b{m[1]}\b", mine) and not rows[i].rstrip().endswith((")", "}", ",")):
            end = next((j for j in range(i + 1, len(rows)) if coder_kt.open_ends("\n".join(rows[i:j + 1])) == ("", "")), None)
            block = [x.strip() for x in rows[i:end + 1] if len(x.strip()) > 3] if end else []
            if len(block) > 3 and sum(x in seen for x in block) >= 0.7 * len(block) and not any(x in old for x in block):
                return copied(was, "\n".join(rows[:i] + rows[end + 1:]), shown, mine)
        i += 1
    return now


def unasked(was, now, mine):
    """The new place without a whole block that is new and has nothing to do with what was asked for: not one word of the points stands in it,
    and it makes nothing that has a name. A small model goes on writing with something like the examples it saw."""
    asked = {w.lower() for w in re.findall(r"[A-Za-z_]\w{2,}", mine) if len(w) > 3 or w[0].isupper()} - COMMON
    old, rows = [x.strip() for x in was.split("\n")], now.split("\n")
    if coder_kt.open_ends(now) != coder_kt.open_ends(was):
        return now
    fresh = [len(x.strip()) <= 3 or x.strip() not in old for x in rows]
    i = 0
    while i < len(rows):
        if fresh[i] and re.match(r"\s*[A-Z]\w*\s*[({]", rows[i]) and not rows[i].rstrip().endswith((")", "}", ",")):
            end = next((j for j in range(i + 1, len(rows)) if coder_kt.open_ends("\n".join(rows[i:j + 1])) == ("", "")), None)
            block = rows[i:end + 1] if end else []
            text = "\n".join(block)
            if len(block) > 2 and all(fresh[i:end + 1]) and not re.search(r"\b(?:val|var|fun)\b", text) and \
                    not asked & {w.lower() for w in re.findall(r"[A-Za-z_]\w+", text)}:
                return unasked(was, "\n".join(rows[:i] + rows[end + 1:]), mine)
        i += 1
    return now


def only_new(t, step, said, lo, hi=None):
    """When all that is to do at a place is new lines at one spot, that spot is known: the model writes only the new lines, and nothing that
    stands there can get lost or come twice. said: the points. lo: the first line of the place. Returns the step for that, or None."""
    work = [re.sub(r"^\d+\. ", "", x) for x in said.split("\nGood to know:")[0].split("\n") if x.strip() and not idle(x)]
    changes = r"\b(instead|replace|change|rename|move|swap|take out|take away|remove|delete|no longer|wrap)\b|\bmake `?\w+`? (?:a|an|the|start|read)\b"
    talk = [x for x in work if re.search(r"\bcomment\b", x, re.I) and not re.search(r"\b(and|then)\b", x)]  # a comment that says more is nice to have, and not a new line here
    work = [x for x in work if x not in talk]
    if not work or any(re.search(changes, re.sub(r"\bchange nothing else\b[^.]*|\b(?:doesn't|don't|does not|do not) (?:change|move|replace|remove)\b[^.,;]*", "", x, flags=re.I), re.I) for x in work):
        return None
    spot = written.below(t.ws.read(step["file"]), work[0])
    if not spot and hi and hi - lo < 12 and re.match(r"(?:right |directly |just )?(?:after|below|under|behind) (?:the|these|those) [^,]*\blines?\b[^,]*, (?:add|put|write|insert)\b", work[0], re.I):
        rows = t.ws.read(step["file"]).split("\n")  # "Right after the three BackHandler lines, add ...": the place is what it names
        spot = (hi + 1, re.match(r"\s*", rows[lo - 1])[0]) if hi < len(rows) and coder_kt.open_ends("\n".join(rows[lo - 1:hi])) == ("", "") else None
    return {**step, "insert": True, "lines": f"{spot[0]}-{spot[0]}", "dent": spot[1], "show": min(60, max(12, spot[0] - lo)), "change": " ".join(work), "all": step.get("change", "")} if spot and spot[0] >= lo else None


def fresh_all(base, now):
    """The lines that came new, also when the same line stands somewhere else already."""
    old, rows = base.split("\n"), now.split("\n")
    return [x for tag, _, _, a, b in difflib.SequenceMatcher(None, old, rows, autojunk=False).get_opcodes() if tag in ("insert", "replace") for x in rows[a:b]]


def put_new(t, me, ask, new, log, note="", theirs=()):
    """Has the new lines written and puts them in. Returns what is wrong, or ''."""
    base, here, wrong, bad = t.ws.read(new["file"]), t.ws.snapshot(), note, ""
    had = set(re.findall(r'"([^"\n]{3,})"', base))
    for go in range(3):
        bad = one_answer(t, me, ask, new, base, log, wrong, strict=go < 2)
        if not bad:
            old = base.split("\n")
            fresh = "\n".join(x for x in t.ws.read(new["file"]).split("\n") if x not in old and not x.startswith("import "))
            if not any(x.strip() and not x.strip().startswith(("//", "*", "/*")) for x in fresh.split("\n")):
                t.ws.restore(here)
                bad, wrong = "It has no code in it.", note + "\n\nAn earlier answer could not be used. It was only a comment. Write the code."
                continue
            twice = [w for w in remade(fresh, theirs)]
            again = [w for w in re.findall(r'"([^"\n]{3,})"', fresh) if w in had and w.lower() not in (new["change"] + " " + new["goal"]).lower()]
            doubled = [x.strip() for x in fresh_all(base, t.ws.read(new["file"])) if re.search(r'contentDescription = "[^"]{3,}"', x) and any(x.strip() == o.strip() for o in old)]
            no = forbidden(new.get("all", new["change"]), fresh, base)
            for w in no:  # such a line of a modifier can go by itself
                now = t.ws.read(new["file"]).split("\n")
                bad_ = [i for i, x in enumerate(now, 1) if x not in old and re.fullmatch(rf"\s*\.{re.escape(w)}\w*\([^()]*\)", x)]
                if bad_ and t.put(new["file"], [(i, i, "") for i in bad_])[0]:
                    log.append({"tool": "Edit", "args": {"by": "code, not to be used"}, "told": f"Taken out: {w}"})
                    fresh = "\n".join(x for x in t.ws.read(new["file"]).split("\n") if x not in old and not x.startswith("import "))
            no = forbidden(new.get("all", new["change"]), fresh, base)
            if not doubled and (not twice and not again and not no or go == 2 and not twice):
                return ""
            t.ws.restore(here)
            bad = f"The step says not to use {', '.join(no)}, and it is in there." if no else f"These lines stand there already, and it writes them once more: {' / '.join(doubled[:3])}. Write only what is new, nothing around it." if doubled else f"It makes {', '.join(twice)}. That is done at another place, leave it out here." if twice else \
                f"It writes {', '.join(chr(34) + w + chr(34) for w in dict.fromkeys(again))} once more, but that stands there already. Write only what is new."
        wrong = note + f"\n\nAn earlier answer could not be used. {bad[:1500]}"
    t.ws.restore(here)
    return bad


def by_places(t, me, ask, step, start_text, log, more="", rounds=2):
    """A step with several short places: each is typed anew on its own, so an answer is one piece of code. Returns True when nothing is missing and it builds."""
    before, spans, note = t.ws.snapshot(), _spans(step["lines"]), ""
    step = take_out(t, step, start_text, log)
    begin = t.ws.snapshot()
    shares = share_out(t, me, step, start_text) if step["change"].strip() else [""] * len(spans)
    if not shares:
        t.ws.restore(before)
        return False
    log.append({"tool": "share", "args": {}, "told": "\n---\n".join(x or "nothing" for x in shares)})
    for n in range(rounds):
        bad, made = "", [x for x in step.get("made", []) if re.match(r"\s*(?:(?:\w+ )*(?:val|var|fun)\b|\w+: .*,$)", x)]
        for (a, b), mine in zip(spans, shares):
            if not mine:
                continue
            other = "\n".join(x for x in points(step.get("change", "")).split("\n") if x not in mine.split("\n"))
            theirs = [w for w in dict.fromkeys(NAME.findall(other)) if w not in NAME.findall(mine) and not re.search(rf"(?<!\w){re.escape(w)}(?!\w)", start_text)]
            begins = re.findall(r"[^,.;]*\b(?:starts?|begins?) (?:as|with|at|out)\b[^,.;]*", other)  # a value it starts with is used where it is read
            part = {**step, "lines": f"{a}-{b}", "change": ""}  # what the whole step asks for can't be held against one place
            lo, _ = places(t.ws, start_text, part)[0]
            rows = t.ws.read(step["file"]).split("\n")
            # Only what this place is about: a small model copies an example that belongs to another place right into this one.
            also = [x for x in step.get("also", []) if (w := x.split("(")[0].split(".")[-1]) in mine or w not in step.get("change", "")]
            local = helps(t, {**step, "goal": "", "also": also, "change": mine.split("\nGood to know:")[0]}, [(lo, places(t.ws, start_text, part)[0][1])]) if step.get("change", "").strip() else more
            tell = lambda **k: ask(**{**k, "more": local, "todo": mine + ONE.format(n=len(spans), others=(OTHERS.format(names=", ".join(theirs)) if theirs else "") + "".join(f" Know about them: {x.strip()}." for x in begins if theirs) + ("\nMade already, outside of this place, so just use it: " + ", ".join(f"`{x.strip().rstrip(',')}`" for x in made[-8:]) + "." if made else ""), names=f", in {name}" if (name := coder_kt.around(rows, lo)) else "")})
            outside = "\n".join(rows[:lo - 1] + rows[places(t.ws, start_text, part)[0][1]:])
            there = [x.strip() for w in dict.fromkeys(re.findall(r"`(\w+)`|\b([a-z]\w*[A-Z]\w*)\b", mine)) for w in w if w for x in re.findall(rf"^[ \t]+(?:private )?va[lr] {w}\b.*", outside, re.M)[:1]]
            made = [x for x in there if x not in made] + made
            wrong = note
            new = only_new(t, step, mine, lo)
            if new:
                was_all = rows
                if not put_new(t, me, tell, new, log, note, theirs):
                    made += [r for r in t.ws.read(step["file"]).split("\n") if r not in was_all and re.match(r"\s*(?:(?:\w+ )*(?:val|var|fun)\b|\w+: .*,$)", r)]
                    continue
            here, was = t.ws.snapshot(), "\n".join(rows[lo - 1:places(t.ws, start_text, part)[0][1]])
            for go in range(3):
                bad = one_answer(t, me, tell, part, start_text, log, wrong)
                lo, end = places(t.ws, start_text, part)[0]
                now = "\n".join(t.ws.read(step["file"]).split("\n")[lo - 1:end])
                had, asked_ = was.count("\n") + 1, len([x for x in mine.split("\nGood to know:")[0].split("\n") if x.strip()])
                if not bad and go < 2 and now.count("\n") + 1 > 3 * had + 8 + 6 * asked_:
                    t.ws.restore(here)
                    bad = f"It writes much more than this place. The place has {had} lines, and there is {'one thing' if asked_ == 1 else str(asked_) + ' things'} to do. Leave out everything that wasn't asked for."
                if not bad and (twice := [w for w in remade(now, theirs) if w not in remade(was, theirs)]):  # made at another place: on one line, code takes it out
                    had = was.split("\n")
                    less = without_made(now, had, twice)
                    if less != now and not remade(less, twice):
                        t.put(step["file"], [(lo, lo + now.count("\n"), less)])
                        log.append({"tool": "Edit", "args": {"by": "code, made at another place"}, "told": "Taken out: " + ", ".join(twice)})
                        now = less
                if not bad and go < 2 and (twice := [w for w in remade(now, theirs) if w not in remade(was, theirs)]):
                    t.ws.restore(here)
                    bad = f"It makes {', '.join(twice)}. That is done at another place, leave it out here."
                elif not bad and (again := again_made(was, now, outside, made)) != now and coder_kt.open_ends(again) in (coder_kt.open_ends(now), coder_kt.open_ends(was)):
                    t.put(step["file"], [(lo, lo + now.count("\n"), again)])
                    log.append({"tool": "Edit", "args": {"by": "code, made twice"}, "told": "Taken out: " + " / ".join(x.strip() for x in now.split("\n") if x not in again.split("\n"))})
                    now = again
                if not bad and (less := built_again(was, now, outside)) != now and less.strip():
                    t.put(step["file"], [(lo, lo + now.count("\n"), less)])
                    log.append({"tool": "Edit", "args": {"by": "code, stands at another place"}, "told": "Taken out: " + " / ".join(x.strip() for x in now.split("\n") if x not in less.split("\n"))})
                    now = less
                if not bad and (same := same_head(was, now, mine)) != now:
                    t.put(step["file"], [(lo, lo + now.count("\n"), same)])
                    log.append({"tool": "Edit", "args": {"by": "code, stays as it was"}, "told": "As it was: " + " / ".join(x.strip() for x in same.split("\n") if x not in now.split("\n"))})
                    now = same
                if not bad and go < 2 and (no := forbidden(mine.split("\nGood to know:")[0], now, was)):
                    t.ws.restore(here)
                    bad = f"The step says to do it without {', '.join(no)}. Leave that out of the lines you change."
                if not bad and (same := miscopied(was, as_it_was(was, now, step["change"]), step["change"])) != now:
                    t.put(step["file"], [(lo, lo + now.count("\n"), same)])
                    log.append({"tool": "Edit", "args": {"by": "code, stays as it was"}, "told": "As it was: " + " / ".join(x.strip() for x in same.split("\n") if x not in now.split("\n"))})
                    now = same
                if not bad and (same := traded(was, now, mine)) != now:
                    t.put(step["file"], [(lo, lo + now.count("\n"), same)])
                    log.append({"tool": "Edit", "args": {"by": "code, turned around for nothing"}, "told": "As it was: " + " / ".join(x.strip() for x in same.split("\n") if x not in now.split("\n"))})
                    now = same
                if not bad and (less := unasked(was, copied(was, now, local, mine), mine)) != now:
                    t.put(step["file"], [(lo, lo + now.count("\n"), less)])
                    log.append({"tool": "Edit", "args": {"by": "code, not asked for"}, "told": "Taken out: " + " / ".join(x.strip() for x in now.split("\n") if x not in less.split("\n"))})
                    now = less
                if not bad and (gone := lost(was, now, t.ws.read(step["file"]))) and (back := put_back(was, now, gone)) != now:
                    # Told to keep such a line, the model drops it again. Code just puts it back.
                    t.put(step["file"], [(lo, lo + now.count("\n"), back)])
                    log.append({"tool": "Edit", "args": {"by": "code, lost lines", "lines": gone}, "told": "Put back."})
                    now = back
                elif not bad and go < 2 and (gone := missing("\n".join(re.sub(r"^\d+\. ", "", x) for x in mine.split("\nGood to know:")[0].split("\n")), now + "\n" + "\n".join(re.findall(r"^.*const val .*$", t.ws.read(step["file"]), re.M)))):
                    bad = "Not in it: " + ", ".join(n for _, ns in gone for n in ns) + "."
                    consts = "\n".join(re.findall(r"^.*const val .*$", t.ws.read(step["file"]), re.M))
                    want = "\n".join(re.sub(r"^\d+\. ", "", x) for x in mine.split("\nGood to know:")[0].split("\n"))
                    full = put_in(t, me, now, want, {n for _, ns in missing(want, "") for n in ns if n in consts})
                    if full != now and not missing(want, full + "\n" + consts) and coder_kt.open_ends(full) == coder_kt.open_ends(now) and t.put(step["file"], [(lo, lo + now.count("\n"), full)])[0]:
                        log.append({"tool": "Edit", "args": {"by": "put in"}, "told": bad})
                        now, bad = full, ""
                    else:
                        t.ws.restore(here)
                elif not bad and go < 1 and (gone := dropped(was, now, mine)):
                    t.ws.restore(here)
                    bad = "These lines are gone, and nobody asked for that. Keep them as they were: " + " / ".join(gone)
                if not bad or bad == SAME and go:
                    bad = ""
                    break
                wrong = note + f"\n\nAn earlier answer could not be used. {bad[:1500]}"
            if bad:
                break
            made += [r for r in now.split("\n") if r not in was.split("\n") and re.match(r"\s*(?:(?:\w+ )*(?:val|var|fun)\b|\w+: .*,$)", r)]
        if not bad:
            bad = t.builds()
            if not t.built[1] or mend_lines(t, me, step, more, bad, log):
                return True
            bad = "It did not build:\n" + bad[:1500]
        t.ws.restore(begin)
        note = f"\n\nAn earlier try at this step could not be used. {bad[:1800]}"
    t.ws.restore(before)
    return False


def one_step(t, llms, ask, log, step, start_text, more="", fixes=5, think=0):
    """Lets the models write a step until it builds. Returns what is still wrong, or ''. Every answer is written from a clean page and the code
    as it was: with its own wrong answer in front of it, a small model writes the same thing again. llms: who writes, one after the other."""
    before, note, bad = t.ws.snapshot(), "", ""
    if not step.get("insert"):
        less = by_itself(t, take_out(t, step, start_text, log), start_text, log)
        if less is not step and all(idle(x) for x in points(less["change"]).split("\n") if x):  # nothing is left for a model
            bad = t.builds()
            if not t.built[1] or mend_lines(t, llms[-1](), step, more, bad, log):
                return ""
            t.ws.restore(before)
        else:
            step = less
    begin = t.ws.snapshot()
    if step.get("made"):
        whole_ask, ready = ask, "\n\nDone already, so don't make it again, just use it: " + ", ".join(f"`{x.rstrip(',')}`" for x in step["made"][-8:]) + "."
        ask = lambda **k: whole_ask(**{**k, "todo": (k.get("todo") or points(step["change"])) + ("" if "Made already, outside" in (k.get("todo") or "") else ready)})
    here = places(t.ws, start_text, step)
    new = only_new(t, step, points(step["change"]), *here[0]) if len(here) == 1 and not step.get("insert") and step.get("change", "").strip() else None
    if new:
        for _ in range(2):
            if not put_new(t, llms[-1](), lambda **k: ask(**{"todo": points(step["change"]), **k}), new, log, note):
                bad = t.builds()
                if not t.built[1] or mend_lines(t, llms[-1](), step, more, bad, log):
                    return ""
                note = "\n\nAn earlier answer did not build:\n" + bad[:1200]
            t.ws.restore(begin)
        note = ""
    if len(here) > 1 and not step.get("insert") and all(hi - lo < 50 for lo, hi in here) and by_places(t, llms[-1](), ask, step, start_text, log, more):
        return ""
    if worth_splitting(step, "\n".join(t.ws.read(step["file"]).split("\n")[here[0][0] - 1:here[0][1]]) if len(here) == 1 else None) and by_edits(t, llms[-1](), step, start_text, log, more):
        return ""
    for go in range(fixes + 1):
        me = llms[min(go // 3, len(llms) - 1)]()
        wrong, same = note, 0
        for i in range(3):
            bad = one_answer(t, me, ask, step, start_text, log, wrong, think, strict=i < 2)  # the third time it may be right after all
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
            if not todo or one_answer(t, me, lambda **k: ask(**{**k, "todo": "Most of it is there already. Only this is still wrong:\n" + "\n".join(todo)}), step, start_text, log, "", think):
                break
        if not bad:
            bad = t.builds()
            if not t.built[1] or mend_lines(t, me, step, more, bad, log):
                return ""
            lines = dict.fromkeys(re.findall(r"^\s+\d+: (.+)$", bad, re.M))
            note = "\n\nAn earlier answer did not build. These lines were wrong, find another way for them:\n" + "\n".join(list(lines)[:4]) if lines else ""
        t.ws.restore(begin)
    t.ws.restore(before)
    return bad


def helps(t, step, shown):
    """What a step gets to see next to its place: the code of the names it needs, the names of icons, and how the app writes such things."""
    more = "\n" + draft.look_up(t.repo, step["also"]) + "\n" if step.get("also") else ""
    return more + icons(t.repo, step["goal"] + " " + step.get("change", "")) + used(t.repo, step, shown)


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


def mend(t, llms, job, plan, first, said, log, near=(), think=2000, quiet=None):
    """The whole change is in, and something in the app is not right: the bigger model finds the reason and says what to change, then that is
    a step like the others. Returns what is still wrong, or ''.
    quiet: what code noticed by reading only. It can be a false alarm, and then it goes in there instead of into the code."""
    maybe = quiet is not None and "mend" in guide.ON and said.startswith("It builds, but it is not finished: ")
    at = [(s["file"], *coder_kt.whole(t.ws.read(s["file"]), lo, hi)) for s in job["steps"] for lo, hi in places(t.ws, first[s["file"]], s)]
    at = [x for i, x in enumerate(at) if x not in at[:i]]
    changed = len(at)
    for f, a, b in near:  # maybe the plan never went where it happens
        if f not in first:
            first[f] = t.ws.read(f)
        lo, hi = places(t.ws, first[f], {"file": f, "lines": f"{a}-{b}"})[0]
        if not any(f == g and lo <= y and x <= hi for g, x, y in at):
            at.append((f, lo, hi))
    rows = {f: t.ws.read(f).split("\n") for f, _, _ in at}

    def went(f, lo, hi):
        """What stood there before the change and doesn't now: often it is the reason."""
        now = {x.strip() for x in rows[f][lo - 1:hi]}
        old = [x.strip() for s in job["steps"] if s["file"] == f for a, b in _spans(s["lines"]) if any(lo <= y and x <= hi for x, y in places(t.ws, first[f], {**s, "lines": f"{a}-{b}"}))
               for x in first[f].split("\n")[a - 1:b]]
        gone = [x for x in dict.fromkeys(old) if len(x) > 4 and x not in now and not x.startswith(("//", "*", "/*"))]
        return "\nThese lines stood there before and are gone or changed:\n```\n" + "\n".join(gone[:14]) + "\n```" if gone else ""

    code = "\n\n".join(f"PLACE {i}, {f}{' (not changed yet, runs at this touch)' if i > changed else ''}:\n```kotlin\n" + "\n".join(rows[f][lo - 1:hi]) + "\n```" + went(f, lo, hi) for i, (f, lo, hi) in enumerate(at, 1))
    never = []  # what the plan names and no new line has
    for s in job["steps"]:
        fresh = "\n".join(x for x in t.ws.read(s["file"]).split("\n") if x not in first[s["file"]].split("\n"))
        never += [f"- {x} Not in any new line: {', '.join(ns)}" for x, names in missing(s.get("change", ""), fresh) if (ns := [n for n in names if n not in first[s["file"]] or re.fullmatch(r"[\d.]+\.dp", n)])]
    if never:
        said = said[:4000] + "\n\nThe plan names these, and the new code doesn't have them. That may be the reason:\n" + "\n".join(never[:4])
    d = M.load(llms[-1]().chat([{"role": "user", "content": REPAIR.format(wish=job["wish"], plan="\n".join(f"{i}. {s['goal']} {s.get('change', '')}" for i, s in enumerate(job["steps"], 1)), said=said[:5000], code=code, others=", and others that run when he does this" if len(at) > changed else "") + (ALARM if maybe else "") + guide.add("mend")}], schema={**REPAIR_SCHEMA, "required": ["false_alarm", *REPAIR_SCHEMA["required"]], "properties": {"false_alarm": {"type": "boolean"}, **REPAIR_SCHEMA["properties"]}} if maybe else REPAIR_SCHEMA, max_tokens=900, think=think,
                               role="reason", temperature=0.6, effort="low")["content"])
    if isinstance(d, dict) and maybe and d.get("false_alarm"):
        quiet.append(said)
        return ""
    if not isinstance(d, dict) or not 1 <= d.get("place", 0) <= len(at):
        return "Nobody found the reason."
    f, lo, hi = at[d["place"] - 1]
    step = {"goal": d["why"], "file": f, "lines": f"{lo}-{hi}", "change": d["change"], "alone": True}
    more = used(t.repo, step, [(lo, hi)])
    ask = lambda **here: ASK.format(wish=f"His wish: {job['wish']}", n=len(job["steps"]) + 1, plan=plan + f"\n{len(job['steps']) + 1}. Put right what is still wrong.", k=len(job["steps"]) + 1,
                                    goal=d["why"], **{"more": more, "todo": points(d["change"]), **here})
    return one_step(t, llms, ask, log, step, t.ws.read(f), more, fixes=2)


def carry_out(job, t, llms, log, skip=False, enough=None):
    """All steps of a plan, one after the other. Returns (what is still wrong or '', the files as they were, the plan as text).
    skip: a step that never builds is left out, as long as another one does. A plan that Sema made may have steps that nobody needs.
    enough: looks at the app after each step. When it is right already, the steps that are left would only make it worse."""
    plan = "\n".join(f"{i}. {s['goal']}" for i, s in enumerate(job["steps"], 1))
    first, lost = {s["file"]: t.ws.read(s["file"]) for s in job["steps"]}, []
    job = {**job, "steps": [s if s.get("insert") else {**s, "lines": ", ".join(f"{a}-{b}" for a, b in sorted({coder_kt.whole(first[s["file"]], *x) for x in _spans(s["lines"])}))} for s in job["steps"]]}
    for s in job["steps"]:  # no other step ends right above it, so what is new there is its own
        s["alone"] = not any(a <= lo - 1 <= b for o in job["steps"] if o is not s and o["file"] == s["file"] for lo, _ in _spans(s["lines"]) for a, b in _spans(o["lines"]))
    later = []

    def do(k, s, **how):
        more = helps(t, s, places(t.ws, first[s["file"]], s))
        ask = lambda **here: ASK.format(wish=f"His wish: {job['wish']}", n=len(job["steps"]), plan=plan, k=k, goal=s["goal"], **{"more": more, "todo": points(s.get("change", "")), **here})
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


def pieces(was, now):
    """What changed in a file, piece by piece: [(the edit that puts the old lines back, the new lines)]. Without comments and imports."""
    a, b, out = was.split("\n"), now.split("\n"), []
    code = lambda rows: [x for x in rows if x.strip() and not x.strip().startswith(("//", "*", "/*", "import "))]
    for tag, i, j, k, l in difflib.SequenceMatcher(None, a, b, autojunk=False).get_opcodes():
        if tag == "equal" or not code(a[i:j]) and not code(b[k:l]):
            continue
        if k == l:  # lines went: they come back in front of the line that stands there now
            if k < len(b):
                out.append(((k + 1, k + 1, "\n".join(a[i:j] + [b[k]])), []))
        else:
            out.append(((k + 1, l, "\n".join(a[i:j])), b[k:l]))
    return out


def undo(t, job, first, old, log, left, most=5):
    """Something that always went right goes wrong now, so a new piece of code breaks it. Code takes each piece out alone and uses the app again:
    when everything holds without a piece, nobody asked for it. Returns what is still odd then ('' is best), or None when no piece helps.
    left: how many things were wrong before."""
    here, asked = t.ws.snapshot(), set(re.findall(r"[A-Za-z_]\w{2,}", " ".join(s["goal"] + " " + s.get("change", "") for s in job["steps"]))) - COMMON
    every = [(f, e, new) for f in dict.fromkeys(s["file"] for s in job["steps"]) for e, new in pieces(first[f], t.ws.read(f))]
    # First the pieces that are only new and have the fewest words of the plan in them.
    every.sort(key=lambda x: (bool(x[1][2]), len(asked & set(re.findall(r"[A-Za-z_]\w{2,}", "\n".join(x[2])))) / (len(x[2]) + 1)))
    best = None
    for f, edit, new in every[:most]:
        t.ws.restore(here)
        if not t.put(f, [edit])[0]:
            continue
        t.builds()
        if t.built[1]:
            continue
        fine, all_, _ = jobs.run(job, t.ws.work, old)
        if fine < all_ or not t.check()[0]:
            continue
        odd = jobs.closer(job, t.ws.work, old)
        n = len(re.findall(r"^- ", odd, re.M))
        if n < (best[0] if best else left):
            best = (n, odd, t.ws.snapshot(), new)
        if not n:
            break
    if not best:
        t.ws.restore(here)
        return None
    t.ws.restore(best[2])
    log.append({"tool": "Edit", "args": {"by": "code, nobody asked for it"}, "told": "Taken out: " + " / ".join(x.strip() for x in best[3])[:1500]})
    return best[1]


def work(job, task, ws, start, llms, old, log, out, most=6, repairs=2):
    """Returns True when every test of the job holds and the app's own tests too."""
    wrong = jobs.problems(job)
    if wrong:
        raise ValueError("The job can't be done like this: " + " ".join(wrong))
    out["rounds"], best, spare = [], (-1, None), None
    for n in range(most):
        ws.restore(start)
        rec = {"n": n + 1, "steps": "", "tests": []}
        out["rounds"].append(rec)
        t, good, tried = coder.Try(task, ws, None, log, old=old), None, False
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
                    odd = jobs.closer(job, ws.work, old)
                    log.append({"tool": "closer look", "args": {}, "told": odd or "nothing odd"})
                    if odd and not tried:
                        tried, less = True, undo(t, job, first, old, log, len(re.findall(r"^- ", odd, re.M)))
                        odd = odd if less is None else less
                    if not odd:
                        out["works"] = True
                        return True
                    count = len(re.findall(r"^- ", odd, re.M))
                    if not spare or count < spare[0]:
                        spare = (count, ws.snapshot(), odd)
                    good = ws.snapshot()
                    if r == repairs or mend(t, llms, job, plan, first, odd, log, think=1000 * r):
                        ws.restore(good)
                        break
                    continue
                said = report[:3000]
            log.append({"tool": "job tests", "args": {"hold": fine, "of": all_}, "told": said})
            rec["tests"].append([fine, all_, said[:2000]])
            if good:  # what should have made it better made it worse
                ws.restore(good)
                break
            if fine > best[0]:
                best = (fine, ws.snapshot())
            if not tried and all("like in the old app" in x for x in re.split(r"^- ", said, flags=re.M)[1:]) and fine < all_ and said.startswith("- "):
                tried, less = True, undo(t, job, first, old, log, 99)
                if less is not None:
                    continue
            if r == repairs:
                break
            if mend(t, llms, job, plan, first, said, log, think=1000 * r):  # at first without long thinking: on the phone that takes minutes, and often the reason is plain
                ws.restore(best[1])  # a repair that doesn't build is thrown away
        rec["diff"] = ws.diff()[:9000]
        if spare and n:  # right by every test, only a closer look finds something: one fresh start is worth a try, more isn't
            break
    if spare:
        ws.restore(spare[1])
        out["works"], out["odd"] = True, spare[2][:1500]
        return True
    if best[1]:
        ws.restore(best[1])
    out["works"] = False
    return False
