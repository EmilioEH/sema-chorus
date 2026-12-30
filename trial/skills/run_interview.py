"""Turns 6 short interviews into 3-part skill pages using Gemma 4 E4B (Unsloth).

Saves each generated skill page into trial/skills/interview_outputs/<id>.md and raw metadata
into trial/skills/interview_results.json for manual item-by-item auditing (no model self-grading).

Example:
  python3 trial/skills/run_interview.py --server /tmp/sema-talk-test/llama/llama-b13729/llama-server \
    --model /tmp/sema-talk-test/models/gemma-4-E4B-it-qat-UD-Q4_K_XL.gguf
"""
import argparse
import json
import pathlib
import re
import subprocess
import time
import urllib.request

HERE = pathlib.Path(__file__).resolve().parent
OUT_DIR = HERE / "interview_outputs"
URL = "http://127.0.0.1:8096"

SYSTEM_PROMPT = (
    "Turn the short interview below into one short Markdown skill page with exactly these three sections:\n"
    "## Code\n"
    "Bullet rules or checks that code should enforce the same way every time.\n\n"
    "## Facts\n"
    "Concrete facts, keeping the exact source and date given in the interview. "
    "If a fact in the interview has no source or date, still include it in ## Facts and end it with '(needs source and date)'. "
    "Never invent a source or date.\n\n"
    "## Judgment\n"
    "Things the AI model should judge, choose, or write.\n\n"
    "Rules:\n"
    "- Start with '# <Title>' and a one-sentence description.\n"
    "- Put every concrete answer from the user into the single best section. Do not drop items.\n"
    "- Do not invent extra rules, facts, sources, or dates that the user did not say.\n"
    "- Use short bullet lines starting with '- '."
)


def post(path, body):
    req = urllib.request.Request(
        URL + path,
        json.dumps(body).encode("utf-8"),
        {"Content-Type": "application/json"},
    )
    with urllib.request.urlopen(req, timeout=300) as resp:
        return json.load(resp)


def wait_ready(server, log_path):
    for _ in range(300):
        if server.poll() is not None:
            tail = log_path.read_text(encoding="utf-8", errors="replace")[-3000:]
            raise RuntimeError(f"llama-server exited early:\n{tail}")
        try:
            with urllib.request.urlopen(URL + "/health", timeout=3) as resp:
                if json.load(resp).get("status") == "ok":
                    return
        except Exception:
            time.sleep(0.5)
    raise RuntimeError("llama-server did not become healthy in time")


def parse_skill_sections(text):
    """Extracts bullet lines under ## Code, ## Facts, and ## Judgment."""
    sections = {"code": [], "facts": [], "judgment": []}
    found_headers = []
    cur = None
    for raw in text.splitlines():
        line = raw.strip()
        m = re.match(r"^##\s+(.+)$", line)
        if m:
            h = m.group(1).strip().lower()
            found_headers.append(h)
            if h == "code":
                cur = "code"
            elif h == "facts":
                cur = "facts"
            elif h == "judgment":
                cur = "judgment"
            else:
                cur = None
            continue
        if cur and (line.startswith("- ") or line.startswith("* ")):
            sections[cur].append(line[2:].strip())
    exact_format = found_headers == ["code", "facts", "judgment"]
    return {
        "headers": found_headers,
        "exact_three_sections": exact_format,
        "sections": sections,
    }


def format_transcript(interview):
    lines = [f"Topic: {interview['title']}"]
    for t in interview["turns"]:
        who = "Sema" if t["role"] == "assistant" else "User"
        lines.append(f"{who}: {t['text']}")
    return "\n".join(lines)


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--server", required=True)
    p.add_argument("--model", required=True)
    p.add_argument("--interviews", default=str(HERE / "interviews.json"))
    p.add_argument("--out-dir", default=str(OUT_DIR))
    p.add_argument("--out-json", default=str(HERE / "interview_results.json"))
    a = p.parse_args()

    interviews = json.loads(pathlib.Path(a.interviews).read_text(encoding="utf-8"))
    out_dir = pathlib.Path(a.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    log_path = pathlib.Path("/tmp/llama-skills-interview.log")
    with open(log_path, "w", encoding="utf-8") as log:
        server = subprocess.Popen(
            [a.server, "-m", a.model, "--port", "8096", "-c", "8192", "-np", "1", "-t", "4", "--jinja", "--special", "--no-webui"],
            stdout=log,
            stderr=log,
        )
        try:
            wait_ready(server, log_path)
            results = []
            for idx, iv in enumerate(interviews, 1):
                messages = [
                    {"role": "system", "content": SYSTEM_PROMPT},
                    {"role": "user", "content": format_transcript(iv)},
                ]
                prompt_text = post(
                    "/apply-template",
                    {"messages": messages, "chat_template_kwargs": {"enable_thinking": False}},
                )["prompt"]
                t0 = time.monotonic()
                resp = post(
                    "/completion",
                    {
                        "prompt": prompt_text,
                        "n_predict": 900,
                        "temperature": 0.2,
                        "top_k": 64,
                        "top_p": 0.95,
                        "seed": 1,
                        "cache_prompt": True,
                    },
                )
                elapsed = round(time.monotonic() - t0, 2)
                raw = (resp.get("content") or "").strip()
                out_file = out_dir / f"{iv['id']}.md"
                out_file.write_text(raw + "\n", encoding="utf-8")
                parsed = parse_skill_sections(raw)
                timings = resp.get("timings", {})
                row = {
                    "id": iv["id"],
                    "title": iv["title"],
                    "output_file": f"interview_outputs/{iv['id']}.md",
                    "stop_type": resp.get("stop_type"),
                    "prompt_tokens": timings.get("prompt_n", 0),
                    "written_tokens": timings.get("predicted_n", 0),
                    "seconds": elapsed,
                    "parsed": parsed,
                    "expected_count": len(iv["items"]),
                }
                results.append(row)
                print(
                    f"[{idx}/{len(interviews)}] {iv['id']} exact={parsed['exact_three_sections']} "
                    f"bullets=({len(parsed['sections']['code'])},{len(parsed['sections']['facts'])},{len(parsed['sections']['judgment'])}) "
                    f"exp={len(iv['items'])} ({elapsed}s)",
                    flush=True,
                )
            payload = {
                "model": pathlib.Path(a.model).name,
                "settings": {"context": 8192, "threads": 4, "enable_thinking": False, "temperature": 0.2, "top_k": 64, "top_p": 0.95, "n_predict": 900, "seed": 1},
                "interviews": results,
            }
            pathlib.Path(a.out_json).write_text(json.dumps(payload, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
            print(f"DONE {len(results)} interviews")
        finally:
            server.kill()
            server.wait(timeout=15)


if __name__ == "__main__":
    main()
