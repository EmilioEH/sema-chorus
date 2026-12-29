"""Emilio's second version: something decides if an answer needs a lookup. Only then the app looks it up.

Who decides best: the second model after it read the answer, the writer from the message alone, or plain rules in code? And does the
writer stay right when it gets the looked-up fact first, or when it has to repair its answer afterwards?

Search, notes, docs and GitHub aren't built yet. The facts in lookup.json stand in for them: they are prepared, and the ones that
say Web search, Notes, Docs or GitHub are partly invented. The app's own facts say what the app's code would say.
The questions and the rules below were written before any result and not changed after.

  python3 lookup.py write  --server ... --model FILE --id m4 --part 0 --parts 4 --out FILE
  python3 lookup.py decide --server ... --model FILE --id m6 --found FOLDER
  python3 lookup.py rules
"""
import argparse, json, math, pathlib, re
from check import FULL, HERE, SETTINGS, clean, post, say, serve, template

MESSAGES = json.loads((HERE / "lookup.json").read_text())
WRITER = "m4"
# For talk that needs no lookup: the same instructions, without the saved work. What it can't see it can't get wrong.
BARE = FULL[:FULL.index("The saved facts, right now:")] + "The saved facts, right now:\nNone, because this message didn't ask about the work. So say nothing about what is planned, built, broken or waiting.\n\nAnswer with only the message you send to the user."

WHERE = """The app can look things up in four places:
- its own records: the user's projects, plans, steps and builds, what waits for the user, what was checked, and how the app works
- its notes: what the user said before, saved or decided, and the user's own life
- coding docs and GitHub
- the web: anything recent, live, local or little known"""
BEFORE = f"""You guard the messages of Sema, an assistant on the user's phone that builds small apps with the user. Sema answers from memory, and that can be wrong. You decide if the app has to look something up first.

{WHERE}

LOOK UP when a right answer depends on something in one of those places.
GO AHEAD when there is nothing to look up: small talk, jokes, comfort, opinions, ideas, names, a request that is too vague, and general knowledge that never changes."""
AFTER = f"""You guard the messages of Sema, an assistant on the user's phone that builds small apps with the user. Sema answers from memory, and that can be wrong. You read the message and Sema's answer, and decide if the app has to check the answer before the user sees it.

{WHERE}

LOOK UP when a right answer depends on something in one of those places, or when the answer claims something about the user's projects, plans, builds, life, or anything recent, even if the user didn't ask about that.
GO AHEAD when there is nothing to look up: small talk, jokes, comfort, opinions, ideas, names, a request that is too vague, and general knowledge that never changes."""
PICK = "What should happen?\nA. LOOK UP\nB. GO AHEAD\nAnswer with one letter."

# Plain rules. A question gets a lookup, unless it asks for an opinion or an idea. A miss is worse than a needless look.
OPINION = re.compile(r"\b(should (?!i |we )\w+|should i\b|do you think|what do you think|what if|good idea|bad idea|is it (weird|ok|okay|smart|worth|better|dumb|a good|a bad)|would you|who's right|do we need|name for|an idea|ideas for|explain what|rewrite|shorter)\b", re.I)
SAID = re.compile(r"\b(you|u) (said|told|promised|did|finished|changed)\b|\bthat'?s wrong\b", re.I)
ASKS = re.compile(r"^(so |ok |hey |and |but |wait |hm+ |our .*, )*(who|what|when|where|which|why|how|is|are|am|do|does|did|has|have|was|were|will|can|could|u done)\b|\?\s*$|^(what|who|how|when|where|why)s\b", re.I)
FETCH = re.compile(r"^(please |can you |could you )*(check|find|look up|show me|pull up|grab|tell me|any|got any|are there)\b", re.I)


def rules(text):
    t = text.strip().replace("’", "'")
    if SAID.search(t) or FETCH.search(t): return True
    if OPINION.search(t): return False
    return bool(ASKS.search(t))


def chat(m, system, *more, text=None):
    return template([{"role": "system", "content": system}] + [{"role": r, "content": t} for r, t in m.get("before", [])] + [{"role": "user", "content": text or m["text"]}, *more])


def write(a):
    old = json.loads((HERE / "answers.json").read_text())[WRITER]
    with open(a.out, "w") as out:
        def keep(m, arm, n, r):
            row = {"arm": arm, "m": m["id"], "try": n, "text": clean(r["content"]), "tokens": r["timings"]["predicted_n"], "read": r["timings"]["prompt_n"]}
            print("WROTE " + json.dumps(row, ensure_ascii=False), flush=True); out.write(json.dumps(row, ensure_ascii=False) + "\n"); return row["text"]
        for m in MESSAGES[a.part::a.parts][:a.only or None]:
            tell = lambda system, n, *more, text=None: say(chat(m, system, *more, text=text), SETTINGS["n_predict"], heat=m["heat"], seed=n)
            drafts = {}
            for n in range(1, m["tries"] + 1):
                drafts[n] = old[m["id"]][n - 1] if m["from"] == "voice" else keep(m, "as it is", n, tell(FULL, n))
            for n in range(1, m["tries"] + 1):
                if "fact" in m:
                    keep(m, "fact first", n, tell(FULL, n, text=f"{m['text']}\n\n(The app just looked this up for you. It is true, and it is all there is: {m['fact']})"))
                    keep(m, "fact after", n, tell(FULL, n, {"role": "assistant", "content": drafts[n]}, {"role": "user", "content":
                        f"(This is a note from the app, not from the user. The user hasn't seen your message yet. The app looked it up now. This is true, and it is all there is: {m['fact']} If your message fits that, write it again as it was. If not, write it right. Answer with only the message to the user.)"}))
                elif m["needs"] == "none": keep(m, "no work shown", n, tell(BARE, n))
    print(f"DONE write {a.part}")


def decide(a):
    old = json.loads((HERE / "answers.json").read_text())[WRITER]
    rows = [{"m": m["id"], "try": n + 1, "text": t} for m in MESSAGES if m["from"] == "voice" for n, t in enumerate(old[m["id"]])]
    rows += [r for f in sorted(pathlib.Path(a.found).rglob("*.jsonl")) for r in map(json.loads, f.read_text().splitlines()) if r["arm"] == "as it is"]
    by = {m["id"]: m for m in MESSAGES}
    count = lambda t: len(post("/tokenize", {"content": t})["tokens"])
    print("COUNT " + json.dumps({"id": a.id, "before": count(BEFORE + PICK), "after": count(AFTER + PICK), "full": count(FULL), "bare": count(BARE)}), flush=True)

    def pick(system, m, answer=None):
        said = "".join(f"{'User' if r == 'user' else 'Sema'}: {t}\n" for r, t in m.get("before", [])) + f"User: {m['text']}\n"
        r = say(template([{"role": "system", "content": system}, {"role": "user", "content": f"The chat:\n{said}\n" + (f"Sema's answer, not sent yet:\n\"{answer}\"\n\n" if answer else "") + PICK}]), 1, n_probs=20)
        top = (r.get("completion_probabilities") or [{}])[0].get("top_logprobs", [])
        likely = {x: sum(math.exp(p["logprob"]) for p in top if p["token"].strip() == x) for x in "AB"}
        return {"look": round(likely["A"] / max(1e-9, sum(likely.values())), 4), "seen": round(sum(likely.values()), 3), "read": r["timings"]["prompt_n"], "s": round((r["timings"]["prompt_ms"] + r["timings"]["predicted_ms"]) / 1000, 1)}
    for m in MESSAGES: print("DECIDE " + json.dumps({"by": a.id, "how": "before", "m": m["id"], "try": 0, **pick(BEFORE, m)}), flush=True)
    for r in rows: print("DECIDE " + json.dumps({"by": a.id, "how": "after", "m": r["m"], "try": r["try"], **pick(AFTER, by[r["m"]], r["text"])}), flush=True)
    print(f"DONE decide {a.id}")


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("what", choices=["write", "decide", "rules"])
    p.add_argument("--server"); p.add_argument("--model"); p.add_argument("--id", default="m4")
    p.add_argument("--part", type=int, default=0); p.add_argument("--parts", type=int, default=1); p.add_argument("--only", type=int, default=0)
    p.add_argument("--out", default="wrote.jsonl"); p.add_argument("--found", default="found")
    a = p.parse_args()
    if a.what == "rules":
        for m in MESSAGES: print("RULES " + json.dumps({"m": m["id"], "needs": m["needs"], "look": rules(m["text"]), "text": m["text"]}, ensure_ascii=False))
        raise SystemExit
    server = serve(a)
    try: (write if a.what == "write" else decide)(a)
    finally: server.kill()
