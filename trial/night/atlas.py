"""A map of an app made by using it: which of its own lines run at each touch. No model needed.

The tour does everything once in the app as it is now and notes the lines that ran. A line that runs at one touch and at few others
is the place where that touch is handled. So the coder starts there and does not have to search."""
import collections
import pathlib
import re

from . import app, kt, model as M, tour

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
        had, start = set(), set()
        for steps, shots in rows:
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

        self.parts = self._parts(files, start)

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
                out.append((sum(1 / self.often[(f, n)] for n in lines), f, hits[0][1], lines))
        return sorted(out, key=lambda x: -x[0])[:most]

    def happens(self, i):
        """What the last touch of way i does in the app as it is, in a few words."""
        steps, shots, _ = self.ways[i]
        lines = [tour.PLACE.sub("", l.strip()) for l in tour._lines(tour._sizes(tour._items(app._step(shots[-2], shots[-1]))))]
        keep = [l.removesuffix(", proportions changed") for l in lines if not l.startswith(("The drawing", "moved: ", "No buttons or words", "saved camera", "saved place"))]
        moved = [l for l in lines if l.startswith("saved place")]
        first = [l for l in keep if l.startswith(("saved ", "the letters"))] + moved
        rest = [re.sub(r"^\+? ?\[\w+\] | in a window on top, use its words", "", l) for l in keep if l not in first and not l.startswith("gone: ") and l != "The screen now:"]
        rest = [l for l in rest if l not in ('"Undo"', '"Redo"', "the open board, behind everything else")]
        text = "; ".join(first) + ("; " if first and rest else "") + ("it shows " + ", ".join(rest[:5]) + (f" and {len(rest) - 5} more" if len(rest) > 5 else "") if rest else "")
        drawn = [l for l in lines if l.startswith("The drawing")]
        return (text or ("only the drawing changes" if drawn else "nothing that can be seen"))[:170]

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

Code used the app as it is now, before the change, in every way it could find. Each line is one way: the touches, and after the colon what the last touch does.
{board}

{menu}

And these are the parts his screen is made of, by their names in the code:
{parts}

Which of these does he talk about? Fill in:
"about": "touch" if he wants something else to happen at a touch or after it. "part" if he wants a part of the screen itself to be different, to have something new or to be able to go away.
"ways": for a touch, one to three numbers from the list, the closest first: the way he takes when he meets what he wants to be different, on the same kind of thing. For a part, an empty list.
"part": for a part, its name from the second list. For a touch, empty.
"now": what that does today that he wants different, in one short sentence.
"then": what he should see instead, in one to three short sentences: after the same touches, or on that part of the screen. Go by his words in their simple and usual meaning, and name what stays as it is."""

PICK_SCHEMA = {"type": "object", "additionalProperties": False, "required": ["about", "ways", "part", "now", "then"], "properties": {
    "about": {"type": "string", "enum": ["touch", "part"]}, "part": {"type": "string", "maxLength": 60},
    "ways": {"type": "array", "maxItems": 3, "items": {"type": "integer"}},
    "now": {"type": "string", "minLength": 10, "maxLength": 250}, "then": {"type": "string", "minLength": 10, "maxLength": 500}}}


def draw(work, old, log=None):
    """Uses the app as it is and returns its map, or None when that can't be done."""
    old = pathlib.Path(old)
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
    ask = PICK.format(request=request, board=getattr(a, "board", ""), menu="\n".join(f"{i}. {w}" for i, w in menu), parts="\n".join("- " + p for p in a.part_menu()))
    d = M.load(llm.chat([{"role": "user", "content": ask}], max_tokens=600, think=600, schema=PICK_SCHEMA, role="pick", temperature=0.4, effort="low")["content"])
    if not isinstance(d, dict) or not isinstance(d.get("ways"), list):
        return None
    known = {i for i, _ in menu}
    d["ways"] = [i for i in dict.fromkeys(d["ways"]) if i in known]
    d["part"] = d["part"] if d.get("part") in a.parts else ""
    if d["ways"] and d["part"]:  # one place to start is better than two
        d["ways" if d.get("about") == "part" else "part"] = [] if d.get("about") == "part" else ""
    return d


def brief(a, d, lines=180):
    """What the coder starts with: what happens at that touch today, and the code that runs there."""
    if not d or not (d["ways"] or d["part"]):
        return ""
    out = ["Where this is in the app now. Code used the app and noted which of its lines ran:"]
    weight, where = collections.Counter(), {}
    if d["part"]:
        f, x = a.parts[d["part"]]
        used = [(g, n) for g in a.files for n, l in enumerate(a.read(g).split("\n"), 1) if re.search(rf"(?<!fun )\b{d['part']}\(", l)][:2]
        out.append(f"- the part of the screen he talks about is {d['part']} ({f.rsplit('/', 1)[-1]} {x['start']}-{x['end']})" + "".join(f", it is put on the screen in {g.rsplit('/', 1)[-1]} line {n}" for g, n in used))
        weight[(f, x["start"])], where[(f, x["start"])] = 9, (x, list(range(x["start"], x["end"] + 1)))
        for g, n in used:
            weight[(g, -n)], where[(g, -n)] = 8, ({**x, "start": max(1, n - 12), "end": n + 14, "line": n}, [n])
    for rank, i in enumerate(d["ways"]):
        spots = a.places(i)
        out.append(f"- {gesture(a.ways[i][0])}: {a.happens(i)}\n  runs, the most telling first: " + "; ".join(f"{x['in'] + '.' if x['in'] else ''}{x['name']} ({f.rsplit('/', 1)[-1]} {x['start']}-{x['end']})" for _, f, x, _ in spots))
        top = spots[0][0] if spots else 1
        for w, f, x, hit in spots:
            weight[(f, x["start"])] += w / top / (rank + 1)
            where[(f, x["start"])] = (x, hit)
    out.append(f"Today: {d['now']}\nWanted: {d['then']}\n(Somebody else worked these two out from his words. If they don't fit his words, his words count.)")
    out.append("The code that runs there, as it is now. Don't read it again:")
    left = lines
    for (f, start), _ in weight.most_common():
        x, hit = where[(f, start)]
        rows, lo, hi = a.read(f).split("\n"), x["start"], x["end"]
        show = set(range(lo, hi + 1))
        if hi - lo > 40:  # of a long one only what ran, and the lines around it
            show = {n for h in [*hit, x["line"]] for n in range(max(lo, h - 2), min(hi, h + 2) + 1)} | {hi}
        if len(show) > left:
            continue
        left -= len(show)
        text, last = [], lo - 1
        for n in sorted(show):
            if n > last + 1:
                text.append(f"  ... lines {last + 1}-{n - 1} don't run at this touch")
            text.append(f"{n:5}\t{rows[n - 1]}")
            last = n
        out.append(f"{f}, lines {lo}-{hi}:\n" + "\n".join(text))
    return "\n".join(out) + "\n"
