"""Finds the code a wish is about: code searches the whole app for words, a model says which words, looks at what was found, and can say
"not here, show me this instead". Code does the searching, so nothing is made up, and a name that doesn't exist is told at once."""
import collections
import json
import math
import re

from . import glossary, guide, model as M

LONG = 60  # a longer piece is searched in parts of this many lines
STOP = set("""a an the and or but if when then i me my we you it its it's this that these those is are was were be been do does don't shouldn't should would could can can't will just not no
of in on at to for from with by as so too also only still there here one ones some any all more most get gets got make makes made have has had want need needed isn't aren't instead like thing things
app screen please let show shows put use new about""".split())


def stem(w):
    w = w.lower()
    for end, less in (("ies", "y"), ("sses", "ss"), ("ing", ""), ("ed", ""), ("es", "e"), ("s", "")):
        if w.endswith(end) and len(w) - len(end) >= 3 and not w.endswith("ss"):
            w = w[:-len(end)] + less
            break
    return re.sub(r"(.)\1$", r"\1", w.rstrip("e")) or w


def words(text):
    """The words in code or in a sentence: fontSearchBox is font, search and box."""
    return [stem(w) for w in re.findall(r"[A-Z]+(?![a-z])|[A-Z]?[a-z]+|\d+", text) if len(w) > 1]


class Finder:
    def __init__(self, repo):
        self.repo, self.pieces, self.often = repo, [], collections.Counter()
        for f in repo.kotlin(True):
            rows, here = repo.ws.read(f).split("\n"), []
            tops = [d for d in repo.decls(f) if d["kind"] in ("fun", "class", "object", "interface", "val", "var")]
            own = {}
            for d in sorted(tops, key=lambda d: d["start"] - d["end"]):  # the innermost one wins each line
                for n in range(d["start"], d["end"] + 1):
                    if d["kind"] in ("fun", "class", "object", "interface") or not d["in"] or d["end"] - d["start"] > 3:
                        own[n] = d
            n = 1
            while n <= len(rows):
                d, a = own.get(n), n
                while n <= len(rows) and own.get(n) is d and n - a < LONG:
                    n += 1
                if d or any(r.strip() and not r.startswith(("import ", "package ")) for r in rows[a - 1:n - 1]):
                    here.append((d, a, n - 1))
            for d, a, b in here:
                body = "\n".join(rows[a - 1:b])
                name = f"{d['in'] + '.' if d and d.get('in') else ''}{d['name']}" if d else ""
                count = collections.Counter(words(re.sub(r"\bimport .*", "", body)))
                for w in words(name) + words(f.rsplit("/", 1)[-1][:-3]):
                    count[w] += 4
                for w in words((d or {}).get("doc") or ""):
                    count[w] += 2
                for s in re.findall(r'"([^"\n]{2,80})"', body) + re.findall(r"//\s*(.*)|^\s*/?\*+\s*(.*)", body, re.M):
                    for w in words(s if isinstance(s, str) else " ".join(s)):
                        count[w] += 1.5
                self.pieces.append({"file": f, "name": name, "a": a, "b": b, "doc": (d or {}).get("doc") or "", "count": count, "size": sum(count.values())})
                self.often.update(count.keys())
        self.mean = sum(p["size"] for p in self.pieces) / max(1, len(self.pieces))

    def search(self, said, most=12, weight=None):
        """The pieces that hold these words, the best first. Rare words count more."""
        want = collections.Counter()
        for w, k in [(w, 1.0) for w in said] if not isinstance(said, dict) else said.items():
            for s in words(w):
                want[s] = max(want[s], k)
        n, out = len(self.pieces), []
        for p in self.pieces:
            score, hit = 0.0, []
            for w, k in want.items():
                c = p["count"].get(w, 0)
                if c:
                    score += k * math.log(1 + (n - self.often[w] + 0.5) / (self.often[w] + 0.5)) * c * 2.2 / (c + 1.2 * (0.4 + 0.6 * p["size"] / self.mean))
                    hit.append(w)
            if score:
                out.append((score * (0.5 + 0.5 * len(hit) / len(want)), p))
        out.sort(key=lambda x: -x[0])
        return out[:most]


def wish_words(request):
    return [w for w in re.findall(r"[A-Za-z][A-Za-z']+", request) if w.lower() not in STOP]


ASK = """Emilio wrote about his Android app:
{request}
{glossary}
Find the code that has to change for it. Don't solve it yet. Code searches the whole app for you, you say for what, and you look at what it finds.

{map}

A search for the words of his wish found these pieces, the best first. Maybe the right one isn't among them: what he calls something often has another name in the code.
{found}

Each time you answer with JSON:
"today": one or two sentences: what he sees today and which code does it, only as far as you have seen it. Say plainly what you haven't found yet.
"search": up to 8 words that could stand in the code you still miss: other names for what he means, as a programmer would call it. Empty when nothing is missing.
"open": up to 4 pieces to read next: a name like BoardEditor.addItem, or a file with lines like "Fonts.kt 100-160". Empty when nothing is missing.
"places": the lines that have to change, only lines that you have read here: "file", "first", "last", and "why": what these lines do today. Everywhere the change is needed, and no place that stays as it is. Empty as long as you haven't read them."""

MORE = """{told}
{last}Answer with the same JSON."""

SCHEMA = {"type": "object", "additionalProperties": False, "required": ["today", "search", "open", "places"], "properties": {
    "today": {"type": "string", "maxLength": 600},
    "search": {"type": "array", "maxItems": 8, "items": {"type": "string", "maxLength": 30}},
    "open": {"type": "array", "maxItems": 4, "items": {"type": "string", "maxLength": 80}},
    "places": {"type": "array", "maxItems": 5, "items": {"type": "object", "additionalProperties": False, "required": ["file", "first", "last", "why"], "properties": {
        "file": {"type": "string", "maxLength": 100}, "first": {"type": "integer"}, "last": {"type": "integer"}, "why": {"type": "string", "maxLength": 300}}}}}}


class Look:
    """What was read so far, so that nothing is shown twice and no place is taken that nobody read."""

    def __init__(self, repo, finder=None):
        self.repo, self.finder, self.seen = repo, finder or Finder(repo), collections.defaultdict(set)

    def line(self, p, want=()):
        rows = self.repo.ws.read(p["file"]).split("\n")
        marks = [stem(w) for w in want]
        best = sorted(range(p["a"], p["b"] + 1), key=lambda n: -len({w for w in words(rows[n - 1]) if w in marks}))[:2] if marks else []
        hits = [f"{n}: {rows[n - 1].strip()[:110]}" for n in sorted(best) if set(words(rows[n - 1])) & set(marks)]
        doc = re.sub(r"\s+", " ", p["doc"])[:110]
        return f"- {p['name'] or 'top of the file'} ({p['file'].rsplit('/', 1)[-1]} {p['a']}-{p['b']})" + (f": {doc}" if doc else "") + "".join("\n    " + h for h in hits)

    def found(self, want, most=12):
        flat = [s for w in want for s in re.findall(r"[A-Z]+(?![a-z])|[A-Z]?[a-z]+", w)]
        return "\n".join(self.line(p, flat) for _, p in self.finder.search(want, most)) or "Nothing in the app holds these words."

    def show(self, f, a, b, mark=()):
        rows = self.repo.ws.read(f).split("\n")
        a, b = max(1, a), min(b, len(rows))
        at = [n for n in range(a, b + 1) if n not in self.seen[f]]
        self.seen[f].update(at)
        if not at:
            return f"{f.rsplit('/', 1)[-1]} {a}-{b} stands above already."
        return f"{f}, lines {at[0]}-{at[-1]}:\n" + "\n".join(f"{n:5}\t{rows[n - 1]}" for n in at)

    def file(self, name):
        name = name.strip().split(" ")[0].split(":")[0]
        fs = self.repo.kotlin(True)
        return next((f for f in fs if f == name), None) or next((f for f in fs if f.rsplit("/", 1)[-1] == name.rsplit("/", 1)[-1]), None)

    def known(self, what):
        """Lines that it has read already: a small model likes to ask for them again and again."""
        m = re.search(r"\.kt\D*(\d+)\s*-\s*(\d+)", what)
        f = self.file(what) if m else None
        return bool(f) and all(n in self.seen[f] for n in range(int(m[1]), min(int(m[2]), self.repo.ws.read(f).count("\n") + 1) + 1))

    def open(self, what):
        f = self.file(what) if ".kt" in what else None
        ns = [int(n) for n in re.findall(r"\d+", what.split(".kt", 1)[1])] if f else []
        if f and ns:
            return self.show(f, ns[0], min(max(ns[-1], ns[0] + 10), ns[0] + 110))
        if f and not re.search(r"\.kt\W+\w", what):
            return f"What {f.rsplit('/', 1)[-1]} holds: " + "; ".join(f"{d['name']} {d['start']}-{d['end']}" for d in self.repo.decls(f) if d["kind"] in ("fun", "class", "object") and not (d["in"] and d["kind"] == "val"))[:1800]
        parts = re.findall(r"\w+", what.split(".kt", 1)[1] if f else what.split("(")[0])
        if not parts:
            return f"There is nothing called {what!r}."
        hits = [(g, d) for g in ([f] if f else self.repo.kotlin(True)) for d in self.repo.decls(g) if d["name"] == parts[-1] and d["kind"] in ("fun", "class", "object", "interface", "val", "var")]
        if len(parts) > 1 and any(d["in"] == parts[-2] for _, d in hits):
            hits = [x for x in hits if x[1]["in"] == parts[-2]]
        hits.sort(key=lambda x: (x[1]["kind"] not in ("fun", "class", "object", "interface"), bool(x[1]["in"]) and x[1]["kind"] in ("val", "var")))
        if not hits:
            near = self.found([parts[-1]], 4)
            return f"The app has nothing called {parts[-1]}. The closest:\n{near}"
        out = []
        for g, d in hits[:2]:
            if d["end"] - d["start"] > 110:
                inside = [x for x in self.repo.decls(g) if d["start"] < x["start"] and x["end"] <= d["end"] and x["kind"] == "fun"]
                out.append(self.show(g, d["start"], d["start"] + 50) + f"\n{d['name']} goes on to line {d['end']}." + (" In it: " + "; ".join(f"{x['name']} {x['start']}-{x['end']}" for x in inside)[:1500] if inside else "") + " Ask for lines of it if you need them.")
            else:
                out.append(self.show(g, d["start"], d["end"]))
        name = parts[-1]
        used = [(g, n, r.strip()[:100]) for g in self.repo.kotlin(True) for n, r in enumerate(self.repo.ws.read(g).split("\n"), 1)
                if re.search(rf"\b{name}\b", r) and not re.match(r"\s*(import|//|\*|/\*)", r) and not any(g == h and d["start"] <= n <= d["end"] for h, d in hits[:2])]
        if used:
            out.append(f"{name} is used in " + "; ".join(f"{g.rsplit('/', 1)[-1]} {n}: {r}" for g, n, r in used[:6]) + (f" and {len(used) - 6} more" if len(used) > 6 else ""))
        return "\n".join(out)

    def good(self, places):
        """(the places that can be taken, what is wrong with the others)"""
        ok, bad = [], []
        for p in places:
            f = self.file(p["file"]) if ".kt" in p["file"] else None
            if not f:
                bad.append(f"There is no file {p['file']!r}.")
            elif p["last"] < p["first"] or p["last"] - p["first"] > 90 or not any(n in self.seen[f] for n in range(p["first"], p["last"] + 1)):
                bad.append(f"{f.rsplit('/', 1)[-1]} {p['first']}-{p['last']}: " + ("you haven't read these lines, open them first." if p["first"] <= p["last"] <= p["first"] + 90 else "that isn't one place, take only the lines that change."))
            else:
                ok.append({**p, "file": f})
        return ok, bad


def find(repo, request, llm, log=None, rounds=6, room=52_000, think=900, look=None):
    """Returns (places, look, what it said about today). room: letters of code it may read in all."""
    look = look or Look(repo)
    talk = [{"role": "user", "content": ASK.format(request=request, glossary=glossary.words(request), map=repo.map(), found=look.found(wish_words(request))) + guide.add("find")}]
    best, today, asked = [], "", set()
    for n in range(rounds):
        r = llm.chat(talk, max_tokens=1100, think=think, schema=SCHEMA, role="find", temperature=0.4, effort="low")
        d = M.load(r["content"])
        if not isinstance(d, dict) or not isinstance(d.get("places"), list):
            continue
        today = d.get("today") or today
        ok, bad = look.good(d["places"])
        best = ok or best
        new = [w for w in d["search"] if w.lower() not in asked]
        opens = [o for o in d["open"] if o not in asked and not look.known(o)]
        asked |= {w.lower() for w in new} | set(opens)
        if log is not None:
            log.append({"tool": "find", "args": {"search": new, "open": opens, "places": d["places"]}, "told": today[:600]})
        if ok and not bad and not new and not opens:
            break
        told = list(bad)
        if new:
            told.append("Found for " + ", ".join(new) + ":\n" + look.found(new, 8))
        told += [look.open(o) for o in opens]
        if not told:
            told = ["You named no place yet, and nothing to look at. Search for other words, or open a piece from the lists above."]
        text = "\n\n".join(told)
        room -= len(text)
        talk += [{"role": "assistant", "content": json.dumps(d, ensure_ascii=False)},
                 {"role": "user", "content": MORE.format(told=text[:16_000], last="This is the last time: name the places now, from the lines you have read.\n" if n == rounds - 2 or room < 8000 else "")}]
        if room < 0:
            break
    return best, look, today


def brief(repo, places, today, lines=230):
    """The same that the map gives: (what was found, the code there). The lines that have to change have a > after the number."""
    head = "Where this is in the app now. Someone searched the code for it:\n" + (f"{today}\n" if today else "") + "".join(f"- {p['file'].rsplit('/', 1)[-1]} {p['first']}-{p['last']}: {p['why']}\n" for p in places)
    show, marks = {}, collections.defaultdict(set)
    for p in places:
        f, rows = p["file"], repo.ws.read(p["file"]).split("\n")
        around = [d for d in repo.decls(f) if d["kind"] in ("fun", "class", "object", "val", "var") and d["start"] <= p["first"] and p["last"] <= d["end"]]
        d = min(around, key=lambda d: d["end"] - d["start"], default=None)
        lo, hi = (d["start"], d["end"]) if d and d["end"] - d["start"] <= 70 else (max(1, p["first"] - 18), min(len(rows), p["last"] + 18))
        show.setdefault(f, set()).update(range(lo, hi + 1))
        if d and d["start"] < lo:
            show[f].add(d["start"])
        marks[f] |= set(range(p["first"], p["last"] + 1))
    out, left = ["The code there, as it is now. Don't read it again. A > after the number marks the lines that have to change or that do it today."], lines
    for f, ns in show.items():
        rows, ns = repo.ws.read(f).split("\n"), sorted(ns)[:left]
        left -= len(ns)
        if ns:
            out.append(f"{f}, lines {ns[0]}-{ns[-1]}:\n" + "\n".join(("  ...\n" if i and n != ns[i - 1] + 1 else "") + f"{n:5}{'>' if n in marks[f] else ''}\t{rows[n - 1]}" for i, n in enumerate(ns)))
    return head + "\n", "\n".join(out) + "\n"
