"""How fast a model reads and writes on this computer, and what the shortcuts gain. Prints one table."""
import concurrent.futures as cf
import json
import pathlib
import subprocess
import sys
import time
import urllib.request

URL = "http://127.0.0.1:8090"


def post(body):
    r = urllib.request.Request(URL + "/v1/chat/completions", data=json.dumps(body).encode(), headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(r, timeout=1800) as f:
        return json.load(f)


def serve(server, args):
    log = open("bench-server.log", "w")
    p = subprocess.Popen([server, "--host", "127.0.0.1", "--port", "8090", "--jinja", *args], stdout=log, stderr=log)
    for _ in range(180):
        try:
            urllib.request.urlopen(URL + "/health", timeout=2)
            return p
        except Exception:
            if p.poll() is not None:
                break
            time.sleep(1)
    p.kill()
    print("did not start:", open("bench-server.log").read()[-1500:])
    return None


def ask(code, seed, n, words):
    return {"messages": [{"role": "user", "content": f"Try {seed}.\n{code}\n\n{words}"}], "max_tokens": n, "temperature": 0.6, "seed": seed}


def main(server, model, draft, draft_args):
    code = pathlib.Path(__file__).with_name("bench.py").read_text() + pathlib.Path(__file__).parent.parent.joinpath("sema_trial/checks.py").read_text()[:8000]
    think = "Explain step by step what could go wrong in this code."
    copy = "Write the whole code again with `post` renamed to `send`. Only the code, no thinking."
    base = ["-m", model, "-t", "4", "-c", "24576"]
    setups = [("plain", base + ["-np", "1"], 1), ("ngram", base + ["-np", "1", "--spec-type", "ngram-mod", "--spec-ngram-mod-n-match", "16", "--spec-ngram-mod-n-min", "8", "--spec-ngram-mod-n-max", "32"], 1),
              ("four at once", base + ["-np", "4", "-kvu"], 4)]
    if draft:
        setups.append(("draft", base + ["-np", "1", "-md", draft, *draft_args.split()], 1))
    for name, args, n in setups:
        p = serve(server, args)
        if not p:
            continue
        try:
            for what, words, size in (("think", think, 200), ("copy", copy, 400)):
                t0 = time.time()
                with cf.ThreadPoolExecutor(n) as ex:
                    rs = list(ex.map(lambda s: post(ask(code, s, size, words)), range(n)))
                t = [r.get("timings", {}) for r in rs]
                print(f"{name:13s} {what:6s} read {sum(x.get('prompt_n', 0) for x in t)} at {t[0].get('prompt_per_second', 0):.1f}/s, "
                      f"write {sum(x.get('predicted_n', 0) for x in t)} at {t[0].get('predicted_per_second', 0):.2f}/s each, "
                      f"draft {t[0].get('draft_n_accepted')}/{t[0].get('draft_n')}, {time.time() - t0:.0f} s in all", flush=True)
        except Exception as e:
            print(name, "failed:", e, open("bench-server.log").read()[-600:])
        finally:
            p.kill()
            p.wait()


if __name__ == "__main__":
    main(*(sys.argv[1:] + ["", ""])[:4])
