"""Plays the phone in a test of the bridge: answers the questions on the branch with a llama-server on this computer.

  python -m night.play_phone --door <another checkout of the branch> --server <llama-server> --models <folder>
"""
import argparse
import json
import sys
import time
import urllib.error
import urllib.request

from . import bridge
from .shift import Server


def answer(url, body):
    req = urllib.request.Request(url + "/v1/chat/completions", data=json.dumps(body).encode(), headers={"Content-Type": "application/json"})
    t0 = time.time()
    try:
        with urllib.request.urlopen(req, timeout=3600) as f:
            return {"answer": json.load(f), "seconds": round(time.time() - t0, 1), "chip": False}
    except urllib.error.HTTPError as e:
        text = e.read().decode(errors="replace")
        return {"error": "too long" if "context" in text.lower() else text[:300]}


def main():
    p = argparse.ArgumentParser()
    for a in ("--door", "--server", "--models"):
        p.add_argument(a, required=True)
    a = p.parse_args()
    door, server, n = bridge.Door(a.door), Server(a.server, a.models, bridge.MODELS), 1
    names = {m["file"]: k for k, m in bridge.MODELS.items()}
    try:
        while True:
            door.look()
            if door.read("result/result.json") is not None or json.loads(door.read("status.json") or "{}").get("state") in ("left", "failed"):
                print("over:", (door.read("result/result.json") or door.read("status.json"))[:600])
                return 0
            q = door.read(f"ask/{n:04d}.json")
            if q is None:
                time.sleep(5)
                continue
            if door.read(f"answer/{n:04d}.json") is None:
                q = json.loads(q)
                got = answer(server.use(names[q["model"]]), q["body"])
                door.write({f"answer/{n:04d}.json": json.dumps(got)})
                print(n, names[q["model"]], got.get("seconds"), got.get("error", ""), json.loads(door.read("status.json"))["says"], flush=True)
            n += 1
    finally:
        server.stop()


if __name__ == "__main__":
    sys.exit(main())
