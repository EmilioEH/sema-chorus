"""Sema's voice: the same instructions, the same facts and the same 30 messages for every model.

Nothing is handwritten or cleaned up: what a model writes is what gets kept, marks included. Each model gets its own
chat template with thinking off, and the end of the finished prompt is printed, so that can be checked.

  python3 run.py --server PATH/llama-server --model FILE --id m1
"""
import argparse, json, pathlib, subprocess, sys, time, urllib.request

HERE = pathlib.Path(__file__).parent
# The heat the app uses for each kind of talk (talk/Moods.kt and ai/GemmaBrain.kt), and its other settings (talk.cpp).
HEAT = {"opinion": .4, "status": .2, "casual": .7, "unknown": .1, "rough": .3, "joke": .7}
SETTINGS = {"top_k": 64, "top_p": .95, "min_p": 0, "repeat_penalty": 1.0, "presence_penalty": 0, "n_predict": 170}
SEEDS = [1, 2, 3]
URL = "http://127.0.0.1:8099"


def post(path, body):
    ask = urllib.request.Request(URL + path, json.dumps(body).encode(), {"Content-Type": "application/json"})
    return json.load(urllib.request.urlopen(ask, timeout=1800))


def prompt_for(message, system):
    chat = [{"role": "system", "content": system}] + [{"role": r, "content": t} for r, t in message.get("before", [])]
    chat.append({"role": "user", "content": message["text"]})
    return post("/apply-template", {"messages": chat, "chat_template_kwargs": {"enable_thinking": False}})["prompt"]


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--server", required=True); p.add_argument("--model", required=True); p.add_argument("--id", required=True)
    p.add_argument("--only", type=int, default=0)
    a = p.parse_args()
    system = (HERE / "prompt.txt").read_text().strip()
    messages = json.loads((HERE / "messages.json").read_text())
    if a.only: messages = messages[::max(1, len(messages) // a.only)][:a.only]
    log = open("server.log", "w")
    server = subprocess.Popen([a.server, "-m", a.model, "--port", "8099", "-c", "8192", "-np", "1", "-t", "4", "--jinja", "--special", "--no-webui"], stdout=log, stderr=log)
    try:
        for _ in range(600):
            if server.poll() is not None: sys.exit("the server stopped:\n" + open("server.log").read()[-3000:])
            try:
                if json.load(urllib.request.urlopen(URL + "/health", timeout=5)).get("status") == "ok": break
            except Exception: time.sleep(1)
        print("SETTINGS " + json.dumps({"id": a.id, "heat": HEAT, "seeds": SEEDS, **SETTINGS}), flush=True)
        for n, m in enumerate(messages):
            text = prompt_for(m, system)
            if n == 0: print("PROMPT_START " + json.dumps(text[:120]))
            if n == 0 or m.get("before"): print("PROMPT_END " + json.dumps(text[-420:]), flush=True)
            for seed in SEEDS:
                r = post("/completion", {"prompt": text, "temperature": HEAT[m["kind"]], "seed": seed, "cache_prompt": True, **SETTINGS})
                t = r["timings"]
                print("ANSWER " + json.dumps({"id": a.id, "m": m["id"], "seed": seed, "raw": r["content"], "stop": r.get("stop_type"),
                    "tokens": t["predicted_n"], "read": t["prompt_n"], "write_s": round(t["predicted_per_second"], 1), "read_s": round(t["prompt_per_second"], 1)}, ensure_ascii=False), flush=True)
        print("DONE " + a.id)
    finally:
        server.kill()


if __name__ == "__main__":
    main()
