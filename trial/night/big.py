"""How a bigger model does on a free GitHub computer: does it load, how much memory is left, how fast it is, and what it writes.
It gets the very questions of the text box change (speedtest/spark/question.json), like Spark."""
import json, os, re, subprocess, sys, threading, time, urllib.request

server, model = sys.argv[1:3]
kwargs = json.loads(os.environ.get("KWARGS") or "{}")
q = json.load(open("speedtest/spark/question.json"))
URL = "http://127.0.0.1:8099"
low = [10 ** 9]


def memory():
    while True:
        low[0] = min(low[0], int(re.search(r"MemAvailable:\s+(\d+)", open("/proc/meminfo").read())[1]) // 1024)
        time.sleep(1)


def ask(body):
    r = urllib.request.Request(URL + "/v1/chat/completions", data=json.dumps(body).encode(), headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(r, timeout=2400) as f:
        return json.load(f)


def unusable(said):
    try:
        edits = json.loads(said)["edits"]
    except Exception:
        return "not in the right form"
    flat = lambda s: "\n".join(l.strip() for l in s.split("\n")).strip()
    for e in edits:
        f = next((t for n, t in q["files"].items() if n.endswith("/" + e["file"].split("/")[-1])), None)
        if f is None or flat(e["old_string"]) not in flat(f):
            return "an edit that doesn't fit"
    return "" if edits else "no edits"


threading.Thread(target=memory, daemon=True).start()
subprocess.run("df -h / /mnt; free -m; lscpu | grep -E 'Model name'", shell=True)
t0 = time.time()
log = open("server.log", "w")
p = subprocess.Popen([server, "-m", model, "--host", "127.0.0.1", "--port", "8099", "-c", "16384", "-np", "1", "-t", "4", "--jinja", "--reasoning-format", "deepseek",
                      "--no-mmproj", "--cache-ram", "0", "-fa", "on", *os.environ.get("ARGS", "").split()], stdout=log, stderr=log)
while True:
    try:
        urllib.request.urlopen(URL + "/health", timeout=2)
        break
    except Exception:
        if p.poll() is not None or time.time() - t0 > 900:
            print("DID NOT START", p.poll(), open("server.log").read()[-3000:])
            sys.exit(1)
        time.sleep(1)
print(f"LOADED in {time.time() - t0:.0f} s, least free memory {low[0]} MB", flush=True)
for what, seeds in (("point", 2), ("write", 3)):
    for seed in range(1, seeds + 1):
        t0 = time.time()
        body = {**q[what], "seed": seed, "cache_prompt": False}
        body["chat_template_kwargs"] = {**body["chat_template_kwargs"], **kwargs}
        try:
            r = ask(body)
        except Exception as e:
            print("BROKE", what, seed, repr(e)[:300], open("server.log").read()[-1500:], flush=True)
            continue
        m, t = r["choices"][0]["message"], r["timings"]
        said = m.get("content") or ""
        if what == "point":
            try:
                verdict = "right place" if set(json.loads(said)["ways"]) & set(q["right_ways"]) else "wrong place"
            except Exception:
                verdict = "not in the right form"
        else:
            verdict = unusable(said) or "usable"
        print(f"{what.upper()} seed {seed}: {verdict}, {time.time() - t0:.0f} s, read {t['prompt_n']} at {t['prompt_per_second']:.0f}, wrote {t['predicted_n']} at {t['predicted_per_second']:.1f}, "
              f"thought {len(m.get('reasoning_content') or '')} letters, least free memory {low[0]} MB\n{said[:3500]}", flush=True)
p.kill()
