"""What a plan says so exactly that code can write it by itself: a constant or a setting under another one, a parameter, an argument, a value
that is made in a new way. No model has to type these, so none of them can go wrong. And where in a file a sentence of a plan belongs."""
import re

from . import kt

DECL = r"(?:(?:private|internal|public|const|override|lateinit|protected) )*(?:val|var) (\w+)\b"
TICK = r"`([^`\n]+)`"


def _balanced(code):
    return "\n" not in code and kt.bracket_problem(code) is None and kt.open_ends(code) == ("", "") and code.count('"') % 2 == 0


def _pieces(text):
    """The whole text cut at its commas, but not inside of brackets or words in quotes: [(start, end)]."""
    out, depth, start, quoted = [], 0, 0, False
    for i, c in enumerate(text):
        if c == '"' and text[i - 1:i] != "\\":
            quoted = not quoted
        elif quoted:
            continue
        elif c in "([{":
            depth += 1
        elif c in ")]}":
            depth -= 1
        elif c == "," and depth == 0:
            out.append((start, i))
            start = i + 1
    return out + [(start, len(text))]


def _brackets(text, at):
    """Where the bracket that opens at [at] closes."""
    bare, depth = kt.blank(text), 0
    for i in range(at, len(bare)):
        if bare[i] in "([{":
            depth += 1
        elif bare[i] in ")]}":
            depth -= 1
            if depth == 0:
                return i
    return None


def made_at(text, name, near=0):
    """The only line that makes this name, all of it on one line: (line number from 0, line), or None. near: with several, the one in the piece of the file around that line."""
    hits = [(i, r) for i, r in enumerate(text.split("\n")) if re.match(rf"\s*(?:@\w+(?:\([^)]*\))? )*{DECL.replace('(' + chr(92) + 'w+)', re.escape(name))}", r)]
    if len(hits) > 1 and near and (d := next((d for d in kt.declarations(text) if not d["in"] and d["start"] <= near <= d["end"]), None)):
        hits = [h for h in hits if d["start"] <= h[0] + 1 <= d["end"]]
    return hits[0] if len(hits) == 1 and kt.open_ends(hits[0][1]) == ("", "") and not hits[0][1].rstrip().endswith((",", "=", "by", "?:", "(")) else None


def _list_end(text, open_):
    """How to put one more thing at the end of the brackets that open here: (where, what comes before it, what comes after it)."""
    close = _brackets(text, open_)
    if close is None:
        return None
    inside = text[open_ + 1:close]
    if not inside.strip():
        return (open_ + 1, "", "") if "\n" not in inside else None
    pieces = [(a, b) for a, b in _pieces(kt.blank(inside)) if inside[a:b].strip()]
    last = pieces[-1]
    end = open_ + 1 + last[0] + len(inside[last[0]:last[1]].rstrip())
    if "\n" in inside[:1] or inside.lstrip(" ").startswith("\n"):  # each on a line of its own
        rows = [r for r in inside.split("\n") if r.strip()]
        dent = re.match(r"\s*", rows[0])[0]
        comma = text[end:end + 1] == ","
        return end + comma, ("" if comma else ",") + "\n" + dent, ","
    return end, ", ", ""


def add_parameter(text, fun, code):
    """fun gets one more parameter, the last one. When its last one is a block without a value of its own, before that one."""
    hits = [m for m in re.finditer(rf"\bfun (?:<[^>]*> )?(?:\w+\.)?{re.escape(fun)}\s*\(", kt.blank(text))]
    name = re.match(r"(\w+)\s*:", code)
    if len(hits) != 1 or not name or not _balanced(code):
        return None
    open_ = hits[0].end() - 1
    close = _brackets(text, open_)
    inside = text[open_ + 1:close]
    pieces = [(a, b) for a, b in _pieces(kt.blank(inside)) if inside[a:b].strip()]
    if any(re.match(rf"\s*(?:/\*.*?\*/\s*)?(?:@\w+ )?{name[1]}\s*:", inside[a:b], re.S) for a, b in pieces):
        return None
    if pieces and "->" in (p := inside[pieces[-1][0]:pieces[-1][1]]) and "=" not in p.replace("->", ""):
        at = open_ + 1 + pieces[-1][0]
        lead = re.match(r"\s*", p)[0]
        return text[:at] + lead + code + "," + (lead if "\n" in lead else " ") + text[at:].lstrip(" \n") if "\n" in lead or len(pieces) == 1 else text[:at] + " " + code + "," + text[at:]
    spot = _list_end(text, open_)
    return text[:spot[0]] + spot[1] + code + spot[2] + text[spot[0]:] if spot else None


def add_argument(text, call, code):
    """The only call of that name gets one more argument, by its name."""
    bare = kt.blank(text)
    hits = [m for m in re.finditer(rf"(?<![\w.]){re.escape(call)}\s*\(", bare) if not re.search(r"\bfun (?:<[^>]*> )?(?:\w+\.)?$|\bclass $", bare[:m.start()])]
    name = re.match(r"(\w+)\s*=(?!=)", code)
    if len(hits) != 1 or not name or not _balanced(code):
        return None
    open_ = hits[0].end() - 1
    inside = text[open_ + 1:_brackets(text, open_)]
    if any(re.match(rf"\s*{name[1]}\s*=(?!=)", inside[a:b]) for a, b in _pieces(kt.blank(inside))):
        return None
    spot = _list_end(text, open_)
    return text[:spot[0]] + spot[1] + code + spot[2] + text[spot[0]:] if spot else None


def add_beside(text, name, code, above=False, near=0):
    """A line that makes something, right under or above the line that makes [name], as deep as that one."""
    at, new = made_at(text, name, near), re.match(DECL, code)
    if not at or not new or not _balanced(code) or made_at(text, new[1]):
        return None
    rows, i = text.split("\n"), at[0]
    line = re.match(r"\s*", at[1])[0] + code
    if above:
        while i and rows[i - 1].strip().startswith(("//", "*", "/*", "@")):
            i -= 1
        return "\n".join(rows[:i] + [line] + rows[i:])
    return "\n".join(rows[:i + 1] + [line] + rows[i + 1:])


def add_on_top(text, line, code):
    """A line that makes something, outside of everything: in front of what stands around that line."""
    new = re.match(DECL, code)
    if not new or not _balanced(code) or re.search(rf"^(?:\w+ )*va[lr] {new[1]}\b", text, re.M):
        return None
    rows = text.split("\n")
    d = next((d for d in kt.declarations(text) if not d["in"] and d["start"] <= line <= d["end"]), None)
    if not d:
        return None
    return "\n".join(rows[:d["start"] - 1] + [code, ""] + rows[d["start"] - 1:])


def make_anew(text, name, code):
    """The line that makes [name] reads like this now."""
    at, new = made_at(text, name), re.match(DECL, code)
    if not at or not new or new[1] != name or not _balanced(code):
        return None
    rows = text.split("\n")
    rows[at[0]] = re.match(r"\s*", at[1])[0] + code
    return "\n".join(rows)


CODE = rf"(?:{TICK}|((?:(?:private|internal|const) )+va[lr] \w+(?:: [\w<>?]+)? = (?:\"[^\"]*\"|[\w.]+)))"
NEW = r"(?:a|an|one|two|three)?\s*(?:more |new |last |other |extra )*"


def _params(said):
    """`a: B = c` and `d: E`, with or without the ticks."""
    ticks = re.findall(TICK, said)
    if ticks:
        return ticks if re.fullmatch(rf"[\s,:]*(?:{TICK}[\s,]*(?:and )?)+", said) else []
    out = [x.strip().rstrip(",") for x in re.split(r",? and (?=\w+: )|, (?=\w+: )", said)]
    return out if all(re.fullmatch(r"\w+: (?:[A-Z][\w<>?.]*|\([^()]*\) -> \w+\??|\(\([^()]*\) -> \w+\)\?)(?: = .+)?", x) and _balanced(x) for x in out) else []


def _clause(text, line, s):
    """One thing that a sentence says to do. Returns the new text, or None when a model has to do it."""
    s = s.strip().rstrip(".,;")
    if m := re.fullmatch(rf"(?:right |directly |just )?(under|below|after|behind|above|before) (?:the \w+ |var |val )?`?(\w+)`?,? (?:add|put|write|insert) (?:the |a |another )?(?:new )?(?:line |constant |setting |key )?{CODE}", s, re.I):
        return add_beside(text, m[2], m[3] or m[4], m[1].lower() in ("above", "before"))
    if m := re.fullmatch(rf"(?:add|put|write|insert) (?:the |a |another )?(?:new )?(?:line |constant |setting |key )?{CODE} (?:right |directly |just )?(under|below|after|behind|above|before) (?:the \w+ |var |val )?`?(\w+)`?", s, re.I):
        return add_beside(text, m[4], m[1] or m[2], m[3].lower() in ("above", "before"))
    if m := re.fullmatch(rf"add (?:a |the )?(?:new )?top[- ]level (?:constant )?{CODE}", s, re.I):
        return add_on_top(text, line, m[1] or m[2])
    if (m := re.fullmatch(rf"give `?(\w+)`? {NEW}parameters?:? (.+)", s, re.I)) or (m := re.fullmatch(rf"add {NEW}parameters? (?:at the end of|to|to the end of) `?(\w+)`?:? (.+)", s, re.I)):
        new = _params(m[2])
        for code in new:
            text = text and add_parameter(text, m[1], code)
        return text if new else None
    if (m := re.fullmatch(rf"(?:and )?pass (?:it|them|this) (?:on )?to `?(\w+)`? as {TICK}", s, re.I)) or (m := re.fullmatch(rf"where `?(\w+)`? is called,? (?:pass|add) {TICK}", s, re.I)):
        return add_argument(text, m[1], m[2])
    if m := re.fullmatch(rf"pass {TICK} (?:on )?to `?(\w+)`?", s, re.I):
        return add_argument(text, m[2], m[1])
    if (m := re.fullmatch(rf"make `?(\w+)`? (?:a |an )?(?:plain |simple |normal )?{TICK}(?: instead of [^.`]*?)?(?:, so\b.*)?", s, re.I)):
        return make_anew(text, m[1], m[2])
    return None


def _code_at(s, i):
    """Where a piece of code that begins at i ends: a name with its dots, brackets and the block behind it."""
    m = re.compile(r"-?[A-Za-z_\d][\w.]*").match(s, i)
    if not m:
        return None
    end = m.end() - (s[m.end() - 1] == ".")
    while end < len(s):
        k = end + 1 if s[end:end + 2] in (" {",) else end
        if s[k:k + 1] in ("(", "[", "{"):
            deep = 0
            for j in range(k, len(s)):
                deep += (s[j] in "([{") - (s[j] in ")]}")
                if not deep:
                    break
            if deep:
                return None
            end = j + 1
        elif m := re.compile(r"\??\.[A-Za-z_]\w*").match(s, end):
            end = m.end()
        else:
            break
    return end


def _once(text, code):
    """Where this code stands, when it stands there only once: (from, to), or None."""
    hits = list(re.finditer(r"(?<![\w.])" + re.escape(code) + (r"(?!\w)" if code[-1:].isalnum() else ""), text))
    return hits[0].span() if len(hits) == 1 else None


IN = r"(?:in (?:the )?[^,;]+, )?"


def _plain(text, s, line=0):
    """A whole sentence that gives its code without any ticks: one thing instead of another, one call before another, a parameter, an argument,
    a line next to another. Returns the new text or None."""
    s = re.sub(r",? (?:because|since) [^`]*$", "", re.sub(r"`", "", s).strip().rstrip("."))
    if m := re.match(IN + r"(?:call|use|write|put|show|pass|set) (?=\S)", s, re.I):
        a = _code_at(s, m.end())
        if a and (k := re.compile(r" instead of (?=\S)").match(s, a)) and (b := _code_at(s, k.end())) and re.fullmatch(r"(?: as now)?", s[b:]):
            new, old = s[m.end():a], s[k.end():b]
            at = _once(text, old) if re.search(r"[(.]", old) else None
            return text[:at[0]] + new + text[at[1]:] if at else None
    if m := re.match(IN + r"first call (?=\S)", s, re.I):
        a = _code_at(s, m.end())
        if a and (k := re.compile(r",? and then (?:call )?(?=\S)").match(s, a)) and (b := _code_at(s, k.end())) and re.fullmatch(r"(?: as (?:now|before|today))?", s[b:]):
            new, old = s[m.end():a], s[k.end():b]
            at = _once(text, old) if "(" in old and "(" in new else None
            if not at:
                return None
            begin, end = text.rfind("\n", 0, at[0]) + 1, (text + "\n").index("\n", at[1])
            line = text[begin:end]
            dent = re.match(r"\s*", line)[0]
            if line.strip() == old:
                return text[:begin] + dent + new + "\n" + text[begin:]
            if re.fullmatch(r"\s*[^{}]+ -> " + re.escape(old), line):
                head = line[:-len(old)]
                return text[:begin] + f"{head}{{\n{dent}    {new}\n{dent}    {old}\n{dent}}}" + text[end:]
            return None
    if (m := re.fullmatch(r"in the (?:function )?(?:line|head|signature) of (\w+), add (?:a |the )?(?:new )?(?:last )?parameter (\w+: .+?)(?: after \w+)?", s, re.I)) and _balanced(m[2]):
        return add_parameter(text, m[1], m[2])
    if (m := re.fullmatch(r"in the call of (\w+), (?:add|pass) (?:the |an )?(?:argument )?(\w+ = .+?)(?: after [\w.]+(?:\([^()]*\))?)?", s, re.I)) and _balanced(m[2]):
        return add_argument(text, m[1], m[2])
    if m := re.fullmatch(IN + r"(?:right |just )?(?:next to|under|below|after) (?:the )?(?:line )?(?:val |var )?(\w+), add ((?:val|var) \w+ .+)", s, re.I):
        return add_beside(text, m[1], m[2], near=line)
    return None


CONST = re.compile(r"(?:the |a )?new (?:private |String |Int )?const(?:ant)? `?([A-Z][A-Z0-9]*_[A-Z0-9_]+)`?,? with the value `?(\"[^\"\n]*\"|-?\d[\w.]*)`?", re.I)


def do(text, line, sentence):
    """What code can do of one sentence. line: where the step works, for what belongs outside of everything. Returns (new text, the sentence with what
    is left of it or '')."""
    if (m := CONST.search(sentence)) and not re.search(rf"\b{m[1]}\b", text):
        rows = text.split("\n")
        same = [i for i, r in enumerate(rows) if re.match(rf"\s*(?:\w+ )*const val {m[1].split('_')[0]}_\w+ = ", r)]
        # Where others of its kind stand close together, a constant with its value has one place and one way to be written.
        if len(same) > 1 and same[-1] - same[0] <= len(same) + 6 and rows[same[-1]].count('"') == m[2].count('"'):
            rows.insert(same[-1] + 1, re.match(r"(.*const val )", rows[same[-1]])[1] + f"{m[1]} = {m[2]}")
            rest = sentence[:m.start()] + f"{m[1]}, which is made already" + sentence[m.end():]
            return "\n".join(rows), rest if len(re.findall(r"\w+", sentence[:m.start()] + sentence[m.end():])) > 3 else ""
    if (whole := _plain(text, sentence, line)) and kt.open_ends(whole) == kt.open_ends(text):
        return whole, ""
    held = re.sub(r"`[^`\n]*`|\"[^\"\n]*\"", lambda m: re.sub(r"\s", "\0", m[0]), sentence)
    parts = [p.replace("\0", " ") for p in re.split(r",? and (?=(?:add|put|give|pass|make|write|set|call|use|show|let|take|change)\b)", held)]
    left = []
    for p in parts:
        new = _clause(text, line, p)
        if new is None:
            left.append(p)
        else:
            text = new
    if not left:
        return text, ""
    if len(left) < len(parts):  # "it" in what is left would mean what is done already
        if re.search(r"\b(it|them|its|this|there)\b", left[0], re.I) and left[0] != parts[0]:
            return None, sentence
        return text, left[0][:1].upper() + " and ".join(left)[1:]
    return text, sentence


# ---------- where a sentence belongs ----------

NAME = r"`?([A-Za-z_]\w*)`?"


def spots(text, sentence):
    """The lines that a sentence is about, as far as its words say so: [(first, last)], from 1. Only what stands there once counts."""
    rows, bare, out = text.split("\n"), kt.blank(text), []

    def line_of(i):
        return bare.count("\n", 0, i) + 1

    def made(n):
        got = [m for m in re.finditer(rf"^[ \t]*(?:@\w+(?:\([^)\n]*\))? )*(?:\w+ )*va[lr] {re.escape(n)}\b", bare, re.M)]
        return [(line_of(m.end()),) * 2 for m in got] if len(got) == 1 else []

    def fun(n):
        got = [d for d in kt.declarations(text) if d["kind"] == "fun" and d["name"] == n]
        return got if len(got) == 1 else []

    def called(n):
        got = [m for m in re.finditer(rf"(?<![\w.]){re.escape(n)}\s*(?:\(|\{{)", bare) if not re.search(r"\b(?:fun|class) (?:<[^>]*> )?(?:\w+\.)?$", bare[:m.start()])]
        if len(got) != 1:
            return []
        end = _brackets(text, got[0].end() - 1)
        return [(line_of(got[0].start()), line_of(end))] if end else []

    s = sentence
    for m in re.finditer(rf"\b(?:under|below|after|above|before|behind|beside|next to) (?:the (?:line |constant |setting )?|var |val )?{NAME}", s, re.I):
        out += made(m[1])
    for m in re.finditer(rf"\bwhere {NAME} is (?:made|built|set|created|read|defined|declared|remembered|worked out)", s, re.I):
        out += made(m[1])
    for m in re.finditer(rf"\bmake {NAME} (?:a|an|the|start|read|come)\b", s, re.I):
        out += made(m[1])
    for m in [*re.finditer(rf"\bwhere {NAME} is (?:called|used|shown)", s, re.I), *re.finditer(rf"\bpass [^.;]*?\bto {NAME}", s, re.I), *re.finditer(rf"\bgive the {NAME} call", s, re.I), *re.finditer(rf"\bin the call (?:of|to) {NAME}", s, re.I)]:
        out += called(m[1])
    for m in [*re.finditer(rf"\bgive {NAME} (?:a|an|one|two|three) [^.;]*?parameters?\b", s, re.I), *re.finditer(rf"\bparameters? (?:at the end of|to|of|for) {NAME}", s, re.I)]:
        for d in fun(m[1]):
            close = _brackets(text, text.index("(", sum(len(r) + 1 for r in rows[:d["line"] - 1])))
            out.append((d["line"], line_of(close)))
    if m := re.match(rf"in {NAME}(\([\w.]+\))?(?=[,: ])", s, re.I):
        if m[2]:
            got = [x for x in re.finditer(re.escape(m[1] + m[2]), text)]
            end = _brackets(text, text.index("{", got[0].end())) if len(got) == 1 and "{" in text[got[0].end():got[0].end() + 4] else None
            out += [(text.count("\n", 0, got[0].start()) + 1, line_of(end))] if end else []
        else:
            out += [(d["start"], d["end"]) for d in fun(m[1])]
            if not out and len(got := [x for x in re.finditer(rf"^[ \t]+(?:private )?fun {re.escape(m[1])}\s*\(", bare, re.M)]) == 1:  # a function inside another one
                end = _brackets(text, bare.index("{", got[0].end())) if "{" in bare[got[0].end():] else None
                out += [(line_of(got[0].end()), line_of(end))] if end else []
    if not out and (spot := below(text, sentence)):  # "After the loop over sections, ..."
        out.append((spot[0] - 1,) * 2)
    if not out and (m := re.match(r"in (?:the )?[^,;]+", s, re.I)):  # "In the StepTap with ToolIcons.Minus, ..."
        for code in re.findall(r"\b[A-Z]\w+\.[A-Z]\w+\b", m[0]):
            out += [(line_of(at[0]),) * 2] if (at := _once(text, code)) else []
    return out


def below(text, sentence):
    """Where new lines go when a sentence begins with "Right after X", "Under X", "After the loop over X" or says "after the "Y" Box":
    (the line that they stand in front of, how deep), or None. X has to stand there once."""
    rows, bare = text.split("\n"), kt.blank(text)

    def after(i, end):  # i: where it begins, end: its last character
        a, b = bare.count("\n", 0, i), bare.count("\n", 0, end)
        return (b + 2, re.match(r"\s*", rows[a])[0]) if b + 1 < len(rows) else None

    def call_end(i):  # from the name of a call to the end of its brackets and of the block behind them
        end = _brackets(text, bare.index("(", i))
        if end is None:
            return None
        more = re.match(r"\s*\{", bare[end + 1:])
        return _brackets(text, end + more.end()) if more else end

    s = re.sub(r"`", "", sentence)
    at = r"(?:right |directly |just )?(?:after|under|below|behind) "
    if m := re.match(rf"{at}(\w+\(\"[^\"]*\"\))", s, re.I):
        hits = [x.start() for x in re.finditer(re.escape(m[1]), text)]
        return after(hits[0], call_end(hits[0])) if len(hits) == 1 else None
    if m := re.match(rf"{at}the loop over (?:the )?(\w+)", s, re.I):
        hits = list(re.finditer(rf"\bfor\s*\([^()\n]*\bin {re.escape(m[1])}\b[^\n]*\{{[ \t]*$|\b{re.escape(m[1])}\.forEach(?:Indexed)?\s*\{{", bare, re.M))
        end = _brackets(text, bare.index("{", hits[0].start())) if len(hits) == 1 else None
        return after(hits[0].start(), end) if end else None
    if m := re.search(rf"(?:^|, ){at}the \"([^\"]+)\" ([A-Z]\w+)\b", s, re.I):
        best = None
        for x in re.finditer(rf"(?<![\w.]){m[2]}\s*[({{]", bare):
            end = call_end(x.start()) if bare[x.end() - 1] == "(" else _brackets(text, x.end() - 1)
            if end and f'"{m[1]}"' in text[x.start():end] and (best is None or end - x.start() < best[1] - best[0]):
                best = (x.start(), end)
        return after(*best) if best else None
    if m := re.match(rf"{at}(?:the (?:line |constant |setting |value )?|var |val )?(\w+)\b", s, re.I) or re.search(r", (?:right|directly|just) (?:after|under|below|behind) (?:var |val )?([A-Z]\w+)(?=[,.]|$)", s):
        hits = [i for i, r in enumerate(bare.split("\n")) if re.match(rf"\s*(?:\w+ )*va[lr] {re.escape(m[1])}\b", r)]
        if len(hits) == 1:
            end = kt._end_of(bare.split("\n"), hits[0])
            return (end + 2, re.match(r"\s*", rows[hits[0]])[0]) if end + 1 < len(rows) else None
    return None
