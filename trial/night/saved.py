"""Every answer, build and test of a run is saved the moment it is there. After the phone closed the app, the run starts again from the top and gets
what it had from here, so it is back at the same place in no time. NIGHT_SAVED is the folder, one for each run."""
import hashlib
import json
import os
import pathlib

counts = {"new": 0, "saved": 0}


def code_of(work):
    """A short name for the app's code as it is now."""
    h, src = hashlib.sha256(), pathlib.Path(work) / "app"
    for p in sorted(src.rglob("*")):
        r = p.relative_to(src).as_posix()
        if p.is_file() and not r.startswith("build/") and p.name not in ("NightHandsTest.kt", "NightTrace.kt"):
            h.update(r.encode() + b"\0" + hashlib.sha256(p.read_bytes()).digest())
    return h.hexdigest()


def once(kind, key, do):
    """do() the first time, later what it gave then. Lists come back as lists."""
    folder = os.environ.get("NIGHT_SAVED")
    if not folder:
        return do()
    p = pathlib.Path(folder) / f"{kind}-{hashlib.sha256(json.dumps(key, sort_keys=True, default=str).encode()).hexdigest()[:24]}.json"
    if p.is_file():
        counts["saved"] += 1
        return json.loads(p.read_text(encoding="utf-8"))
    r = do()
    p.parent.mkdir(parents=True, exist_ok=True)
    half = p.with_suffix(".half")  # closed while it writes: then it isn't there at all
    half.write_text(json.dumps(r), encoding="utf-8")
    os.replace(half, p)
    counts["new"] += 1
    return r
