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
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parent.parent
TOOLS = ROOT / "tools"


def _run(cmd, timeout, cwd=None, env=None):
    try:
        p = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout, cwd=cwd, env=env, errors="replace")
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


# ---------- android ----------

def _android_env():
    env = dict(os.environ)
    if not env.get("JAVA_HOME"):
        default_java = "/usr/lib/jvm/java-17-openjdk-amd64"
        if pathlib.Path(default_java).is_dir():
            env["JAVA_HOME"] = default_java
    if not env.get("ANDROID_HOME"):
        default_sdk = env.get("ANDROID_SDK_ROOT") or "/opt/android-sdk"
        if pathlib.Path(default_sdk).is_dir():
            env["ANDROID_HOME"] = default_sdk
    if env.get("JAVA_HOME"):
        java_bin = str(pathlib.Path(env["JAVA_HOME"]) / "bin")
        parts = env.get("PATH", "").split(os.pathsep) if env.get("PATH") else []
        if java_bin not in parts:
            env["PATH"] = os.pathsep.join([java_bin, *parts])
    return env


def _parse_junit_xml(results_dir, only_classes=None):
    results_dir = pathlib.Path(results_dir)
    if not results_dir.is_dir():
        return []
    want = set(only_classes) if only_classes is not None else None
    out = []
    for xml_path in sorted(results_dir.glob("TEST-*.xml")):
        try:
            root = ET.parse(xml_path).getroot()
        except ET.ParseError:
            continue
        for tc in root.findall("testcase"):
            cls = tc.get("classname", "")
            if want is not None and cls not in want:
                continue
            name = tc.get("name", "")
            bad = tc.find("failure")
            if bad is None:
                bad = tc.find("error")
            if bad is None:
                out.append({"name": f"{cls}.{name}", "ok": True, "error": ""})
            else:
                msg = (bad.get("message") or "").strip()
                if not msg and bad.text:
                    msg = next((ln.strip() for ln in bad.text.splitlines() if ln.strip()), "")
                out.append({"name": f"{cls}.{name}", "ok": False, "error": msg[:300]})
    return out


def _shorten_gradle_error(text, work):
    work_res = str(pathlib.Path(work).resolve()) + "/"
    work_raw = str(pathlib.Path(work)) + "/"
    cleaned = text.replace(work_res, "").replace(work_raw, "")
    lines = [
        ln.strip() for ln in cleaned.splitlines()
        if any(tok in ln for tok in ("e: ", "error:", "FAILURE:", "What went wrong:", "Unresolved reference", "Compilation error"))
    ]
    if not lines:
        lines = [ln.strip() for ln in cleaned.splitlines() if ln.strip()][-15:]
    return "\n".join(lines[:15])


def stop_gradle_daemon(work):
    """Best-effort shutdown of any Gradle daemon launched from `work`."""
    gradlew = pathlib.Path(work) / "gradlew"
    if gradlew.is_file():
        _run([str(gradlew), "-p", str(work), "--stop"], 30, env=_android_env())


def android_visible(task, work, timeout=300):
    """Compiles and runs existing non-screenshot unit tests via Gradle."""
    work = pathlib.Path(work)
    results_dir = work / "app" / "build" / "test-results" / "testDebugUnitTest"
    if results_dir.exists():
        shutil.rmtree(results_dir)
    cmd = [
        str(work / "gradlew"), "-p", str(work), ":app:testDebugUnitTest",
        "-I", str(TOOLS / "android_test.init.gradle"),
        "-PsemaSkipScreenshots=true",
        "--console=plain",
    ]
    excl = [x.strip() for x in (task.get("exclude_existing_tests") or []) if x.strip()]
    if excl:
        cmd.append("-PsemaExcludeTest=" + ",".join(excl))
    code, out, err = _run(cmd, timeout, env=_android_env())
    results = _parse_junit_xml(results_dir)
    bad = [r for r in results if not r["ok"]]
    if code != 0 and not bad:
        return False, "It does not compile:\n" + _shorten_gradle_error(out + "\n" + err, work)
    if bad:
        lines = [f"- {x['name']}: {x['error']}" for x in bad[:8]]
        return False, "It compiles, but tests that were already in the project now fail:\n" + "\n".join(lines)
    return True, f"It compiles and all {len(results)} tests already in the project pass."


def android_hidden(task, work, screenshot_out=None, timeout=300):
    """Injects hidden test files into src/testDebug/java temporarily, runs them via Gradle, and removes them."""
    work = pathlib.Path(work)
    total = task["hidden_checks"]
    base = pathlib.Path(task["dir"]) / "hidden"
    hidden_files = sorted(base.glob("*.kt"))
    copied, test_classes = [], []
    for src in hidden_files:
        text = src.read_text(encoding="utf-8")
        m = re.search(r"^package\s+([\w.]+)", text, re.M)
        pkg = m.group(1) if m else ""
        dest_dir = work / "app" / "src" / "testDebug" / "java"
        if pkg:
            dest_dir = dest_dir / pathlib.PurePosixPath(*pkg.split("."))
        dest_dir.mkdir(parents=True, exist_ok=True)
        dest_file = dest_dir / src.name
        shutil.copy2(src, dest_file)
        copied.append(dest_file)
        test_classes.append(f"{pkg}.{src.stem}" if pkg else src.stem)

    results_dir = work / "app" / "build" / "test-results" / "testDebugUnitTest"
    robo_dir = work / "app" / "build" / "outputs" / "roborazzi"
    try:
        if results_dir.exists():
            shutil.rmtree(results_dir)
        if screenshot_out and robo_dir.exists():
            shutil.rmtree(robo_dir)
        cmd = [str(work / "gradlew"), "-p", str(work), ":app:testDebugUnitTest"]
        for cls in test_classes:
            cmd += ["--tests", cls]
        cmd.append("--console=plain")
        code, out, err = _run(cmd, timeout, env=_android_env())
        results = _parse_junit_xml(results_dir, only_classes=test_classes)
        if screenshot_out and robo_dir.is_dir():
            shot_dst = pathlib.Path(screenshot_out)
            shot_dst.mkdir(parents=True, exist_ok=True)
            for png in sorted(robo_dir.glob("*.png")):
                shutil.copy2(png, shot_dst / png.name)
    finally:
        for fp in copied:
            if fp.exists():
                fp.unlink()

    if not results and code != 0:
        return {
            "passed": 0,
            "total": total,
            "results": [{"name": "compile", "ok": False, "error": _shorten_gradle_error(out + "\n" + err, work)}],
        }
    return {"passed": sum(r["ok"] for r in results), "total": total, "results": results}


# ---------- what a task sees ----------

def visible(task, work):
    """Returns (passed, plain text for the agent)."""
    if task["kind"] == "android":
        return android_visible(task, work)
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


def hidden(task, work, screenshot_out=None):
    """Returns {passed, total, results}. The total is fixed by the task."""
    if task["kind"] == "android":
        return android_hidden(task, work, screenshot_out=screenshot_out)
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
