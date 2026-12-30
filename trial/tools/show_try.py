"""Prints a finished try so a person can read it: what the model was told, thought and wrote."""
import json
import pathlib
import sys

for p in sorted(pathlib.Path(sys.argv[1]).glob("*.json")):
    r = json.loads(p.read_text(encoding="utf-8"))
    print(f"##### {p.name}: {r['passed']}/{r['total']}, {r['end']}, {json.dumps(r['budget'])}")
    print("hidden:", json.dumps(r.get("hidden")))
    print("request tests:", json.dumps(r.get("request_tests")))
    print("own verdict:", json.dumps(r.get("own_verdict")))
    print("test steps:", json.dumps(r.get("test_steps")))
    for i, c in enumerate(r.get("log") or []):
        print(f"\n===== {i} {c.get('role')} | {c.get('seconds')} s, wrote {c['written']}, read {c['read']}, "
              f"think {c.get('think')}, {c.get('finish')}")
        print("--- told (end):", c.get("prompt_tail", "")[-900:])
        if c.get("thoughts"):
            print("--- thought:", c["thoughts"][:1500])
        print("--- wrote:", c.get("reply", ""))
