"""Persistent Robolectric interactive app driver over localhost TCP JSON lines."""
import json
import pathlib
import re
import shutil
import socket
import subprocess
import tempfile
import time

from . import checks

ROOT = pathlib.Path(__file__).resolve().parent.parent
DRIVERS_DIR = ROOT / "tools" / "android_driver"
MAX_APP_ACTIONS = 25


class AppSessionError(RuntimeError):
    """Raised when the Android app fails to compile, launch, or stay connected."""


def driver_for_task(task):
    """Returns the Kotlin driver template path for the given Android task."""
    repo = (task.get("repo") or "").lower()
    tid = (task.get("id") or "").lower()
    if "voice-notes" in repo or tid.startswith("vox-"):
        return DRIVERS_DIR / "VoxAppDriverTest.kt"
    if "cudo" in repo or tid.startswith("cudo-"):
        return DRIVERS_DIR / "CudoAppDriverTest.kt"
    return DRIVERS_DIR / "DinnerAppDriverTest.kt"


class AppSession:
    def __init__(self, task, work, max_actions=MAX_APP_ACTIONS, startup_timeout=240, step_timeout=30):
        self.task = task
        self.work = pathlib.Path(work)
        self.max_actions = max_actions
        self.startup_timeout = startup_timeout
        self.step_timeout = step_timeout
        self.actions_used = 0
        self.last_screen = ""
        self._server = None
        self._conn = None
        self._rfile = None
        self._wfile = None
        self._proc = None
        self._log_file = None
        self._log_path = None
        self._injected = None
        self._closed = False

    def start(self):
        driver_src = driver_for_task(self.task)
        text = driver_src.read_text(encoding="utf-8")
        m = re.search(r"^package\s+([\w.]+)", text, re.M)
        pkg = m.group(1) if m else ""
        dest_dir = self.work / "app" / "src" / "testDebug" / "java"
        if pkg:
            dest_dir = dest_dir / pathlib.PurePosixPath(*pkg.split("."))
        dest_dir.mkdir(parents=True, exist_ok=True)
        dest_file = dest_dir / "SemaAppDriverTest.kt"
        shutil.copy2(driver_src, dest_file)
        self._injected = dest_file

        self._server = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        self._server.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        self._server.bind(("127.0.0.1", 0))
        port = self._server.getsockname()[1]
        self._server.listen(1)
        self._server.settimeout(1.0)

        fd, log_name = tempfile.mkstemp(prefix="sema-driver-", suffix=".log")
        self._log_path = pathlib.Path(log_name)
        self._log_file = open(fd, "w", encoding="utf-8", errors="replace")

        test_cls = f"{pkg}.SemaAppDriverTest" if pkg else "SemaAppDriverTest"
        checks.stop_gradle_daemon(self.work)  # as in Antigravity's ff91ccf: two of them don't fit beside the model
        cmd = [
            str(self.work / "gradlew"), "-p", str(self.work),
            ":app:testDebugUnitTest", "--tests", test_cls,
            "-I", str(checks.TOOLS / "android_test.init.gradle"),
            f"-PsemaDriverPort={port}", "--console=plain", *checks.SMALL_GRADLE,
        ]
        try:
            self._proc = subprocess.Popen(
                cmd,
                stdout=self._log_file,
                stderr=subprocess.STDOUT,
                env=checks._android_env(),
            )
            deadline = time.monotonic() + self.startup_timeout
            while time.monotonic() < deadline:
                if self._proc.poll() is not None:
                    self._log_file.flush()
                    err_txt = self._log_path.read_text(encoding="utf-8", errors="replace")
                    raise AppSessionError(
                        "App failed to compile or open:\n" + checks._shorten_gradle_error(err_txt, self.work)
                    )
                try:
                    conn, _ = self._server.accept()
                    self._conn = conn
                    break
                except socket.timeout:
                    continue
            if self._conn is None:
                raise AppSessionError(f"App driver did not connect within {self.startup_timeout}s.")

            self._conn.settimeout(self.step_timeout)
            self._rfile = self._conn.makefile("r", encoding="utf-8", newline="\n")
            self._wfile = self._conn.makefile("w", encoding="utf-8", newline="\n")
            msg = self._read_msg()
            self.last_screen = msg.get("screen", "")
            return self.last_screen
        except Exception:
            self.close()
            raise

    def _read_msg(self):
        line = self._rfile.readline()
        if not line:
            tail = ""
            if self._log_path and self._log_path.exists():
                tail = checks._shorten_gradle_error(
                    self._log_path.read_text(encoding="utf-8", errors="replace"), self.work
                )
            raise AppSessionError("App closed unexpectedly." + (f"\n{tail}" if tail else ""))
        return json.loads(line)

    def act(self, action_dict):
        if self._closed or self._wfile is None:
            return "App is not open. Call <app action=\"open\"/> first."
        act_name = str(action_dict.get("action", "")).strip().lower()
        if act_name == "open":
            return f"App is already open.\n{self.last_screen}"
        if self.actions_used >= self.max_actions:
            return f"Action limit reached ({self.max_actions} actions). Stop and report results.\n{self.last_screen}"
        payload = dict(action_dict)
        payload["action"] = act_name
        self._wfile.write(json.dumps(payload) + "\n")
        self._wfile.flush()
        msg = self._read_msg()
        self.actions_used += 1
        self.last_screen = msg.get("screen", "")
        note = msg.get("note", "")
        return f"{note}\n{self.last_screen}" if note else self.last_screen

    def close(self):
        if self._closed:
            return
        self._closed = True
        try:
            if self._wfile is not None:
                self._wfile.write(json.dumps({"action": "quit"}) + "\n")
                self._wfile.flush()
        except OSError:
            pass
        for handle in (self._rfile, self._wfile, self._conn, self._server):
            if handle is not None:
                try:
                    handle.close()
                except OSError:
                    pass
        if self._proc is not None and self._proc.poll() is None:
            try:
                self._proc.wait(timeout=15)
            except subprocess.TimeoutExpired:
                self._proc.terminate()
                try:
                    self._proc.wait(timeout=5)
                except subprocess.TimeoutExpired:
                    self._proc.kill()
        checks.stop_gradle_daemon(self.work)
        if self._log_file is not None:
            try:
                self._log_file.close()
            except OSError:
                pass
        if self._log_path is not None and self._log_path.exists():
            try:
                self._log_path.unlink()
            except OSError:
                pass
        if self._injected is not None and self._injected.exists():
            try:
                self._injected.unlink()
            except OSError:
                pass

    def __enter__(self):
        self.start()
        return self

    def __exit__(self, exc_type, exc, tb):
        self.close()
        return False


def open_session(task, work, **kw):
    """Factory wrapper so tests can mock AppSession creation cleanly."""
    sess = AppSession(task, work, **kw)
    sess.start()
    return sess
