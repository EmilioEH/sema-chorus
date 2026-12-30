"""Past changes to the same app that look like this one, as worked examples. Only from before the job starts."""
import collections
import math
import re
import subprocess

STOP = set("a an and are as at be but by can do for from he his i if in into is it its just like make me my new no not of on one or our out show so some that the them then there they this to too up was way we when with you your should".split())


def _words(text):
    text = re.sub(r"([a-z])([A-Z])", r"\1 \2", text)
    return [re.sub(r"(ies)$", "y", re.sub(r"(ing|ed|es|s)$", "", w)) for w in re.findall(r"[a-z]{3,}", text.lower()) if w not in STOP]


def _git(repo, *args):
    return subprocess.run(["git", "-C", str(repo), *args], capture_output=True, text=True, errors="replace", check=True).stdout


def past_changes(repo, start):
    """[{sha, message, diff}] for every change up to and including the start, newest first. Nothing later can get in."""
    out = []
    raw = _git(repo, "log", start, "--no-merges", "--format=%x01%H%x02%B%x02", "-p", "-U4", "--", "*/src/main/*.kt")
    for part in raw.split("\x01")[1:]:
        sha, message, diff = part.split("\x02", 2)
        out.append({"sha": sha, "message": re.sub(r"\n*(Co-Authored-By|Claude-Session).*", "", message.strip(), flags=re.S), "diff": diff.strip()})
    return out


def _hunks(diff):
    for f in re.split(r"^diff --git ", diff, flags=re.M)[1:]:
        name = re.search(r"^\+\+\+ b/(.+)$", f, re.M)
        if not name:
            continue
        for h in re.split(r"^(?=@@ )", f, flags=re.M)[1:]:
            yield name.group(1), h.rstrip()


class Past:
    """The app's own history as a tool: first the list of changes that fit some words, then one of them in full. Nothing after the start."""

    def __init__(self, repo, start):
        self.all = [p for p in past_changes(repo, start) if p["diff"]]
        self.names = {p["sha"][:6]: p for p in self.all}

    def find(self, words):
        want = list(dict.fromkeys(_words(words)))
        rows = []
        texts = [(p, collections.Counter(_words(p["message"])), collections.Counter(_words("\n".join(l for l in p["diff"].split("\n") if l.startswith("+"))))) for p in self.all]
        rare = {w: math.log(1 + len(texts) / (1 + sum(1 for _, a, b in texts if a[w] or b[w]))) for w in want}
        for p, said, coded in texts:
            size = 1 + sum(coded.values()) / 1500
            score = sum(rare[w] * (1.5 * bool(said[w]) + min(coded[w], 6) * 0.2) for w in want) / size ** 0.5
            if score > 0:
                rows.append((score, p))
        rows.sort(key=lambda r: -r[0])
        if not rows:
            return "No past change has these words. Try others."
        out = []
        for _, p in rows[:8]:
            files = sorted({n.split("/")[-1] for n, _ in _hunks(p["diff"])})
            out.append(f"{p['sha'][:6]}: {p['message'].splitlines()[0][:150]}   ({', '.join(files[:6])})")
        return "Past changes, the best fit first. Use Past with an id to see how it was done:\n" + "\n".join(out)

    def show(self, sha, words="", size=7000):
        p = self.names.get(str(sha).strip()[:6])
        if not p:
            return "There is no past change with that id. Search with words first."
        want = set(_words(words + " " + p["message"].splitlines()[0]))
        hunks = [(n, h) for n, h in _hunks(p["diff"]) if re.sub(r"^[+-]import .*$|^@@.*$|^ .*$", "", h, flags=re.M).strip()]
        ranked = sorted(range(len(hunks)), key=lambda i: -sum(w in want for w in _words(hunks[i][1])))
        keep, room = set(), size
        for i in ranked:
            if len(hunks[i][1]) <= room:
                keep.add(i)
                room -= len(hunks[i][1])
        text = "\n".join(f"{hunks[i][0].split('/')[-1]}\n{hunks[i][1]}" for i in sorted(keep))
        left = len(hunks) - len(keep)
        return f"{p['message'][:600]}\n\n{text}" + (f"\n\n({left} smaller or longer parts are left out)" if left else "") + "\n\nThe app may have changed since. Read the code as it is now before you copy a way of doing it."


def similar(repo, start, request, count=2, size=3200):
    """The most similar past changes, each cut down to the parts that carry it."""
    past = past_changes(repo, start)
    want = set(_words(request))
    seen_in = collections.Counter(w for p in past for w in set(_words(p["message"])))
    scored = []
    for p in past:
        added = [l for l in p["diff"].split("\n") if l.startswith("+") and not l.startswith("+++")]
        if not 3 <= len(added) <= 260:
            continue
        said, coded = collections.Counter(_words(p["message"])), collections.Counter(_words("\n".join(added)))
        score = sum(math.log(1 + len(past) / (1 + seen_in[w])) * ((1 if said[w] else 0) + min(coded[w], 5) * 0.12) for w in want)
        scored.append((score / (1 + len(added) / 400), p))
    scored.sort(key=lambda x: -x[0])
    out = []
    for score, p in scored[:count]:
        if score <= 0:
            continue
        rows, used = [], 0
        ranked = sorted(_hunks(p["diff"]), key=lambda h: -sum(w in want for w in _words(h[1])) - 0.01 * h[1].count("\n+"))
        for name, h in ranked:
            if re.sub(r"^[+-]import .*$|^@@.*$|^ .*$", "", h, flags=re.M).strip() == "":
                continue
            if used + len(h) > size:
                continue
            rows.append(f"{name.split('/')[-1]}\n{h}")
            used += len(h)
        if rows:
            out.append(f"Past change: {p['message'][:300]}\n" + "\n".join(rows))
    return out
