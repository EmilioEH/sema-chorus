"""What code can know about a project without a model: a map, the imports it uses, and careful edits."""
import collections
import difflib
import json
import os
import pathlib
import re

from . import kt

KNOWN = json.loads(pathlib.Path(__file__).with_name("imports.json").read_text(encoding="utf-8"))
MAIN = "src/main/"


class Project:
    def __init__(self, ws):
        self.ws = ws
        self._decl = {}
        # Imports the project itself uses, from the code as it was at the start.
        seen = collections.defaultdict(collections.Counter)
        for f, text in ws.original.items():
            if f.endswith(".kt"):
                for _, full, simple in kt.imports(text):
                    if not full.endswith("*"):
                        seen[simple][full] += 1
        self.import_of = {k: c.most_common(1)[0][0] for k, c in seen.items() if len(c) == 1 or c.most_common(2)[0][1] > c.most_common(2)[1][1]}
        for simple, full in KNOWN.items():
            self.import_of.setdefault(simple, full)

    def kotlin(self, main_only=False):
        return [f for f in self.ws.files() if f.endswith(".kt") and (not main_only or MAIN in f)]

    def decls(self, path):
        text = self.ws.read(path)
        if self._decl.get(path, (None,))[0] != text:
            self._decl[path] = (text, kt.declarations(text))
        return self._decl[path][1]

    def map(self):
        """One line per source file: its size, what it is for, and the big things in it."""
        rows, base = [], self.base()
        for f in self.kotlin(True):
            ds = [d for d in self.decls(f) if not d["in"]]
            size = self.ws.read(f).count("\n") + 1
            doc = next((d["doc"] for d in ds if d["doc"] and d["kind"] in ("class", "fun", "object", "interface")), "")
            names = [d["name"] for d in ds if d["kind"] in ("class", "fun", "object", "interface")]
            rows.append(f"{f[len(base):] if f.startswith(base) else f} ({size} lines): {doc[:90]} [{', '.join(names[:7])}{', ...' if len(names) > 7 else ''}]")
        return f"Source files, all under {base}\n" + "\n".join(rows)

    def base(self):
        """The folder that all the app's own code shares."""
        fs = self.kotlin(True)
        if not fs:
            return ""
        parts = [f.split("/")[:-1] for f in fs]
        same = []
        for col in zip(*parts):
            if len(set(col)) > 1:
                break
            same.append(col[0])
        return "/".join(same) + "/"

    def find_path(self, path):
        """Forgives a short or slightly wrong path when only one file fits."""
        path = (path or "").strip().strip("`\"'").replace("\\", "/")
        root = str(self.ws.work.resolve()) + "/"
        path = path[len(root):] if path.startswith(root) else path.lstrip("/")
        files = self.ws.files()
        if path in files:
            return path
        for cand in (self.base() + path,):
            if cand in files:
                return cand
        tail = [f for f in files if f.endswith("/" + path.split("/")[-1])]
        return tail[0] if len(tail) == 1 else None

    def outline(self, path):
        rows = []
        for d in self.decls(path):
            pad = "  " * (d["in"].count(".") + 1 if d["in"] else 0)
            if d["kind"] in ("val", "var") and "private" in d["sig"] and not d["doc"]:
                continue
            rows.append(f"{d['line']:>5}  {pad}{d['sig'][:150]}" + (f"   // {d['doc'][:90]}" if d["doc"] else ""))
        return "\n".join(rows) or "(nothing declared)"

    def around(self, path, line):
        """The name of the function or class a line is in."""
        best = None
        for d in self.decls(path):
            if d["start"] <= line <= d["end"] and d["kind"] in ("fun", "class", "object", "interface"):
                best = d
        return best["name"] if best else ""

    # ---- editing ----

    def edit(self, path, old, new, every=False):
        """Returns (changed, what to tell the model)."""
        ws, text = self.ws, self.ws.read(path)
        if old == new:
            return False, "old_string and new_string are the same, so nothing was changed."
        if not old.strip():
            return False, "old_string is empty. Give the exact lines to replace."
        n = text.count(old)
        if n == 0 and self._loose(text, old) is None:
            # Off by a comma at the end: both texts have it, the file doesn't.
            a, b = old.rstrip(), new.rstrip()
            if a[-1:] in ",;" and b[-1:] == a[-1:] and (text.count(a[:-1]) == 1 or self._loose(text, a[:-1]) is not None):
                old, new = a[:-1], b[:-1]
                n = text.count(old)
        if n == 0:
            hit = self._loose(text, old)
            if hit is None:
                return False, "That old_string is not in the file, so nothing was changed." + self._nearest(path, text, old)
            a, b, shift = hit
            was, new = text, self._shift(new, shift)
            new = self._no_echo(text, a, b, new)
            text, b = self._close_if(text, a, b, new)
            after = text[:a] + new + ("\n" if text[a:b].endswith("\n") and not new.endswith("\n") else "") + text[b:]
            text = was
        elif n > 1 and not every:
            at = [text[:m.start()].count("\n") + 1 for m in re.finditer(re.escape(old), text)]
            return False, f"old_string is in the file {n} times (lines {', '.join(map(str, at[:8]))}). Add more lines around it, so it fits only one place."
        else:
            was = text
            if not every:
                new = self._no_echo(text, text.index(old), text.index(old) + len(old), new)
                text, _ = self._close_if(text, text.index(old), text.index(old) + len(old), new)
            after = text.replace(old, new) if every else text.replace(old, new, 1)
            text = was
        return self._save(path, text, after)

    def put(self, path, edits):
        """Replaces lines, all in one go, so that two small edits can go around a piece of code. edits: [(first line, last line, new text)], none
        over the lines of another. Returns (changed, what to tell the model)."""
        text = self.ws.read(path)
        rows, edits = text.split("\n"), sorted(edits)
        ends = [a - 1 for a, _, _ in edits[1:]] + [len(rows)]
        edits = [(a, self._goes_to(rows, b, end, n), n) for (a, b, n), end in zip(edits, ends)]
        news = [n.rstrip("\n") for _, _, n in edits]
        olds = ["\n".join(rows[a - 1:b]) for a, b, _ in edits]

        def whole(news, only=None):
            """The file with the new pieces in it, and where piece number only stands."""
            out, last, span = [], 0, None
            for i, (a, b, _) in enumerate(edits):
                out += rows[last:a - 1]
                if i == only:
                    start = sum(len(r) + 1 for r in out)
                    span = (start, start + len(news[i]))
                if news[i].strip() or i == only:
                    out.append(news[i])
                last = b
            return "\n".join(out + rows[last:]), span

        if all(n == o for n, o in zip(news, olds)):
            return False, "The new lines are the same as the old ones, so nothing was changed."
        for i in range(len(edits)):
            around, (a, b) = whole(news[:i] + [olds[i]] + news[i + 1:], i)
            news[i] = self._no_echo(around, a, b, news[i])
        after = whole(news)[0]
        for i in range(len(edits)):
            if kt.bracket_problem(after) is None:
                break
            around, (a, b) = whole(news[:i] + [olds[i]] + news[i + 1:], i)
            fixed, b = self._close_if(around, a, b, news[i])
            after = fixed[:a] + news[i] + fixed[b:]
        return self._save(path, text, after)

    @staticmethod
    def _goes_to(rows, b, end, new):
        """A model names one line and then writes that line and the next ones again, with something new among them. The lines that it wrote
        again, two or more in their order, belong to what it replaces. Returns the real last line."""
        mine, at, last, n = [l.strip() for l in new.split("\n")], 0, b, 0
        for i in range(b + 1, end + 1):
            r = rows[i - 1].strip()
            if len(r) <= 3:
                continue
            if r not in mine[at:]:
                break
            at, last, n = mine.index(r, at) + 1, i, n + 1
        return last if n >= 2 else b

    def write(self, path, content):
        exists = path in self.ws.files()
        before = self.ws.read(path) if exists else ""
        if exists and before.count("\n") > 150 and content.count("\n") < before.count("\n") * 0.8:
            return False, f"{path} already has {before.count(chr(10)) + 1} lines, and this would throw most of them away. Use Edit."
        return self._save(path, before, content if content.endswith("\n") else content + "\n")

    @staticmethod
    def _close_if(text, a, b, new):
        """new_string puts an "if (...) {" in front of something that goes on after it. Then one bracket is missing where that thing ends.
        Returns the text with it put in, after b, and b."""
        def left_open(part):
            stack = []
            for c in kt.blank(part):
                if c in "([{":
                    stack.append(c)
                elif c in ")]}":
                    if not stack:
                        return None
                    stack.pop()
            return stack

        was, now = left_open(text[a:b]), left_open(new)
        if was is None or now is None or len(now) != len(was) + 1 or "{" not in now or kt.bracket_problem(text[:a] + new + text[b:]) is None:
            return text, b
        at = next((i for i in range(len(now)) if now[i] == "{" and now[:i] + now[i + 1:] == was), None)
        if at is None:
            return text, b
        opener = next((l for l in new.split("\n") if re.search(r"\{\s*(//.*)?$", l)), "")
        pad = opener[:len(opener) - len(opener.lstrip())]
        depth, rest = len(now) - at - 1, kt.blank(text[:b] + text[b:])[b:]
        i = 0
        if depth:  # to the end of the thing that is still open
            for i, c in enumerate(rest):
                depth += (c in "([{") - (c in ")]}")
                if depth == 0:
                    break
            else:
                return text, b
        end = text.find("\n", b + i)
        if end < 0:
            return text, b
        if not depth and i == 0 and text[b - 1:b] == "\n":
            end = b - 1
            fixed = text[:b] + pad + "}\n" + text[b:]
        else:
            fixed = text[:end] + "\n" + pad + "}" + text[end:]
        return (fixed, b) if kt.bracket_problem(fixed[:a] + new + ("\n" if fixed[a:b].endswith("\n") and not new.endswith("\n") else "") + fixed[b:]) is None else (text, b)

    @staticmethod
    def _no_echo(text, a, b, new):
        """new_string often goes on with lines that already follow the old ones, or starts with lines from before them.
        Then they would stand there twice, so they are taken out: two lines or more always, one only when the brackets need it."""
        whole = lambda n: kt.bracket_problem(text[:a] + n + text[b:]) is None
        solid = lambda ls: sum(len(l) > 3 for l in ls)
        rows = new.split("\n")
        while rows and not rows[-1].strip():
            rows.pop()
        strip = lambda ls: [l.strip() for l in ls]
        after = strip(text[b:].lstrip("\n").split("\n")[:60]) if text[b:b + 1] == "\n" or text[b - 1:b] == "\n" else []
        before = strip(text[:a].rstrip(" ").removesuffix("\n").split("\n")[-60:]) if a == 0 or text[:a].rstrip(" ").endswith("\n") else []
        fine = whole(new)
        for k in range(min(len(rows) - 1, len(after)), 0, -1):
            if strip(rows[-k:]) == after[:k] and (solid(after[:k]) >= 2 or not fine or k == 1 and len(after[0]) > 20) and (fine or whole("\n".join(rows[:-k])) or k > 1):
                cut = "\n".join(rows[:-k])
                if whole(cut) or not fine:
                    return cut + ("\n" if text[b - 1:b] == "\n" else "")
        for k in range(min(len(rows) - 1, len(before)), 0, -1):
            if strip(rows[:k]) == before[-k:] and (solid(before[-k:]) >= 2 or not fine):
                cut = "\n".join(rows[k:])
                if whole(cut):
                    return cut + ("\n" if text[b - 1:b] == "\n" else "")
        return new

    @staticmethod
    def _close_else(before, after):
        """An edit that ends in "else {" around the rest of a function lacks one bracket at that function's end. Puts it there."""
        a, b = before.split("\n"), after.split("\n")
        bare = kt.blank(after)
        if bare.count("{") - bare.count("}") != 1:
            return None
        first = next((n for n, (x, y) in enumerate(zip(a, b)) if x != y), None)
        if first is None:
            return None
        same = next((n for n, (x, y) in enumerate(zip(reversed(a), reversed(b))) if x != y), 0)  # untouched lines at the end
        if not any(re.search(r"\belse\s*(?:->)?\s*\{\s*$", l) for l in b[first:len(b) - same]):
            return None
        end = next((n for n in range(len(b) - same, len(b)) if b[n].rstrip() == "}"), None)
        if end is None:
            return None
        fixed = "\n".join(b[:end] + ["    }"] + b[end:])
        return None if kt.bracket_problem(fixed) else fixed

    def _save(self, path, before, after):
        told = []
        if path.endswith(".kt"):
            after, gone = kt.tidy_imports(after)
            after = kt.empty_boxes(before or "", kt.hoist_consts(before or "", after))
            wrong = kt.bracket_problem(after)
            if wrong and before and kt.bracket_problem(before) is None:
                closed = self._close_else(before, after)
                if closed:
                    after, wrong = closed, None
                    told.append("Your new else wraps the rest of the function, so its closing bracket was added at the end for you.")
            if wrong and (not before or kt.bracket_problem(before) is None):
                return False, (f"Not saved, the file is as it was: after this edit {wrong}, so it would not compile. Send the edit again with all of its brackets. "
                               "To put something in front of the rest of a function, end the new part with return instead of an else around the rest: if (x) { ...; return }")
            after, added = self.fill_imports(path, before, after)
            if added:
                told.append("Imports added for you: " + ", ".join(added))
        if after == before:
            return False, "Nothing changed."
        self.ws._put(path, after)
        a, b = self._changed(before, after)
        shown = "\n".join(f"{n:>5}\t{l}" for n, l in enumerate(after.split("\n")[max(0, a - 3):b + 3], max(0, a - 3) + 1))
        if len(shown) > 2500:
            shown = shown[:1200] + "\n   ...\n" + shown[-1200:]
        return True, "\n".join([f"Saved {path}."] + told + ["It now reads:", shown])

    @staticmethod
    def _changed(before, after):
        x, y = before.split("\n"), after.split("\n")
        x = [l for l in x]
        a = 0
        # Skip the imports, which code looks after.
        skip = max([i for i, l in enumerate(y) if l.startswith("import ")] or [-1]) + 1
        skip_x = max([i for i, l in enumerate(x) if l.startswith("import ")] or [-1]) + 1
        xs, ys = x[skip_x:], y[skip:]
        while a < min(len(xs), len(ys)) and xs[a] == ys[a]:
            a += 1
        z = 0
        while z < min(len(xs), len(ys)) - a and xs[-1 - z] == ys[-1 - z]:
            z += 1
        return skip + a, skip + len(ys) - z

    @staticmethod
    def _loose(text, old):
        """Finds old when only the spaces at the start or end of its lines are different. Returns (from, to, extra spaces)."""
        want = [l.strip() for l in old.strip("\n").split("\n")]
        lines = text.split("\n")
        have = [l.strip() for l in lines]
        hits = [i for i in range(len(have) - len(want) + 1) if have[i:i + len(want)] == want]
        if not hits:  # or when it dropped a space somewhere in a line, like "{ go(it)}"
            want, have = [re.sub(r"\s", "", l) for l in want], [re.sub(r"\s", "", l) for l in have]
            hits = [i for i in range(len(have) - len(want) + 1) if have[i:i + len(want)] == want]
        if len(hits) != 1:
            return None
        i = hits[0]
        first = old.strip("\n").split("\n")[0]
        shift = (len(lines[i]) - len(lines[i].lstrip())) - (len(first) - len(first.lstrip()))
        a = sum(len(l) + 1 for l in lines[:i])
        b = min(len(text), a + sum(len(l) + 1 for l in lines[i:i + len(want)]))
        return a, b, shift

    @staticmethod
    def _shift(new, by):
        new = new.strip("\n")
        if by > 0:
            return "\n".join((" " * by + l) if l.strip() else l for l in new.split("\n"))
        if by < 0:
            return "\n".join(l[-by:] if l[:-by].strip() == "" else l for l in new.split("\n"))
        return new

    def _nearest(self, path, text, old):
        want = [l.strip() for l in old.strip().split("\n") if l.strip()]
        lines = text.split("\n")
        if not want:
            return ""
        best, at = 0.0, 0
        for i in range(len(lines)):
            window = [l.strip() for l in lines[i:i + len(want)]]
            if not any(window):
                continue
            quick = sum(1 for a, b in zip(want, window) if a == b) / len(want)
            score = quick + 0.5 * difflib.SequenceMatcher(None, want[0], window[0]).quick_ratio()
            if score > best:
                best, at = score, i
        shown = "\n".join(f"{n + 1:>5}\t{lines[n]}" for n in range(max(0, at - 1), min(len(lines), at + len(want) + 2)))
        return f" The closest part of {path} is:\n{shown[:2500]}\nCopy the lines exactly as they are there, without the numbers."

    # ---- imports ----

    def here(self, path, text):
        """Names that need no import in this file: declared in it or in its package."""
        pk, names = kt.package(text), set()
        for f in self.kotlin():
            t = text if f == path else self.ws.read(f)
            if kt.package(t) == pk:
                names |= {d["name"] for d in (kt.declarations(t) if f == path else self.decls(f)) if not d["in"]}
        return names

    def fill_imports(self, path, before, after):
        """Adds the import for every new name that this project, or Compose, has exactly one meaning for."""
        free, ext = kt.names_used(after)
        free0, ext0 = kt.names_used(before)
        have = {s for _, _, s in kt.imports(after)} | self.here(path, after)
        local = set(re.findall(r"\b(?:val|var|fun|class|object)\s+(\w+)", after)) | set(re.findall(r"\b(\w+)\s*:\s*[A-Z(]", after))
        own = self.own_names()
        added = []
        for name in sorted((free - free0) | (ext - ext0)):
            full = self.import_of.get(name) or own.get(name)
            if not full or name in have or name in local or full.rsplit(".", 1)[0] == kt.package(after):
                continue
            if name in ext and name not in free and name[0].islower() and full in own.values():
                continue
            after = kt.add_import(after, full)
            added.append(full)
        if re.search(r"\bby\s+(remember|mutable\w*Of|animate\w+|rememberSaveable|\w+\.collectAsState)", after):
            for full in ("androidx.compose.runtime.getValue", "androidx.compose.runtime.setValue"):
                if "\nimport " + full + "\n" not in after and (full.endswith("getValue") or re.search(r"\bvar\s+\w+[^\n]*\bby\b", after)):
                    after = kt.add_import(after, full)
                    added.append(full)
        return after, added

    def own_names(self):
        """Top level names of the project itself, when only one package has them."""
        out = collections.defaultdict(set)
        for f in self.kotlin(True):
            pk = kt.package(self.ws.read(f))
            for d in self.decls(f):
                if not d["in"] and "private" not in d["sig"]:
                    out[d["name"]].add(f"{pk}.{d['name']}")
        return {k: next(iter(v)) for k, v in out.items() if len(v) == 1}

    # ---- compiler errors ----

    def fix_imports(self, report):
        """Adds imports the compiler asked for, when there is one clear answer. Returns the names added."""
        own, added = self.own_names(), []
        for path, name in re.findall(r"^\s*e: (.+?\.kt):\d+:\d+\s*Unresolved reference '(\w+)'", report, re.M):
            full = self.import_of.get(name) or own.get(name)
            if not full or path not in self.ws.files():
                continue
            text = self.ws.read(path)
            if any(s == name for _, _, s in kt.imports(text)) or full.rsplit(".", 1)[0] == kt.package(text):
                continue
            self.ws._put(path, kt.add_import(text, full))
            added.append(full)
        return added

    def explain(self, report):
        """Puts the line, and what the project really offers, under each compiler error."""
        out = []
        for row in report.split("\n"):
            out.append(row)
            m = re.match(r"\s*e: (.+?\.kt):(\d+):(\d+)\s*(.*)", row)
            if not m or m.group(1) not in self.ws.files():
                continue
            path, n, msg = m.group(1), int(m.group(2)), m.group(4)
            lines = self.ws.read(path).split("\n")
            if n <= len(lines):
                out.append(f"     {n}: {lines[n - 1].strip()[:200]}")
            hint = self._same_block(lines, n, msg) or self._elsewhere(path, n, msg) or self._hint(path, lines[n - 1] if n <= len(lines) else "", msg) or self._no_parameter(lines, n, msg)
            if hint:
                out.append("     hint: " + hint)
        return "\n".join(out)

    def _same_block(self, lines, n, msg):
        """A name that isn't there inside of something like solid { ... }: how the same file fills such a block elsewhere says more than any name."""
        m = re.search(r"Unresolved reference '(\w+)'", msg)
        row = lines[n - 1] if m and n <= len(lines) else ""
        opener = re.findall(r"\b([a-z]\w*)(?:\([^()]*\))? \{(?=[^{}]*\b" + m[1] + r"\()", row) if row else []
        if row and not opener and "{" not in row.split(m[1])[0]:  # it begins further up
            for up in range(n - 2, max(-1, n - 14), -1):
                if len(lines[up]) - len(lines[up].lstrip()) < len(row) - len(row.lstrip()) and lines[up].strip():
                    opener = re.findall(r"^\s*([a-z]\w*)(?:\([^()]*\))? \{\s*$", lines[up])
                    break
        if not opener or opener[-1] in ("remember", "apply", "let", "run", "also", "with", "forEach", "map", "if", "else", "onClick"):
            return ""
        for i, r in enumerate(lines):
            if i != n - 1 and re.match(rf"\s*{opener[-1]}(?:\([^()]*\))? \{{", r) and not re.search(rf"\b{m[1]}\(", r):
                for j in range(i, min(i + 5, len(lines))):
                    piece = "\n".join(lines[i:j + 1])
                    if kt.open_ends(piece) == ("", ""):
                        return f"there is no {m[1]} in {opener[-1]} {{ ... }}. This file fills such a block like this: " + " ".join(x.strip() for x in piece.split("\n"))[:300]
        return ""

    def _elsewhere(self, path, n, msg):
        """A name that exists, but only inside another function: the usual slip when a part of the screen has to change something of its parent."""
        m = re.search(r"Unresolved reference '(\w+)'", msg)
        if not m:
            return ""
        name = m.group(1)
        for f in self.kotlin(True):
            text = kt.blank(self.ws.read(f))
            at = re.search(r"^[ \t]+(var|val) " + name + r"\b", text, re.M)
            if not at:
                continue
            row = text[:at.start()].count("\n") + 1
            home, here = self.around(f, row), self.around(path, n)
            if not home or not here or (f == path and home == here):
                continue
            home, here = home.split(".")[-1], here.split(".")[-1]
            if any(d["name"] == home and d["kind"] != "fun" for d in self.decls(f)):
                continue
            if at.group(1) == "var":
                return (f"{name} is a var inside {home} ({f}, line {row}), and {here} can't reach it. Give {here} a parameter like onChange: () -> Unit, call onChange() here, "
                        f"and pass onChange = {{ {name} = ... }} where {home} calls {here}")
            return f"{name} only exists inside {home} ({f}, line {row}). Give {here} a parameter for it and pass it where {home} calls {here}"
        return ""

    def _hint(self, path, line, msg):
        m = re.search(r"Unresolved reference '(\w+)'", msg)
        if m:
            name = m.group(1)
            if name in ("weight", "align", "matchParentSize") and re.search(r"\." + name + r"\(", line):
                return f".{name}(...) only works on something that stands directly in the {{ ... }} of a {'Box' if name == 'matchParentSize' else 'Row or Column'}. It needs no import. Here, take it out"
            if name in ("toPx", "toDp", "roundToPx"):
                return f"{name}() needs to know the screen: with(LocalDensity.current) {{ 5.dp.toPx() }}, in a @Composable function, or without the with(...) directly inside a Canvas {{ ... }}"
            owner = re.search(r"(\w+)\s*\.\s*" + name + r"\b", line)
            if owner:
                members = self.members(owner.group(1))
                if members:
                    near = difflib.get_close_matches(name, members, 6, 0.4)
                    return f"{owner.group(1)} has no {name}. It has: {', '.join(near + [x for x in members if x not in near])[:500]}"
            used = self._used_as(path, name, owner.group(1) if owner else "")
            if used:
                return used
            if owner:
                count = collections.Counter(x for f in self.kotlin(True) for x in re.findall(r"\b" + owner.group(1) + r"\.(\w+)", kt.blank(self.ws.read(f))) if x != name)
                if count:
                    return f"{owner.group(1)} has no {name}. This app uses: " + ", ".join(f"{owner.group(1)}.{x}" for x, _ in count.most_common(8))
            if re.fullmatch(r"[A-Z][A-Z0-9_]+", name):
                like = [(len(os.path.commonprefix([name, m.group(1)])), f, text[:m.start()].count("\n") + 1, m.group(0).strip())
                        for f in self.kotlin(True) for text in [self.ws.read(f)] for m in re.finditer(r"^[ \t]*(?:private |internal )?const val (\w+) = .*$", text, re.M)]
                best = max(like, default=(0,), key=lambda r: (r[0], r[1] == path) if len(r) > 1 else (0, False))
                if best[0] >= 4:
                    return f"{name} needs a line of its own first. Put it next to the one that is there already, {best[1]}, line {best[2]}: {best[3]}"
            names = {d["name"]: f for f in self.kotlin(True) for d in self.decls(f)}
            same = [x for x in {**names, **KNOWN} if x.lower() == name.lower() and x != name]
            if same:
                return f"it is written {same[0]}, with these capitals"
            near = difflib.get_close_matches(name, names, 4, 0.6)
            if not owner and re.search(r"\b" + name + r"\s*\(", line):
                return f"there is no {name} yet. If you mean to make it, write that function now, as an edit of its own" + (f". If not, these exist: {', '.join(near)}" if near else "")
            return f"nothing here is called {name}." + (f" Close names: {', '.join(near)}" if near else "")
        if "Mixing named and positional" in msg or "parameter 'content'" in msg:
            return "the { ... } with what goes inside comes after the closing bracket, like Row(modifier = Modifier.padding(4.dp)) { ... }, not between the brackets"
        if "@Composable invocations can only happen" in msg:
            return "this has to stand in a @Composable function or in the { ... } of a Row, Column or Box, not in an onClick or between the brackets of a call"
        if "Modifier.align" in msg and "implicit receiver" in msg:
            return "align(...) here belongs to something that stands directly in the Box, and this line is deeper, inside a Row or Column. Take it out here, or put it on the outermost part"
        if "'Alignment.Vertical' was expected" in msg or "'Alignment.Horizontal' was expected" in msg:
            return "in a Row it is verticalAlignment = Alignment.CenterVertically, in a Column horizontalAlignment = Alignment.CenterHorizontally, in a Box contentAlignment = Alignment.Center"
        if "'val' cannot be reassigned" in msg:
            m = re.search(r"\b(\w+)\s*=(?!=)", line[line.rfind("{") + 1:] if "{" in line else line)
            if m:
                return (f"{m.group(1)} is only handed in here, so it can't be changed here. Add a parameter like onChange: () -> Unit, call onChange() here, "
                        f"and pass onChange = {{ ... }} at the call, where the var itself lives")
        m = re.search(r"Operator '[!=]=' cannot be applied to 'Int' and 'String'", msg)
        if m and re.search(r"\bit\b\s*[!=]=", line):
            return "it is a number here, not the word: 0 for the first of the choices, 1 for the second. Compare it with that number"
        m = re.search(r"No parameter with name '(\w+)'|No value passed for parameter '(\w+)'|Too many arguments", msg)
        if m:
            for call in re.findall(r"(\w+)\s*\(", line) or []:
                for f in self.kotlin(True):
                    for d in self.decls(f):
                        if d["name"] == call and d["kind"] in ("fun", "class"):
                            return d["sig"][:400]
        return ""

    def loose_ends(self, diff):
        """New things that nothing uses yet: the usual reason why a change compiles and does nothing."""
        path, new = "", []
        for l in diff.split("\n"):
            if l.startswith("+++ "):
                path = l[4:].strip().removeprefix("b/")
            m = re.match(r"\+\s*(?:private |internal |override |const |suspend )*(val|var|fun)\s+(\w+)", l) or re.match(r"\+\s+()(\w+): [^=]+ = [^=].*,?\s*$", l)
            if m and path.endswith(".kt") and "/test/" not in path and "override" not in l:
                new.append((path, m.group(1), m.group(2)))
        whole = {f: kt.blank(self.ws.read(f)) for f in self.kotlin(True)}
        # A name for a place in a list (const val GREEN = 7) is used by nobody when the list itself grew: whoever goes through the list has it.
        numbers = set(re.findall(r"^\+.*\bconst val (\w+)(?:: Int)? = \d+\s*(?://.*)?$", diff, re.M))
        size = lambda sign: {m[0]: m[1].count(",") for m in re.findall(rf"^\{sign}\s*(?:\w+ )*va[lr] (\w+)\b.*?= \w*(?:[aA]rray|[lL]ist)Of\((.*)\)\s*$", diff, re.M)}
        was = size("-")
        grown = any(n in was and k > was[n] for n, k in size("+").items())
        out = []
        for path, kind, name in dict.fromkeys(new):
            if kind:
                if sum(len(re.findall(r"\b" + name + r"\b", t)) for t in whole.values()) <= 1 and not (name in numbers and grown):
                    out.append(f"{name} (in {path}) is not used anywhere yet")
            else:
                owner = next((d["name"] for d in self.decls(path) if d["kind"] in ("fun", "class") and re.search(r"\b" + name + r":", d["sig"])), "")
                calls = [self._inside(t, m.end()) for t in whole.values() for m in re.finditer(r"(?<!fun )(?<!class )\b" + owner + r"\(", t)] if owner else []
                if calls and not any(re.search(r"\b" + name + r"\s*=(?!=)", c) for c in calls):
                    out.append(f"no place that calls {owner} hands over {name} yet, so it always stays at its default. Hand it over there, or take it out if you do it another way")
        return self.one_way(diff) + out

    def one_way(self, diff):
        """Something new that is off at first, and the only thing that turns it on is shown when it is on already."""
        path, new = "", {}
        for l in diff.split("\n"):
            if l.startswith("+++ "):
                path = l[4:].strip().removeprefix("b/")
            elif l.startswith("+") and path.endswith(".kt") and "/test/" not in path:
                for m in re.finditer(r"\b(\w+): (Boolean|\([^)]*\) -> Unit)", l):
                    new.setdefault(path, []).append((m.group(1), "flag" if m.group(2) == "Boolean" else "call"))
                m = re.search(r"\bvar (\w+) by .*mutableStateOf\(.*false", l)
                if m:
                    new.setdefault(path, []).append((m.group(1), "state"))
        out = []
        for path, names in new.items():
            text = kt.blank(self.ws.read(path))
            rows = text.split("\n")
            for d in self.decls(path):
                if d["kind"] != "fun":
                    continue
                body = "\n".join(rows[d["line"] - 1:d["end"]])
                body = body[self._end_of(body, body.find("(") + 1):] if "(" in body else body
                for flag, kind in names:
                    if kind == "call" or not re.search(r"\bif \(" + flag + r"\)", body):
                        continue
                    on = [(m.end(), self._block_end(body, m.end())) for m in re.finditer(r"\bif \(" + flag + r"\)\s*\{", body)]
                    turns = [n for n, k in names if k == "call"] if kind == "flag" else []
                    spots = {n: [m.start() for m in re.finditer(r"\b" + n + r"\b", body)] for n in turns}
                    if kind == "state":
                        spots = {flag: [m.start() for m in re.finditer(r"\b" + flag + r"\s*=(?!=)", body)]}
                    if kind == "state" and on and not spots[flag]:
                        out.append(f"{flag} never changes, so nothing he does turns it on or off. Put a tap that sets it to true in the part that shows while it is false, and one that sets it to false in the part that shows while it is true"
                                   + self._where(path, d, body, max(b for _, b in on)))
                    shut = lambda at: all(any(a <= x < b for a, b in on) for x in at)
                    if any(at and not shut(at) for at in spots.values()):  # one of them stands outside: that is the way in, the others are the way back
                        continue
                    for n, at in spots.items():
                        if at and on and shut(at):
                            what = f"{n} is only used" if n != flag else f"{flag} is only changed"
                            out.append(f"{what} inside if ({flag}) in {d['name']}. {flag} is false at first, so he sees the other part, and nothing there turns {flag} on. "
                                       f"Put a button in the part that shows while {flag} is false, too" + (f", with onClick = {n}" if n != flag else "")
                                       + self._where(path, d, body, max(b for _, b in on)))
        for l in diff.split("\n"):
            if re.match(r"\+.*\bonClick\s*=\s*\{\s*(/\*.*\*/\s*)?\}", l) or re.match(r"\+.*\.clickable(\([^)]*\))?\s*\{\s*(/\*.*\*/\s*)?\}", l):
                out.append(f"a button that does nothing when he taps it: {l[1:].strip()[:120]}. Put into its {{ }} what the tap has to change")
        for key in dict.fromkeys(re.findall(r"^\+.*\.get(?:Boolean|String|Int|Float|Long)\((\w+|\"\w+\")", diff, re.M)):
            told = "\n".join(self.ws.read(f) for f in self.kotlin(True))
            if re.search(r"^\+.*const val " + key + r"\b", diff, re.M) and not re.search(r"\.put\w+\(\s*" + key + r"\b", told):
                out.append(f"{key} is read but never saved, so it is forgotten when he closes the app. Save it where the value changes, like prefs.edit().putBoolean({key}, value).apply()")
        return list(dict.fromkeys(out))

    def _where(self, path, d, body, after):
        """The first list of things that shows after the new part: a button goes in there as one more line."""
        m = re.search(r"\b(Column|Row)\b[^\n]*\{[ \t]*(?=\n)", body[after:])
        if not m:
            return ""
        whole = kt.blank(self.ws.read(path))
        start = whole.find(body)
        if start < 0:
            return ""
        row = whole[:start + after + m.end()].count("\n") + 1
        shown = self.ws.read(path).split("\n")[row - 1].strip()
        return f". It can be one small edit: new lines right after line {row}, {shown!r}, like TextButton(onClick = ...) {{ Text(...) }}, and nothing else changes"

    @staticmethod
    def _block_end(text, at):
        deep, n = 1, at
        while n < len(text) and deep:
            deep += {"{": 1, "}": -1}.get(text[n], 0)
            n += 1
        return n

    @staticmethod
    def _end_of(text, at):
        deep, n = 1, at
        while n < len(text) and deep:
            deep += {"(": 1, ")": -1}.get(text[n], 0)
            n += 1
        return n

    @staticmethod
    def _inside(text, at):
        """What stands between a call's brackets."""
        deep, n = 1, at
        while n < len(text) and deep:
            deep += {"(": 1, ")": -1}.get(text[n], 0)
            n += 1
        return text[at:n]

    def _used_as(self, path, name, but):
        """The same name written right somewhere else, in this file first."""
        for f in [path] + [f for f in self.kotlin(True) if f != path]:
            for n, l in enumerate(self.ws.read(f).split("\n"), 1):
                for whose in re.findall(r"(\w+)\." + name + r"\b", l):
                    if whose != but and not l.strip().startswith(("import ", "//", "*")):
                        where = "in this file" if f == path else f"in {f}"
                        made = next((x.strip() for x in self.ws.read(f).split("\n") if re.search(r"\bva[lr] " + whose + r"\b\s*=", x)), "")
                        return (f"{but} has no {name}. " if but else "") + f"Elsewhere it is {whose}.{name}, {where}, line {n}" + (f", with {made[:120]}" if made else "")
        return ""

    def _no_parameter(self, lines, n, msg):
        """A call that hands over something the function doesn't take: says which function, and where it is."""
        m = re.search(r"No parameter with name '(\w+)'", msg)
        if not m or n > len(lines):
            return ""
        deep = len(lines[n - 1]) - len(lines[n - 1].lstrip())
        for l in reversed(lines[max(0, n - 60):n - 1]):
            if l.strip() and len(l) - len(l.lstrip()) < deep:
                call = re.search(r"(\w+)\s*\([^()]*$", l.strip())
                for f in self.kotlin(True) if call else []:
                    for d in self.decls(f):
                        if d["name"] == call.group(1) and d["kind"] in ("fun", "class"):
                            return f"{call.group(1)} doesn't take {m.group(1)} yet. It's in {f}, line {d['start']}. Add {m.group(1)} to its parameters and use it there, or take it out here."
                return ""
        return ""

    def members(self, owner):
        for f in self.kotlin(True):
            for d in self.decls(f):
                if d["name"] == owner and d["kind"] in ("object", "class", "interface"):
                    return [x["name"] for x in self.decls(f) if x["in"].split(".")[-1:] == [owner]]
        return []
