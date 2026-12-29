"""Checks that Hugging Face still has the exact files the app expects: same size, same checksum."""
import http.client
import re
import sys

plan = open("app/src/main/java/com/emilioeh/semachorus/speedtest/Plan.kt", encoding="utf-8").read()
found = re.findall(r'hf\("([^"]+)", "([^"]+)"\), ([\d_]+),\s*"([0-9a-f]{64})"', plan)
assert len(found) == 10, f"expected 10 models, found {len(found)}"
bad = 0
for repo, file, size, checksum in found:
    c = http.client.HTTPSConnection("huggingface.co", timeout=30)
    c.request("HEAD", f"/{repo}/resolve/main/{file}")
    r = c.getresponse()
    got = (int(r.getheader("x-linked-size") or 0), (r.getheader("x-linked-etag") or "").strip('"'))
    ok = got == (int(size.replace("_", "")), checksum)
    bad += not ok
    print("ok " if ok else "BAD", file, *got)
sys.exit(1 if bad else 0)
