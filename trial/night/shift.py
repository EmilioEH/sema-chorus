"""What a GitHub job runs: starts the model it needs, one at a time like the phone, and works until the time is up."""
import json
import os
import subprocess
import sys
import time
import urllib.request

PORT = 8080
URL = f"http://127.0.0.1:{PORT}"


class Server:
    """Holds one model in memory. Asking for another one swaps them, as the phone has to."""

    def __init__(self, binary, folder, models):
        self.binary, self.folder, self.models, self.proc, self.name, self.swaps = binary, folder, models, None, None, 0

    def use(self, name, ctx=32768):
        if self.name == name and self.proc and self.proc.poll() is None:
            return URL
        self.stop()
        m = self.models[name]
        log = open(f"server-{name}.log", "a")
        self.proc = subprocess.Popen([self.binary, "-m", os.path.join(self.folder, m["file"]), "--host", "127.0.0.1", "--port", str(PORT), "-c", str(ctx),
                                      "-np", "1", "-t", "4", "--jinja", "--reasoning-format", "deepseek", "--no-mmproj", *m.get("args", "").split()], stdout=log, stderr=log)
        for _ in range(300):
            try:
                urllib.request.urlopen(URL + "/health", timeout=2)
                self.name, self.swaps = name, self.swaps + 1
                return URL
            except Exception:
                if self.proc.poll() is not None:
                    break
                time.sleep(1)
        raise RuntimeError(f"{name} did not start: " + open(f"server-{name}.log").read()[-1500:])

    def stop(self):
        if self.proc:
            self.proc.kill()
            self.proc.wait()
        self.proc = self.name = None


def main():
    from . import run
    job = json.loads(os.environ["JOB"])
    server = Server(os.environ["SERVER"], "../model", run.MODELS)
    try:
        server.use(job["model"].split("+")[0])
        sys.argv = ["run", "--task", job["task"], "--model", job["model"].split("+")[0], "--url", URL, "--minutes", str(job["minutes"]), "--tries", str(job["tries"]),
                    "--first-seed", str(job["seed"]), "--options", json.dumps(job["options"]), "--out", "results"]
        return run.main()
    finally:
        server.stop()


if __name__ == "__main__":
    sys.exit(main())
