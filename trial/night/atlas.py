"""A map of an app made by using it: which of its own lines run at each touch. No model needed.

The tour does everything once in the app as it is now and notes the lines that ran. A line that runs at one touch and at few others
is the place where that touch is handled. So the coder starts there and does not have to search."""
import collections
import gzip
import json
import pathlib
import re

from . import app, glossary, kt, model as M, tour

NEAR = 0.34  # a line that runs at more than this part of all touches says nothing about one of them


def gesture(steps):
    """The last touch, with what was picked before it."""
    return " > ".join(app.step_words(s) for s in steps)


class Atlas:
    def __init__(self, rows, read, files):
        """rows: [(steps, shots with "ran")]; read(path) gives a file's text; files: all Kotlin files of the app itself."""
        self.read, self.ways, self.files = read, [], files
        by_name = {}
        for f in files:
            m = re.search(r"^package ([\w.]+)", read(f), re.M)
            by_name[(m.group(1).replace(".", "/") if m else "") + "/" + f.rsplit("/", 1)[-1]] = f
        self.often = collections.Counter()
        had, start, self.askers = set(), set(), collections.Counter()
        for steps, shots in rows:
            for shot in shots:
                for at in shot.get("asked") or []:
                    f, n = at.rsplit(":", 1)
                    if f in by_name:
                        self.askers[(by_name[f], int(n))] += 1
            for k, shot in enumerate(shots[:2]):
                if k == 0 or steps[0]["do"] == "unfold":
                    start |= {(by_name[f], n) for f, v in (shot.get("ran") or {}).items() if f in by_name for n in v}
            for k in range(1, min(len(steps), len(shots) - 1) + 1):  # every touch on the way there counts as well
                if repr(steps[:k]) in had or shots[k].get("crash") or not shots[k]["ok"]:
                    continue
                had.add(repr(steps[:k]))
                ran = {(by_name[f], n) for f, v in (shots[k].get("ran") or {}).items() if f in by_name for n in v}
                if ran:
                    self.ways.append((steps[:k], shots[:k + 1], ran))
                    self.often.update(ran)

        self.parts, self.start = self._parts(files, start), start

    def _parts(self, files, ran):
        """The pieces the open board's screen is made of: {name: (file, declaration)}, for wishes about something that is always there."""
        out = {}
        for f in files:
            text = self.read(f)
            if "@Composable" not in text:
                continue
            rows = text.split("\n")
            for d in kt.declarations(text):
                head = "\n".join(rows[d["start"] - 1:d["line"]])
                if d["kind"] == "fun" and "@Composable" in head and d["name"][0].isupper() and any((f, n) in ran for n in range(d["line"] + 1, d["end"] + 1)):
                    out.setdefault(d["name"], (f, d))
        return out

    def part_menu(self):
        return [f"{n}: {d['doc'][:130] or 'no note'}" for n, (_, d) in self.parts.items()]

    def text(self, title, most=4):
        """The whole map as a page: for each touch what happens and where, files by their short names. For a reader that costs money to read."""
        def spans(ns):
            out = []
            for n in ns:
                if out and n - out[-1][1] <= 2:
                    out[-1][1] = n
                else:
                    out.append([n, n])
            return ",".join(str(a) if a == b else f"{a}-{b}" for a, b in out[:4])
        used, rows = {}, []
        for i, what in self.menu():
            spots, seen = [], set()
            for w, f, d, ns in self.places(i, most):
                if (f, d["name"]) not in seen and w > 0.1:
                    seen.add((f, d["name"]))
                    used[f.rsplit("/", 1)[-1]] = f
                    spots.append(f"{f.rsplit('/', 1)[-1].removesuffix('.kt')}.{d['name']} {spans(ns)}")
            rows.append(f"- {what}\n  runs: " + ("; ".join(spots) or "nothing of its own"))
        parts = []
        for name, (f, d) in self.parts.items():
            used[f.rsplit("/", 1)[-1]] = f
            parts.append(f"- {name}, {f.rsplit('/', 1)[-1].removesuffix('.kt')} {d['start']}-{d['end']}" + (f": {d['doc'][:90]}" if d["doc"] else ""))
        return (f"# {title}\n\nCode made this by using the app and noting which lines run. The numbers are lines. After each touch come the functions that run there and hardly anywhere else, the most telling one first.\n\n"
                "Files:\n" + "\n".join(f"- {k}: {v}" for k, v in sorted(used.items())) + "\n\nParts of the screen:\n" + "\n".join(parts) + "\n\nWhat each touch does and runs:\n" + "\n".join(rows) + "\n")

    def ai(self, most=4):
        """Who asks the app's own AI: [(file, declaration, lines)], the closest to the question first."""
        out = {}
        for f, n in self.askers:
            d = max((d for d in kt.declarations(self.read(f)) if d["start"] <= n <= d["end"]), key=lambda d: d["start"], default=None)
            if d:
                out.setdefault((f, d["start"]), (f, d, []))[2].append(n)
        return list(out.values())[:most]

    def places(self, i, most=6):
        """Where way i is handled: [(weight, file, declaration, its telling lines)], the most telling first."""
        steps, shots, ran = self.ways[i]
        limit = max(2, NEAR * len(self.ways))
        by = collections.defaultdict(list)
        for f, n in ran:
            if self.often[(f, n)] <= limit:
                by[f].append(n)
        out = []
        for f, ns in by.items():
            decls = kt.declarations(self.read(f))
            inside = collections.defaultdict(list)
            for n in ns:
                d = max((d for d in decls if d["start"] <= n <= d["end"]), key=lambda d: d["start"], default=None)
                if d:
                    inside[(d["start"], d["name"])].append((n, d))
            for hits in inside.values():
                lines = sorted(n for n, _ in hits)
                # Rare counts more than long: one line that runs only here says more than a whole panel that shows often.
                out.append((max(1 / self.often[(f, n)] for n in lines) * len(lines) ** 0.5, f, hits[0][1], lines))
        return sorted(out, key=lambda x: -x[0])[:most]

    def draws(self, i, most=4):
        """What draws something at this touch that wasn't drawn right before it: [(file, declaration, its lines that draw)]."""
        out, steps = [], self.ways[i][0]
        ran = collections.defaultdict(set)
        before = next((r for s, _, r in self.ways if s == steps[:-1]), set())
        for f, n in self.ways[i][2] - self.start - before:
            ran[f].add(n)
        for f, ns in ran.items():
            rows, by = self.read(f).split("\n"), collections.defaultdict(list)
            decls = kt.declarations(self.read(f))
            for n in ns:
                if re.search(r"\bdraw[A-Z]\w*\(", rows[n - 1]) and " fun " not in f" {rows[n - 1]}":
                    d = max((d for d in decls if d["start"] <= n <= d["end"]), key=lambda d: d["start"], default=None)
                    if d:
                        by[(d["start"], d["name"])].append((n, d))
            out += [(f, hits[0][1], sorted(n for n, _ in hits)) for hits in by.values()]
        return sorted(out, key=lambda x: (min(self.often[(x[0], n)] for n in x[2]), -len(x[2])))[:most]

    def happens(self, i):
        """What the last touch of way i does in the app as it is, in a few words."""
        steps, shots, _ = self.ways[i]
        lines = [tour.PLACE.sub("", l.strip()).replace(", proportions changed", "") for l in tour._lines(tour._sizes(tour._items(app._step(shots[-2], shots[-1]))))]
        keep = [l for l in lines if not l.startswith(("The drawing", "moved: ", "No buttons or words", "saved camera", "saved place"))]
        moved = [l for l in lines if l.startswith("saved place")]
        first = [l for l in keep if l.startswith(("saved ", "the letters"))] + moved
        rest = [re.sub(r"^\+? ?\[\w+\] | in a window on top, use its words", "", l) for l in keep if l not in first and not l.startswith("gone: ") and l != "The screen now:"]
        rest = [l for l in rest if l not in ('"Undo"', '"Redo"', "the open board, behind everything else")]
        text = "; ".join(first) + ("; " if first and rest else "") + ("it shows " + ", ".join(rest[:5]) + (f" and {len(rest) - 5} more" if len(rest) > 5 else "") if rest else "")
        drawn = [l for l in lines if l.startswith("The drawing")]
        boxes = [b.strip().removeprefix("a box is drawn ") for l in drawn for b in l.split(": ", 1)[-1].split(";") if "a box is drawn " in b]
        text = f"it draws a box {', and one '.join(boxes)}" + "; " * bool(text) + text if boxes else text
        return (text or ("only the drawing changes" if drawn else "nothing that can be seen"))[:200]

    def menu(self):
        """Every way once, the ones that run the same code and do the same together: [(number of the first, words)]."""
        out, seen = [], {}
        for i, (steps, _, _) in enumerate(self.ways):
            key = tuple((f, d["name"]) for _, f, d, _ in self.places(i, 3)) + (steps[-1]["do"], re.sub(r"[\d.]+|\b[a-z]\d\b", "", self.happens(i)))
            if key in seen:
                seen[key][2].append(i)
                continue
            seen[key] = [i, f"{gesture(steps)}: {self.happens(i)}", []]
            out.append(seen[key])
        return [(i, words + (f" (the same with {len(more)} more)" if more else "")) for i, words, more in out]


PICK = """Emilio wants a change to his Android app. He wrote:
{request}
{words}
Code used the app as it is now, before the change, in every way it could find. Each line is one way: the touches, and after the colon what the last touch does.
{board}

{menu}

And these are the parts his screen is made of, by their names in the code:
{parts}

Which of these does he talk about? Fill in:
"about": "touch" if he says when it is, like "when I pick...", "if I clear...", or names something he drags, taps or types: then something else should happen or show at that touch. "part" if he wants a part of the screen itself to be different, to have something new or to be able to go away.
"ways": for a touch, one to three numbers from the list, the closest first: the way he takes when he meets what he wants to be different, on the same kind of thing. For a part, an empty list.
"part": for a part, its name from the second list. For a touch, empty."""

PICK_SCHEMA = {"type": "object", "additionalProperties": False, "required": ["about", "ways", "part"], "properties": {
    "about": {"type": "string", "enum": ["touch", "part"]}, "part": {"type": "string", "maxLength": 60},
    "ways": {"type": "array", "maxItems": 3, "items": {"type": "integer"}}}}


def draw(work, old, log=None, saved=None):
    """Uses the app as it is and returns its map, or None when that can't be done. saved: the rows of an earlier walk through the same code."""
    old = pathlib.Path(old)
    if saved:
        files = [str(f.relative_to(old)) for f in sorted(old.glob("**/src/main/**/*.kt"))]
        a = Atlas(json.loads(gzip.open(saved).read()), lambda f: (old / f).read_text(encoding="utf-8", errors="replace"), files)
        a.board = app.about(a.ways[0][1][0])
        return a
    walk = tour.Walk(old, old)
    try:
        tour.run(old, old, t=walk)
    except ValueError as e:
        if log is not None:
            log.append({"tool": "atlas", "args": {}, "told": "no map: " + str(e)[:800]})
        return None
    files = [str(f.relative_to(old)) for f in sorted(old.glob("**/src/main/**/*.kt"))]
    a = Atlas([(s, y) for s, y, _ in walk.raw], lambda f: (old / f).read_text(encoding="utf-8", errors="replace"), files)
    a.board = tour._board_line(walk)
    if log is not None:
        log.append({"tool": "atlas", "args": {"scripts": walk.count, "ways": len(a.ways)}, "told": "\n".join(f"{i}. {w}" for i, w in a.menu())})
    return a if a.ways else None


def pick(a, request, llm):
    """A model says which ways he talks about. Returns its answer, with only numbers that exist, or None."""
    menu = a.menu()
    ask = PICK.format(request=request, words=glossary.words(request), board=getattr(a, "board", ""), menu="\n".join(f"{i}. {w}" for i, w in menu), parts="\n".join("- " + p for p in a.part_menu()))
    known, note, d = {i for i, _ in menu}, "", None
    for _ in range(3):  # without a place nothing else can work, so an answer that names none is asked for again
        got = M.load(llm.chat([{"role": "user", "content": ask + note}], max_tokens=300, think=600, schema=PICK_SCHEMA, role="pick", temperature=0.4, effort="low")["content"])
        if not isinstance(got, dict) or not isinstance(got.get("ways"), list):
            continue
        said, d = got.get("part") or "", got
        d["ways"] = [i for i in dict.fromkeys(d["ways"]) if i in known]
        d["part"] = said if said in a.parts else ""
        if d["ways"] or d["part"]:
            break
        note = (f"\n\nAn earlier answer said the part {said!r}. There is no part with that name. Take a name from the second list exactly as it stands there, or answer with a touch and its numbers." if said else
                "\n\nAn earlier answer named no touch and no part. Name the closest one.")
    if d is None:
        return None
    if d["ways"] and d["part"] and d.get("about") != "part":  # one place to start is better than two
        d["part"] = ""
    return d


def touching(a, places, most=6):
    """The ways on which the lines that will change run, the ones where they say the most first, each on another thing: a box that is in a group
    shows what a photo doesn't. [] when no way in the map comes there."""
    want, out = {(p["file"], n) for p in places for n in range(p["first"], p["last"] + 1)}, []
    for i, (steps, _, ran) in enumerate(a.ways):
        hit = want & ran
        if hit:
            out.append((-sum(1 / a.often[x] for x in hit), len(steps), i))
    best, had = [], set()
    for score, n, i in sorted(out):
        last = a.ways[i][0][-1]
        what = (last["do"], str(last.get("target")))
        if what not in had and (not best or score <= 0.3 * sorted(out)[0][0]):
            had.add(what)
            best.append(i)
    return best[:most]


def scripts(a, d, most=8):
    """The few ways that show his change: the touch he talks about, the same touch done otherwise, and what follows on it."""
    out = []
    for i in (d or {}).get("ways", []):
        steps = a.ways[i][0]
        last = steps[-1]
        like = [s for s, _, _ in a.ways if s[:-1] == steps[:-1] and s[-1]["do"] == last["do"] and s[-1].get("target") == last.get("target")] if last["do"] in ("drag", "type") else []
        after = [s for s, _, _ in a.ways if s[:-1] in [steps] + like] if last["do"] == "type" else []
        out += [s for s in after + like + [steps] if s not in out]
    # The same touch on two other kinds of things, where all should stay as it is.
    kind = lambda x: re.sub(r"\d+$", "", str(x))
    first = a.ways[d["ways"][0]][0] if (d or {}).get("ways") else []
    if first and re.fullmatch(r"[a-z]\d+", str(first[-1].get("target"))):
        me, seen = first[-1], set()
        for s, _, _ in a.ways:
            if len(s) == len(first) and [k["do"] for k in s] == [k["do"] for k in first] and kind(s[-1].get("target")) not in seen | {kind(me["target"])} and re.fullmatch(r"[a-z]\d+", str(s[-1].get("target"))) \
                    and all(s[-1].get(k) == me.get(k) for k in ("from", "dx", "dy")) and all(k.get("target") == s[-1]["target"] for k in s) and len(seen) < 2:
                seen.add(kind(s[-1]["target"]))
                out.append(s)
    # A way that is only the beginning of another one is seen on that one.
    return [s for s in out if not any(k != s and k[:len(s)] == s for k in out)][:most + 2]


def _around(rows, n, first):
    """The lines that open what line n stands in: the loop, the if."""
    depth, out = len(rows[n - 1]) - len(rows[n - 1].lstrip()), []
    for k in range(n - 1, first, -1):
        row = rows[k - 1]
        if row.strip() and len(row) - len(row.lstrip()) < depth:
            depth = len(row) - len(row.lstrip())
            if row.rstrip().endswith(("{", "->", "(")):
                out.append(k)
    return out


def brief(a, d, lines=200):
    """What the coder starts with: (what happens at that touch today and where, the code that runs there)."""
    if not d or not (d["ways"] or d["part"]):
        return "", ""
    out = ["Where this is in the app now. Code used the app and noted which of its lines ran:"]
    weight, where = collections.Counter(), {}
    if d["part"]:
        f, x = a.parts[d["part"]]
        used = [(g, n) for g in a.files for n, l in enumerate(a.read(g).split("\n"), 1) if re.search(rf"(?<!fun )\b{d['part']}\(", l)][:2]
        out.append(f"- the part of the screen he talks about is {d['part']} ({f.rsplit('/', 1)[-1]} {x['start']}-{x['end']})" + "".join(f", it is put on the screen in {g.rsplit('/', 1)[-1]} line {n}" for g, n in used))
        weight[(f, x["start"])], where[(f, x["start"])] = 9, (x, list(range(x["start"], x["end"] + 1)))
        for g, n in used:
            weight[(g, -n)], where[(g, -n)] = 8, ({**x, "start": max(1, n - 12), "end": n + 14, "line": n}, [n])
    ways = list(d["ways"])
    for i in d["ways"]:  # what happens with nothing in a box and with words in it belong together
        steps = a.ways[i][0]
        if steps[-1]["do"] == "type":
            ways += [j for j, (s, _, _) in enumerate(a.ways) if j not in ways and s[:-1] == steps[:-1] and s[-1]["do"] == "type" and s[-1].get("target") == steps[-1].get("target")]
    for rank, i in enumerate(ways[:4]):
        spots = a.places(i)
        out.append(f"- {gesture(a.ways[i][0])}: {a.happens(i)}\n  runs, the most telling first: " + "; ".join(f"{x['in'] + '.' if x['in'] else ''}{x['name']} ({f.rsplit('/', 1)[-1]} {x['start']}-{x['end']})" for _, f, x, _ in spots))
        pens = a.draws(i)
        if pens:
            out.append("  draws there what isn't drawn before it: " + "; ".join(f"{x['name']} ({f.rsplit('/', 1)[-1]} line{'s' * (len(n) > 1)} {', '.join(map(str, n[:5]))})" for f, x, n in pens))
        top = spots[0][0] if spots else 1
        for k, (f, x, hit) in enumerate(pens):
            weight[(f, x["start"])] += (1.2 if a.happens(i).startswith("it draws a box") else 0.3) / (k + 1) / (rank + 1)
            where.setdefault((f, x["start"]), (x, []))[1].extend(hit)
        for w, f, x, hit in spots:
            weight[(f, x["start"])] += w / top / (rank + 1) * (0.5 if d["part"] else 1)
            where.setdefault((f, x["start"]), (x, []))[1].extend(hit)
    helpers = a.ai() if app.AI else []
    for k, (f, x, hit) in enumerate(helpers[1:], 1):  # the first one only passes the question on
        weight[(f, x["start"])] += 0.4 / k
        where.setdefault((f, x["start"]), (x, hit))
    if helpers:
        out.append("- the app's own AI is asked by: " + "; ".join(f"{x['in'] + '.' if x['in'] else ''}{x['name']} ({f.rsplit('/', 1)[-1]} {x['start']}-{x['end']})" for f, x, _ in helpers))
    # The lines that do it: the rarest ones of each place, and the ones that draw.
    marks = {(f, n) for i in d["ways"][:3] for f, _, ns in a.draws(i) for n in ns}
    for (f, start), (x, hit) in where.items():
        hit = sorted(set(hit))
        least = min((a.often[(f, n)] for n in hit if a.often[(f, n)]), default=0)
        rare = [n for n in hit if a.often[(f, n)] == least]
        if start > 0 and least and len(rare) <= 0.6 * len(hit) and least <= max(3, NEAR * len(a.ways)):
            marks |= {(f, n) for n in rare}
    head, out = "\n".join(out) + "\n", ["The code that runs there, as it is now. Don't read it again." + (" A > after the number marks the lines that do it: they run or draw at this touch and hardly at any other." if marks else "")]
    left = lines
    for (f, start), _ in weight.most_common():
        x, hit = where[(f, start)]
        rows, lo, hi = a.read(f).split("\n"), x["start"], x["end"]
        show = set(range(lo, hi + 1))
        if hi - lo > 40:  # of a long one only what ran, and the lines around it
            show = {n for h in [*hit, x["line"]] for n in range(max(lo, h - 2), min(hi, h + 2) + 1)} | {hi}
            show |= {n for h in hit if (f, h) in marks for n in _around(rows, h, lo)}
            seen = sorted(show)
            show |= {n for p, q in zip(seen, seen[1:]) if q - p <= 13 for n in range(p, q)}  # a small gap only raises questions
        if len(show) > left:
            continue
        left -= len(show)
        text, last = [], lo - 1
        for n in sorted(show):
            if n > last + 1:
                text.append(f"  ... lines {last + 1}-{n - 1} left out, they have to do with other things")
            text.append(f"{n:5}{'>' if (f, n) in marks else ''}\t{rows[n - 1]}")
            last = n
        out.append(f"{f}, lines {lo}-{hi}:\n" + "\n".join(text))
    return head, "\n".join(out) + "\n"
