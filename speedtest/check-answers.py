"""Asks the questions in answers.json on an ordinary processor, with the same engine, model file and flags as the app.

If a question fails here, the question is at fault and not the phone's chip.

  python3 check-answers.py --engine llama-completion --model Qwen3.5-4B-Q4_0.gguf
"""
import argparse
import json
import pathlib
import subprocess
import sys
import tempfile

HERE = pathlib.Path(__file__).resolve().parent


def notes():
    """The same lines as notes() in the app."""
    return "".join(f"On day {i + 1} we swept the floor, sorted {i * 7 + 3} screws and closed the windows.\n" for i in range(60))


def right(question, answer):
    return [any(word in answer.lower() for word in options) for options in question["checks"]]


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--engine", required=True)
    p.add_argument("--model", required=True)
    a = p.parse_args()
    bad = 0
    for q in json.loads((HERE / "answers" / "answers.json").read_text(encoding="utf-8"))["questions"]:
        with tempfile.NamedTemporaryFile("w", suffix=".txt", encoding="utf-8") as f:
            f.write(q["prompt"].replace("{NOTES}", notes()))
            f.flush()
            r = subprocess.run([a.engine, "-m", a.model, "-dev", "none", "-t", "4", "-f", f.name, "-n", str(q["words"]),
                                "--temp", "0", "-c", "4096", "-no-cnv", "--no-display-prompt", "--simple-io"],
                               capture_output=True, text=True, timeout=600)
        ok = right(q, r.stdout)
        bad += not all(ok)
        print(f"--- {q['id']}: {sum(ok)} of {len(ok)} right, ended with code {r.returncode}\n{r.stdout!r}", flush=True)
        if r.returncode:
            print(r.stderr[-1500:])
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
