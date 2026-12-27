"""Runs the code for real. The same two checks for both arms.

visible: what the agents may see while they work. For web apps that is a smoke
         test (does it load, any errors). For Kotlin it is a compile plus the
         tests that were already in the project.
hidden:  the scoring tests. Their names and results never reach the agents.
"""
import json
import os
import pathlib
import re
import shutil
import subprocess
import tempfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
TOOLS = ROOT / "tools"


def _run(cmd, timeout, cwd=None):
    try:
        p = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout, cwd=cwd, errors="replace")
        return p.returncode, p.stdout, p.stderr
    except subprocess.TimeoutExpired as e:
        out = e.stdout.decode(errors="replace") if isinstance(e.stdout, bytes) else (e.stdout or "")
        return -1, out, f"stopped after {timeout} seconds"


# ---------- web ----------

def web(work, scenario=None):
    cmd = ["node", str(TOOLS / "web_check.mjs"), str(pathlib.Path(work).resolve())]
    if scenario:
        cmd.append(str(pathlib.Path(scenario).resolve()))
    code, out, err = _run(cmd, 240)
    line = next((l for l in reversed(out.splitlines()) if l.startswith("{")), None)
    if line is None:
        raise RuntimeError(f"the web checker itself failed ({code}): {err[-800:]}")
    return json.loads(line)


# ---------- kotlin ----------

def kotlin(work, tests):
    """Compiles the project with the given test files and runs them."""
    kotlinc = os.environ.get("KOTLINC", "kotlinc")
    with tempfile.TemporaryDirectory() as tmp:
        sources = [str(p) for p in sorted(pathlib.Path(work).rglob("*.kt"))]
        sources += [str(t) for t in tests] + [str(TOOLS / "Checks.kt")]
        jar = os.path.join(tmp, "out.jar")
        stdlib = os.environ.get("KOTLIN_STDLIB")  # only needed when kotlinc cannot pack its own runtime
        pack = [] if stdlib else ["-include-runtime"]
        code, out, err = _run([kotlinc, *sources, *pack, "-nowarn", "-d", jar], 300)
        if code != 0:
            text = "\n".join(l for l in (out + "\n" + err).splitlines() if "error:" in l)
            if not text:
                raise RuntimeError(f"the Kotlin compiler itself failed ({code}): {(out + err)[:800]}")
            return {"compiled": False, "error": _shorten(text, work, tests), "results": []}
        results, error = [], ""
        env_java = shutil.which("java")
        for t in tests:
            main = main_class(t)
            code, out, err = _run([env_java, "-cp", os.pathsep.join(filter(None, [jar, stdlib])), main], 60)
            results += parse_checks(out)
            if code != 0 and not any(not r["ok"] for r in results):
                error = (err or f"the tests ended with code {code}")[-800:]
        return {"compiled": True, "error": error, "results": results}


def _shorten(text, work, tests):
    text = text.replace(str(pathlib.Path(work).resolve()) + "/", "").replace(str(work) + "/", "")
    for t in tests:
        text = text.replace(str(pathlib.Path(t).parent.resolve()) + "/", "").replace(str(pathlib.Path(t).parent) + "/", "")
    return "\n".join(text.splitlines()[:12])


def main_class(path):
    path = pathlib.Path(path)
    m = re.search(r"^package\s+([\w.]+)", path.read_text(encoding="utf-8"), re.M)
    name = path.stem[0].upper() + path.stem[1:] + "Kt"
    return f"{m.group(1)}.{name}" if m else name


def parse_checks(out):
    results = []
    for line in out.splitlines():
        m = re.match(r"@@(OK|FAIL)\|(.*?)(?:\|(.*))?$", line)
        if m:
            results.append({"name": m.group(2), "ok": m.group(1) == "OK", "error": m.group(3) or ""})
    return results


# ---------- what a task sees ----------

def visible(task, work):
    """Returns (passed, plain text for the agent)."""
    if task["kind"] == "web":
        if not (pathlib.Path(work) / "index.html").exists():
            return False, "There is no index.html yet, so the page could not be opened."
        r = web(work)
        if r["ok"]:
            return True, "The page opened with no errors."
        return False, "The page opened with problems:\n" + "\n".join("- " + p for p in r["problems"][:8])
    tests = sorted((pathlib.Path(task["dir"]) / "existing_tests").glob("*.kt"))
    r = kotlin(work, tests)
    if not r["compiled"]:
        return False, "It does not compile:\n" + r["error"]
    bad = [x for x in r["results"] if not x["ok"]]
    if bad or r["error"]:
        lines = [f"- {x['name']}: {x['error']}" for x in bad[:8]] + ([r["error"]] if r["error"] else [])
        return False, "It compiles, but tests that were already in the project now fail:\n" + "\n".join(lines)
    return True, f"It compiles and all {len(r['results'])} tests already in the project pass."


def hidden(task, work):
    """Returns {passed, total, results}. The total is fixed by the task."""
    total = task["hidden_checks"]
    base = pathlib.Path(task["dir"]) / "hidden"
    if task["kind"] == "web":
        if not (pathlib.Path(work) / "index.html").exists():
            return {"passed": 0, "total": total, "results": []}
        results = web(work, base / "scenario.mjs")["results"]
    else:
        # One file at a time, so a missing part only costs the checks of that part.
        results = [r for t in sorted(base.glob("*.kt")) for r in kotlin(work, [t])["results"]]
    return {"passed": sum(r["ok"] for r in results), "total": total, "results": results}


def signature(text):
    """Roughly the same error gives the same signature (numbers do not count)."""
    return re.sub(r"\d+", "#", text)[:200]
