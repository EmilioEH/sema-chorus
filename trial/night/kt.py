"""Reads Kotlin well enough to help a small model: what is declared where, and is the file still whole.

Plain text work, no compiler. It runs the same on a phone.
"""
import re

_DECL = re.compile(
    r"^(?P<indent>[ \t]*)(?:(?:@\w+(?:\([^)\n]*\))?\s+)*)"
    r"(?:(?:public|private|internal|protected|override|open|abstract|sealed|data|inline|value|suspend|operator|infix|tailrec|"
    r"const|lateinit|inner|enum|annotation|companion|external|actual|expect|vararg|noinline|crossinline|fun(?=\s+interface))\s+)*"
    r"(?P<kind>fun|class|object|interface|val|var|typealias)\s+"
    r"(?:<[^>\n]*>\s*)?(?:(?P<recv>[\w.<>?, ]+?)\.)?(?P<name>`[^`]+`|\w+)")
_CONT_START = re.compile(r"^\s*(\.|\?\.|\?:|=|\{|\)|&&|\|\||:|else\b|->)")
_CONT_END = re.compile(r"(=|,|\(|\{|&&|\|\||\?:|->|\+|-|\*|:)\s*$")


def blank(text):
    """The same text with comments and strings replaced by spaces, so brackets can be counted."""
    out, i, n = list(text), 0, len(text)

    def wipe(a, b):
        for k in range(a, min(b, n)):
            if out[k] != "\n":
                out[k] = " "

    def string(i, triple):
        """Wipes a string from its opening quote, but keeps ${ } code inside it. Returns where it ends."""
        q = 3 if triple else 1
        wipe(i, i + q)
        i += q
        while i < n:
            if triple and text.startswith('"""', i):
                while text.startswith('"', i + 3):
                    out[i] = " "
                    i += 1
                wipe(i, i + 3)
                return i + 3
            if not triple and text[i] == '"':
                out[i] = " "
                return i + 1
            if not triple and text[i] == "\n":
                return i
            if not triple and text[i] == "\\":
                wipe(i, i + 2)
                i += 2
                continue
            if text.startswith("${", i):
                wipe(i, i + 1)
                depth, i = 0, i + 1
                i = code(i, True)
                continue
            if out[i] != "\n":
                out[i] = " "
            i += 1
        return i

    def code(i, inside):
        depth = 0
        while i < n:
            c = text[i]
            if text.startswith("//", i):
                j = text.find("\n", i)
                j = n if j < 0 else j
                wipe(i, j)
                i = j
            elif text.startswith("/*", i):
                level, j = 1, i + 2
                while j < n and level:
                    if text.startswith("/*", j):
                        level, j = level + 1, j + 2
                    elif text.startswith("*/", j):
                        level, j = level - 1, j + 2
                    else:
                        j += 1
                wipe(i, j)
                i = j
            elif text.startswith('"""', i):
                i = string(i, True)
            elif c == '"':
                i = string(i, False)
            elif c == "'":
                j = i + 1
                while j < n and text[j] not in "'\n":
                    j += 2 if text[j] == "\\" else 1
                wipe(i, j + 1)
                i = j + 1
            else:
                if inside:
                    if c == "{":
                        depth += 1
                    elif c == "}":
                        depth -= 1
                        if depth == 0:
                            return i + 1
                i += 1
        return i

    code(0, False)
    return "".join(out)


def bracket_problem(text):
    """None when every bracket has its partner, or a plain sentence that says where it goes wrong."""
    pairs, stack, line = {")": "(", "]": "[", "}": "{"}, [], 1
    for c in blank(text):
        if c == "\n":
            line += 1
        elif c in "([{":
            stack.append((c, line))
        elif c in ")]}":
            if not stack:
                return f"line {line} closes a '{c}' that was never opened"
            o, at = stack.pop()
            if o != pairs[c]:
                return f"the '{o}' opened on line {at} is closed by a '{c}' on line {line}"
    if stack:
        o, at = stack[-1]
        return f"the '{o}' opened on line {at} is never closed"
    return None


def open_ends(text):
    """What a piece of code leaves open: (the closers without an opener, the openers without a closer). ("", "") for a whole piece."""
    shut, stack = [], []
    for c in blank(text):
        if c in "([{":
            stack.append(c)
        elif c in ")]}":
            if stack:
                stack.pop()
            else:
                shut.append(c)
    return "".join(shut), "".join(stack)


def same_ends(new, old):
    """A small model that writes a place anew likes to close everything at its end, also what goes on below. The brackets of the old place say
    where it has to stop. Returns the new text, put right when only closers at its end are too many or too few."""
    want = open_ends(old)
    if open_ends(new) == want:
        return new
    rows = new.rstrip("\n").split("\n")
    for k in range(1, len(rows)):
        if rows[-k].strip() and not re.fullmatch(r"[)}\],;\s]+", rows[-k]):
            break
        if open_ends("\n".join(rows[:-k])) == want:
            return "\n".join(rows[:-k])
    shut, left = open_ends(new)
    if shut == want[0] and left.startswith(want[1]) and 0 < len(left) - len(want[1]) <= 4:
        more, depth = left[len(want[1]):], len(re.match(r"\s*", old.rstrip("\n").split("\n")[-1])[0])
        out = "\n".join(rows) + "".join("\n" + " " * (depth + 4 * i) + {"(": ")", "[": "]", "{": "}"}[c] for i, c in list(enumerate(more))[::-1])
        if open_ends(out) == want:
            return out
    return new


def typed_again(rows, line, show, code):
    """Asked for new lines in front of [line] only, a model types the lines above once more with the new ones among them. Fine when every old line is
    still there, in its order. Returns (first line, last line, the code) for an edit, or None."""
    def plain(x):
        return x.strip() if not x.strip().startswith(("//", "*", "/*")) else ""
    new = [plain(x) for x in code.split("\n")]
    first = next((x for x in new if len(x) > 3), None)
    starts = [i for i in range(max(0, line - 1 - show), line - 1) if plain(rows[i]) == first]
    if len(starts) != 1:
        return None
    at, last, j = starts[0], None, 0
    for i in range(at, min(len(rows), line + 6)):
        r = plain(rows[i])
        if not r:
            continue
        if i >= line and not any(len(x) > 3 for x in new[j:]):
            break
        k = next((n for n in range(j, len(new)) if new[n] == r), None)
        if k is None:
            break
        j, last = k + 1, i
    if last is None or last < line - 2 or line - 1 - at < 3 or any(len(x) > 3 for x in new[j:]) or open_ends(code) != open_ends("\n".join(rows[at:last + 1])):
        return None
    while at and rows[at - 1].strip().startswith(("//", "*", "/*")) and code.lstrip().startswith(("//", "*", "/*")):
        at -= 1
    return at + 1, last + 1, code


def empty_boxes(before, after):
    """A Box without { } takes a modifier and nothing else: contentAlignment there doesn't compile, and there is no content to align."""
    old = set(before.split("\n"))
    for _ in range(6):
        bare = blank(after)
        for m in re.finditer(r"(?<![\w.])Box\(", bare):
            depth, end = 0, None
            for i in range(m.end() - 1, len(bare)):
                depth += (bare[i] in "([{") - (bare[i] in ")]}")
                if depth == 0:
                    end = i
                    break
            if end is None or re.match(r"\s*\{", bare[end + 1:]) or re.search(r"\bcontent\s*=", bare[m.end():end]):
                continue
            gone = re.search(r"\n[ \t]*contentAlignment = Alignment\.\w+,?(?=\n)", after[m.end():end + 1])
            if gone and (gone[0].strip("\n") not in old or after[m.start():end + 1] not in before):
                after = after[:m.end() + gone.start()] + after[m.end() + gone.end():]
                break
        else:
            return after
    return after


def hoist_consts(before, after):
    """A new `const val` inside of a function or between its parameters can't be there. It goes on a line of its own in front of the outermost function."""
    had = set(re.findall(r"\bconst val (\w+)", before))
    for _ in range(4):
        rows, bare = after.split("\n"), blank(after).split("\n")
        stack, hit = [], None
        for i, row in enumerate(bare):
            m = re.match(r"\s*(?:\w+ )*const val (\w+)\b", row)
            if m and m[1] not in had and stack and not (stack[-1][0] == "{" and re.search(r"\bobject\b", bare[stack[-1][1]])):
                hit = (i, m[1], stack[0][1])
                break
            for c in row:
                if c in "([{":
                    stack.append((c, i))
                elif c in ")]}" and stack:
                    stack.pop()
        if not hit:
            return after
        i, name, top = hit
        line, rest = rows[i].strip().rstrip(","), rows[:i] + rows[i + 1:]
        if not any(j != i and re.match(rf"(?:\w+ )*const val {name}\b", r) for j, r in enumerate(bare)):
            d = next((d for d in declarations("\n".join(rest)) if not d["in"] and d["start"] - 1 <= top <= d["end"]), None)
            at = d["start"] - 1 if d else top
            rest[at:at] = [line, ""]
        after = "\n".join(rest)
    return after


def without_copies(new, old, above, below):
    """The answer without lines copied from right above or right below the place, when that makes its brackets fit those of the old place."""
    want, rows = open_ends(old), new.split("\n")
    if open_ends(new) == want:
        return new
    up, down = [[r.strip() for r in x if r.strip()] for x in (above, below)]
    say = [i for i, r in enumerate(rows) if r.strip()]
    heads = [0] + [k for k in range(1, len(up) + 1) if [rows[i].strip() for i in say[:k]] == up[-k:]]
    tails = [0] + [k for k in range(1, len(down) + 1) if [rows[i].strip() for i in say[-k:]] == down[:k]]
    for a in sorted(heads, reverse=True):
        for b in sorted(tails, reverse=True):
            if a + b and a + b < len(say):
                out = "\n".join(rows[say[a]:say[len(say) - b - 1] + 1])
                if open_ends(out) == want:
                    return out
    return new


def around(rows, line):
    """The name of the function that a line stands in, or that begins right there, or ''."""
    d = [d for d in declarations("\n".join(rows)) if d["kind"] == "fun" and d["start"] <= line <= d["end"]]
    return d[-1]["name"] if d else ""


def whole(text, lo, hi, most=50):
    """A place that begins or ends in the middle of a short function becomes the whole function: that is easier to write anew than a part with open brackets."""
    rows = text.split("\n")
    if open_ends("\n".join(rows[lo - 1:hi])) == ("", ""):
        return lo, hi
    for d in declarations(text):
        if d["kind"] == "fun" and d["start"] <= hi <= d["end"] and d["end"] - d["start"] < most and \
                (d["start"] <= lo or all(re.fullmatch(r"[\s)}\],;]*", r) for r in rows[lo - 1:d["start"] - 1])):
            return d["start"], d["end"]
    return lo, hi


def declarations(text):
    """Every fun, class, object, val and var that is not inside a function body: name, kind, first and last line (1-based)."""
    lines, bare = text.split("\n"), blank(text).split("\n")
    out, stack = [], []  # stack holds (last line, kind) of the declarations we are inside
    for i, row in enumerate(bare):
        while stack and i + 1 > stack[-1][0]:
            stack.pop()
        m = _DECL.match(row)
        if not m or any(k in ("fun", "val", "var") for _, k, _ in stack):
            continue
        name, kind = m.group("name").strip("`"), m.group("kind")
        end = _end_of(bare, i)
        start = i
        while start > 0:
            up = lines[start - 1].strip()
            if up.startswith(("@", "*", "/**", "*/", "//")) or up.endswith("*/"):
                start -= 1
            else:
                break
        out.append({"name": name, "kind": kind, "recv": (m.group("recv") or "").strip(), "in": ".".join(n for _, _, n in stack),
                    "doc": _doc(lines[start:i]), "start": start + 1, "line": i + 1, "end": end + 1,
                    "sig": _signature(lines, bare, i)})
        if end > i:
            stack.append((end + 1, kind, name))
    return out


def _end_of(bare, i):
    depth = 0
    for j in range(i, len(bare)):
        for c in bare[j]:
            if c in "([{":
                depth += 1
            elif c in ")]}":
                depth -= 1
                if depth < 0:  # a parameter: the bracket around it closes here
                    return max(i, j - 1)
        if depth <= 0:
            nxt = next((bare[k] for k in range(j + 1, min(j + 4, len(bare))) if bare[k].strip()), "")
            if _CONT_END.search(bare[j]) or _CONT_START.match(nxt):
                continue
            return j
    return len(bare) - 1


def _doc(lines):
    text = " ".join(re.sub(r"^\s*(/\*\*?|\*/|\*|//+)\s?|\s*\*/\s*$", "", l) for l in lines if not l.strip().startswith("@")).strip()
    text = re.sub(r"\s+", " ", text)
    m = re.match(r"(.+?[.!?])(\s|$)", text)
    return (m.group(1) if m else text)[:140]


def _signature(lines, bare, i):
    """The first line, or all of the parameters when they run over several lines."""
    depth, got = 0, []
    for j in range(i, min(i + 40, len(lines))):
        got.append(lines[j].strip())
        depth += sum(c in "([" for c in bare[j]) - sum(c in ")]" for c in bare[j])
        if depth <= 0:
            break
    sig = re.sub(r"\s+", " ", " ".join(got))
    return sig.rstrip(" {")[:400]


def imports(text):
    """[(line number, full name, simple name)]"""
    out = []
    for n, l in enumerate(text.split("\n"), 1):
        m = re.match(r"\s*import\s+([\w.`]+(?:\.\*)?)(?:\s+as\s+(\w+))?\s*$", l)
        if m:
            out.append((n, m.group(1), m.group(2) or m.group(1).rsplit(".", 1)[-1]))
    return out


def package(text):
    m = re.search(r"^\s*package\s+([\w.]+)", text, re.M)
    return m.group(1) if m else ""


def tidy_imports(text):
    """Removes imports that are there twice, and moves stray ones up to the others. Returns (text, how many went)."""
    lines, seen, gone, stray, last = text.split("\n"), set(), 0, [], None
    keep = []
    body = False
    for l in lines:
        m = re.match(r"\s*import\s+[\w.`]+(\.\*)?(\s+as\s+\w+)?\s*$", l)
        if m:
            key = re.sub(r"\s+", " ", l.strip())
            if key in seen:
                gone += 1
                continue
            seen.add(key)
            if body:
                stray.append(l.strip())
                continue
            keep.append(l)
            last = len(keep)
            continue
        if l.strip() and not re.match(r"\s*(package\b|@file:|//|/\*|\*)", l) and last is not None:
            body = True
        keep.append(l)
    if stray and last is not None:
        keep[last:last] = stray
    return "\n".join(keep), gone


def add_import(text, full):
    lines = text.split("\n")
    at = [n for n, _, _ in imports(text)]
    if any(f == full for _, f, _ in imports(text)):
        return text
    if at:
        spot = next((n for n, f, _ in imports(text) if f > full), at[-1] + 1)
        lines.insert(spot - 1, f"import {full}")
    else:
        pk = next((i for i, l in enumerate(lines) if l.startswith("package ")), -1)
        lines[pk + 1:pk + 1] = ["", f"import {full}"]
    return "\n".join(lines)


def names_used(text):
    """Names in the code that are not reached through a dot, plus names called after a dot (Kotlin extensions need imports)."""
    code = re.sub(r"^\s*(import|package)\b.*$", "", blank(text), flags=re.M)
    free = set(re.findall(r"(?<![\w.`])([A-Za-z_]\w*)", code))
    ext = set(re.findall(r"\.\s*([a-z]\w*)\s*[({]", code)) | set(re.findall(r"\.(dp|sp|em)\b", code))
    return free, ext
