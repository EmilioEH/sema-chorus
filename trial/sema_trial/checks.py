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


REVERT_NOTE = "That edit broke the build, so the workspace went back to the last version that compiled. Fix the errors above and apply your change cleanly."


def build_broke(task, passed, report):
    """Returns True when a change broke compilation (or page loading for web apps)."""
    if passed:
        return False
    if task["kind"] in ("android", "kotlin"):
        return report.startswith("It does not compile:")
    return True


class BuildGuard:
    """Restores the last snapshot that compiled whenever a change breaks the build."""

    def __init__(self, ws, task):
        self.ws = ws
        self.task = task
        self.last_compiled = ws.snapshot()
        self.reverts = 0

    def handle(self, passed, report):
        if not build_broke(self.task, passed, report):
            self.last_compiled = self.ws.snapshot()
            return False, ""
        self.ws.restore(self.last_compiled)
        self.reverts += 1
        return True, REVERT_NOTE


def shorten_compile_errors(text, work, tests=(), max_errors=6, max_line_chars=180):
    """Deduplicates and trims compiler error output while stripping paths and overload-candidate spam."""
    cleaned = text.replace(str(pathlib.Path(work).resolve()) + "/", "").replace(str(pathlib.Path(work)) + "/", "")
    for t in tests:
        cleaned = cleaned.replace(str(pathlib.Path(t).parent.resolve()) + "/", "").replace(str(pathlib.Path(t).parent) + "/", "")
    cleaned = re.sub(r"\be:\s*file://", "e: ", cleaned)
    cleaned = cleaned.replace("file://", "")
    error_tokens = ("e: ", "error:", "Unresolved reference", "Compilation error")
    wrapper_noise = ("FAILURE:", "* What went wrong:", "Execution failed for task", "> Compilation error. See log")
    picked = []
    for raw in cleaned.splitlines():
        ln = raw.strip()
        if not ln:
            continue
        if ln.startswith("fun ") or ln.startswith("None of the following functions is applicable"):
            continue
        if any(w in ln for w in wrapper_noise):
            continue
        if any(tok in ln for tok in error_tokens):
            ln = re.sub(r"ERROR CLASS: Ambiguity: ([^,\[]+), \[[^\]]*\]", r"Ambiguity: \1", ln)
            ln = re.sub(r"\s+", " ", ln)
            if len(ln) > max_line_chars:
                ln = ln[:max_line_chars - 3].rstrip() + "..."
            picked.append(ln)
    if not picked:
        fallback = []
        for raw in cleaned.splitlines():
            ln = raw.strip()
            if not ln:
                continue
            if len(ln) > max_line_chars:
                ln = ln[:max_line_chars - 3].rstrip() + "..."
            fallback.append(ln)
        return "\n".join(fallback[-10:])
    unique = []
    seen = set()
    for ln in picked:
        if ln not in seen:
            seen.add(ln)
            unique.append(ln)
    shown = unique[:max_errors]
    if len(unique) > max_errors:
        shown.append(f"... ({len(unique) - max_errors} more errors)")
    return "\n".join(shown)


def _shorten(text, work, tests):
    return shorten_compile_errors(text, work, tests)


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
    return shorten_compile_errors(text, work)


def _format_failed_tests(bad, max_tests=5, max_msg=160):
    unique = []
    seen = set()
    for item in bad:
        if item["name"] in seen:
            continue
        seen.add(item["name"])
        err = re.sub(r"\s+", " ", (item.get("error") or "").strip())
        if len(err) > max_msg:
            err = err[:max_msg - 3].rstrip() + "..."
        unique.append(f"- {item['name']}: {err}")
    shown = unique[:max_tests]
    if len(unique) > max_tests:
        shown.append(f"... ({len(unique) - max_tests} more failed tests)")
    return shown


def stop_gradle_daemon(work):
    """Best-effort shutdown of any Gradle daemon launched from `work`."""
    gradlew = pathlib.Path(work) / "gradlew"
    if gradlew.is_file():
        _run([str(gradlew), "-p", str(work), "--stop"], 30, env=_android_env())


class Report(str):
    """What the agent is told, plus how good this version is, so the best one can be kept."""
    rank = (0, 0)

    @classmethod
    def of(cls, text, rank):
        r = cls(text)
        r.rank = rank
        return r


# The model fills most of a GitHub computer's memory, so Gradle has to stay small beside it.
SMALL_GRADLE = ["--max-workers=2", "-Pkotlin.compiler.execution.strategy=in-process"]


def _words(kt):
    """The fixed parts of all words in quotes: "Zoom ${z}%, tap" gives "Zoom " and "%, tap"."""
    out = set()
    for lit in re.findall(r'"((?:[^"\\\n$]|\\.|\$\{[^}\n]*\}|\$)*)"', kt):
        out |= {x for x in re.split(r"\$\{[^}]*\}|\$\w+", lit) if len(re.findall(r"[A-Za-z]", x)) >= 3}
    return out


def outdated(task, work, names):
    """Tests of the app that look for words on the screen that went away because the plan says so (task["takes_away"]). They have to change with
    the app, and no code can make them pass. Everything else that fails is a mistake."""
    if not names or not task.get("takes_away") or not task.get("bare"):
        return []
    grep = subprocess.run(["git", "-C", task["bare"], "grep", "-h", "-e", '"', task["start_commit"], "--", "app/src/main/*.kt"], capture_output=True, text=True, errors="replace")
    now = _words("\n".join(f.read_text(encoding="utf-8", errors="replace") for f in (pathlib.Path(work) / "app/src/main").rglob("*.kt")))
    said = {w.lower() for w in re.findall(r"[A-Za-z]{3,}", task["takes_away"])}
    gone = [g for g in _words(grep.stdout) - now if {w.lower() for w in re.findall(r"[A-Za-z]{3,}", g)} <= said]
    out = []
    for name in names:
        cls, _, method = name.rpartition(".")
        for f in (pathlib.Path(work) / "app/src").rglob(cls.rpartition(".")[2] + ".kt"):
            body = re.search(rf"fun `?{re.escape(method)}`?\(.*?(?=\n[^\n]*@Test|\Z)", f.read_text(encoding="utf-8", errors="replace"), re.S)
            looks = _words(body[0]) if body else set()
            if any((g.startswith(w) or w.startswith(g)) and not any(n.startswith(w) for n in now) for w in looks for g in gone):
                out.append(name)
    return out


def android_visible(task, work, timeout=900):
    """Compiles and runs existing non-screenshot unit tests via Gradle.

    With task["with_tests"], the tests written for this request run too and are reported apart.
    """
    work = pathlib.Path(work)
    results_dir = work / "app" / "build" / "test-results" / "testDebugUnitTest"
    if results_dir.exists():
        shutil.rmtree(results_dir)
    cmd = [
        str(work / "gradlew"), "-p", str(work), ":app:testDebugUnitTest",
        "-I", str(TOOLS / "android_test.init.gradle"),
        "-PsemaSkipScreenshots=true",
        "--console=plain", *SMALL_GRADLE,
    ]
    excl = [x.strip() for x in (task.get("exclude_existing_tests") or []) if x.strip()]
    if excl:
        cmd.append("-PsemaExcludeTest=" + ",".join(excl))
    code, out, err = _run(cmd, timeout, env=_android_env())
    results = _parse_junit_xml(results_dir)
    ours = {pathlib.PurePosixPath(p).stem for p in task.get("with_tests") or []}
    wanted = [r for r in results if r["name"].rpartition(".")[0].rpartition(".")[2] in ours]
    results = [r for r in results if r not in wanted]
    bad = [r for r in results if not r["ok"]]
    if code == -1:
        return False, Report.of("The tests took too long and were stopped.", (0, 0))
    if code != 0 and not bad and all(r["ok"] for r in wanted):
        return False, "It does not compile:\n" + _shorten_gradle_error(out + "\n" + err, work)
    if ours:
        return _with_request_tests(results, bad, wanted)
    old = outdated(task, work, [r["name"] for r in bad])
    task["outdated"] = old
    bad = [r for r in bad if r["name"] not in old]
    if old and not bad:
        return True, "It compiles and all other tests already in the project pass. These look for something that is gone now, as planned, and have to change with it: " + ", ".join(old)
    if bad:
        lines = _format_failed_tests(bad)
        return False, "It compiles, but tests that were already in the project now fail:\n" + "\n".join(lines)
    return True, f"It compiles and all {len(results)} tests already in the project pass."


def _with_request_tests(results, bad, wanted):
    missing = [r for r in wanted if not r["ok"]]
    lines = [f"It compiles. Tests for this request: {len(wanted) - len(missing)} of {len(wanted)} pass."]
    for r in missing:
        why = re.sub(r"\s+", " ", r["error"]).replace("java.lang.AssertionError: ", "")
        lines.append(f"- {r['name'].split('.')[-1]}: {why[:300]}")
    if bad:
        lines += ["Tests that were already in the project now fail:"] + _format_failed_tests(bad)
    else:
        lines.append(f"All {len(results)} tests that were already in the project pass.")
    rank = (0 if bad else 1, len(wanted) - len(missing))
    return bool(wanted) and not bad and not missing, Report.of("\n".join(lines), rank)


def request_test_files(task):
    return sorted((pathlib.Path(task["dir"]) / "run_tests").glob("*.kt"))


def android_request_tests(task, work):
    """Scores any finished work with the tests that only one group could run."""
    files = request_test_files(task)
    total = sum(len(re.findall(r"@Test\b", f.read_text(encoding="utf-8"))) for f in files)
    return android_hidden({**task, "hidden_checks": total}, work, files=files)


def android_hidden(task, work, screenshot_out=None, timeout=900, files=None):
    """Injects hidden test files into src/testDebug/java temporarily, runs them via Gradle, and removes them."""
    work = pathlib.Path(work)
    total = task["hidden_checks"]
    base = pathlib.Path(task["dir"]) / "hidden"
    hidden_files = files or sorted(base.glob("*.kt"))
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
        if not dest_file.exists():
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
        cmd += ["--console=plain", *SMALL_GRADLE]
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
        lines = _format_failed_tests(bad) + ([r["error"][:160]] if r["error"] else [])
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
