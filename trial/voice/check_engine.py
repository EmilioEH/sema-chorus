"""Is the engine itself healthy? Two models of one family wrote "don'm" and "don'd", also at a very low heat, where a
healthy model never does. This asks for the likeliest next pieces right after "I don'", with one engine setting changed at a time.

  python3 check_engine.py --server PATH/llama-server --model FILE --name NAME [-- extra server flags]
"""
import argparse, json, subprocess, sys, time, urllib.request
import run

ap = argparse.ArgumentParser()
ap.add_argument("--server"); ap.add_argument("--model"); ap.add_argument("--name"); ap.add_argument("extra", nargs="*")
a = ap.parse_args()
system = (run.HERE / "prompt.txt").read_text().strip()
messages = {m["id"]: m for m in json.loads((run.HERE / "messages.json").read_text())}
log = open(f"server-{a.name}.log", "w")
server = subprocess.Popen([a.server, "-m", a.model, "--port", "8099", "-c", "8192", "-np", "1", "-t", "4", "--jinja", "--special", "--no-webui", *a.extra], stdout=log, stderr=log)
try:
    for _ in range(300):
        if server.poll() is not None: sys.exit(f"{a.name}: the server stopped\n" + open(log.name).read()[-1500:])
        try:
            if json.load(urllib.request.urlopen(run.URL + "/health", timeout=5)).get("status") == "ok": break
        except Exception: time.sleep(1)
    for id, start in [("kn1", " I don'"), ("ro2", " I don'"), ("kn5", " I don'"), ("op5", " I don'"), ("st5", " I don'")]:
        text = run.prompt_for(messages[id], system)
        for cache in [False, True]:
            r = run.post("/completion", {"prompt": text + start.strip(), "n_predict": 1, "temperature": 0, "n_probs": 5, "cache_prompt": cache})
            top = r["completion_probabilities"][0]
            top = top.get("top_logprobs") or top.get("top_probs") or top.get("probs")
            print(f"NEXT {a.name} {id} cache={cache} " + " ".join(f"{t['token']!r}:{t.get('logprob', t.get('prob')):.3f}" for t in top), flush=True)
    for id in ["kn1", "ro2", "ca4", "op3", "op6", "st2"]:
        r = run.post("/completion", {"prompt": run.prompt_for(messages[id], system), "n_predict": 80, "temperature": 0, "cache_prompt": True})
        print(f"GREEDY {a.name} {id} {r['content']!r}", flush=True)
finally:
    server.kill(); server.wait()
