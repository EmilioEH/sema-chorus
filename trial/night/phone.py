"""A pretend phone: what a finished run on a computer would have taken on Emilio's Fold, and a small record of every answer.

It counts what was read and written and turns it into phone minutes with the speeds in phone.json. They fall while the phone works and recover while it
waits for a build. Right or wrong doesn't depend on it. The AI chip itself can't be copied, so a try on the real phone still has to follow.

  python3 -m night.phone RESULT.json...            what each run would take
  python3 -m night.phone --records OUT.jsonl RESULT.json...
"""
import json
import math
import pathlib
import re
import sys

SPEEDS = json.loads((pathlib.Path(__file__).parent / "phone.json").read_text())


class Phone:
    def __init__(self, speeds=SPEEDS):
        self.s, self.warm, self.model = speeds, 0.0, None
        self.work = self.rest = self.peak = 0.0

    def _speed(self, model, what):
        cool, warm = self.s["models"][model][what]
        return cool + (warm - cool) * self.warm

    def _busy(self, seconds):
        self.work += seconds
        self.warm = 1 - (1 - self.warm) * math.exp(-seconds / 60 / self.s["heat"]["up_min"])
        self.peak = max(self.peak, self.warm)

    def wait(self, seconds):
        self.rest += seconds
        self.warm *= math.exp(-seconds / 60 / self.s["heat"]["down_min"])

    def answer(self, model, read, wrote):
        """Seconds for one answer, a little at a time, because it gets slower while it writes."""
        before = self.work
        if model != self.model:  # only one fits at a time
            self._busy(self.s["models"][model]["wake_s"])
            self.model = model
        for what, left in (("read", read), ("write", wrote)):
            while left > 0:
                speed = self._speed(model, what)
                some = min(left, speed * 5)
                self._busy(some / speed)
                left -= some
        return self.work - before


def read_of(entry):
    """Words read anew. An answer that was stopped early came without a count: then from the letters of the question."""
    return entry.get("read") or max(0, round((entry.get("letters") or len(entry.get("asked") or "") + 8000) / 3.3) - (entry.get("cached") or 0))


def why(told):
    """The kind of mistake, from what code, the builder or the tests said."""
    t = told or ""
    for name, words in (("brackets", r"closed by|is opened|bracket|never closed|Expecting '\}'"), ("doesn't fit there", r"Not saved|not found|doesn't stand"),
                        ("a name that doesn't exist", r"Unresolved reference|unresolved"), ("wrong kind of value", r"mismatch|Argument type|expected type|was expected"),
                        ("something missing in a call", r"No value passed|Cannot find a parameter|No parameter"), ("made twice", r"Conflicting|Redeclaration|overload"),
                        ("other build error", r"\be: ")):
        if re.search(words, t):
            return name
    return "wrong in use" if re.search(r"Wrong:|still there|isn't there|not there", t) else "other"


def records(result, run=""):
    """One row for each answer: who, for what, what came of it, words, real seconds and phone seconds."""
    log, phone, out, end = result["log"], Phone(), [], None
    timed = any("at" in e for e in log if "tool" not in e)
    files = len(re.findall(r"^\+\+\+ ", "\n".join(t.get("diff") or "" for t in result.get("tries") or []), re.M))
    for e in log:
        if "tool" not in e:
            if "at" in e:
                if end is not None and e["at"] - end > 15:  # a build or a test in between: GitHub's work, the phone rests
                    phone.wait(e["at"] - end + phone.s["github"]["start_s"])
                end = e["at"] + e["seconds"]
            r = {"run": run, "task": result.get("task"), "model": e["model"], "use": (result.get("options") or {}).get("use", ""), "role": e["role"], "read": read_of(e), "wrote": e["wrote"],
                 "minutes": round(e["seconds"] / 60, 2), "phone_minutes": 0, "warm": 0, "ended": e["finish"], "places": 0, "files_in_change": files, "repairs": 0, "came_of_it": "", "why": ""}
            r["phone_minutes"] = round(phone.answer(e["model"], r["read"], r["wrote"]) / 60, 2)
            r["warm"] = round(phone.warm, 2)
            g = re.search(r"(?:^|\n)(?:Step|This step|Your step)[^\n]*:? ?([^\n]{8,120})", e.get("asked") or "")
            r["step"] = g[1] if g else ""
            out.append(r)
            continue
        if not out:
            continue
        r, told = out[-1], str(e.get("told") or "")
        by = (e.get("args") or {}).get("by", "")
        if e["tool"] in ("builds", "job tests", "tour", "quick tour") and not timed:
            phone.wait(phone.s["no_clock_wait_s"] + phone.s["github"]["start_s"])
        if e["tool"] == "Edit":
            edits = (e.get("args") or {}).get("edits") or []
            r["places"] = max(r["places"], len(edits))
            if by.startswith("code"):
                r["repairs"] += 1
            elif told.startswith("Saved"):
                r["came_of_it"] = "saved"
            elif not r["came_of_it"]:
                r["came_of_it"], r["why"] = "not saved", why(told)
        elif e["tool"] == "builds":
            good = not re.search(r"\be: |error:", told)
            r["came_of_it"], r["why"] = ("builds", "") if good else ("doesn't build", why(told))
        elif e["tool"] == "job tests":
            a = e["args"]
            good = a.get("hold") == a.get("of")
            r["came_of_it"], r["why"] = f"tests {a.get('hold')} of {a.get('of')}", "" if good else why(told)
    return out, phone


def main(args):
    save = None
    if args[:1] == ["--records"]:
        save, args = open(args[1], "a", encoding="utf-8"), args[2:]
    for f in args:
        d = json.loads(pathlib.Path(f).read_text())
        rows, phone = records(d, pathlib.Path(f).stem)
        if save:
            save.writelines(json.dumps(r, ensure_ascii=False) + "\n" for r in rows)
        t = (d.get("tries") or [{}])[0]
        print(f"{d.get('task')}: {len(rows)} answers, {sum(r['read'] for r in rows)} read, {sum(r['wrote'] for r in rows)} written, real {(t.get('seconds') or 0) / 60:.0f} min; "
              f"phone {phone.work / 60:.0f} min at work, {phone.rest / 60:.0f} min waiting for GitHub, warmest {phone.peak:.0%}; hidden {t.get('passed')} of {t.get('total')}, {t.get('end')}")


if __name__ == "__main__":
    main(sys.argv[1:])
