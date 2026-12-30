"""Copies the log of a running try to a branch every few minutes, so it can be read while it works."""
import base64
import json
import os
import pathlib
import subprocess
import sys
import time

REPO, BRANCH = os.environ["GITHUB_REPOSITORY"], os.environ["LIVE_BRANCH"]


def gh(*args, data=None):
    p = subprocess.run(["gh", "api", *args], input=json.dumps(data) if data else None, capture_output=True, text=True)
    return json.loads(p.stdout) if p.returncode == 0 and p.stdout.strip() else None


def push(path):
    for _ in range(6):
        there = gh(f"repos/{REPO}/contents/{path.name}?ref={BRANCH}")
        data = {"message": f"Live: {path.stem}", "branch": BRANCH, "content": base64.b64encode(path.read_bytes()).decode()}
        if there:
            data["sha"] = there["sha"]
        if gh("-X", "PUT", f"repos/{REPO}/contents/{path.name}", "--input", "-", data=data):
            return
        time.sleep(7)  # another try was writing to the branch just then


seen = {}
while True:
    time.sleep(int(sys.argv[2]) if len(sys.argv) > 2 else 420)
    for p in pathlib.Path(sys.argv[1]).glob("*.jsonl"):
        if p.stat().st_size and p.stat().st_size != seen.get(p.name):
            seen[p.name] = p.stat().st_size
            push(p)
