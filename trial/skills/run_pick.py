"""Evaluates Gemma 4 E4B (Unsloth) at picking the right skill (or none) using single-letter choice.

Matches the real app's talker.choose pattern (A..H for the 8 skills, I for None of these).
Use --split practice while tuning; run --split holdout ONCE with the locked prompt version.

Example:
  python3 trial/skills/run_pick.py --server /tmp/sema-talk-test/llama/llama-b13729/llama-server \
    --model /tmp/sema-talk-test/models/gemma-4-E4B-it-qat-UD-Q4_K_XL.gguf \
    --prompt v1 --split practice --out /tmp/pick_v1_practice.json
"""
import argparse
import json
import math
import pathlib
import subprocess
import sys
import time
import urllib.request

HERE = pathlib.Path(__file__).resolve().parent
URL = "http://127.0.0.1:8097"
LETTERS = "ABCDEFGHI"

SYSTEM_PROMPTS = {
    "v1": (
        "You route a user's message to the single best skill page for Sema Chorus, "
        "or pick 'None of these' when no skill fits."
    ),
    "v2": (
        "You route a user's message to the single best skill page for Sema Chorus, "
        "or pick 'None of these' when no skill fits. "
        "Pick a skill whenever the message asks about or describes a concrete app, layout, build, "
        "GitHub, privacy, copy, backup, or scoping task covered by that skill—even if it uses different words. "
        "Pick 'None of these' for greetings, small talk, thanks, venting, general trivia, weather, sports, "
        "reminders, confirmations, or vague requests like 'fix the thing' or 'update it'."
    ),
}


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


def build_prompt_text(skills, message, prompt_version):
    lines = [
        f"{LETTERS[i]}. {s['title']}: {s['summary']}"
        for i, s in enumerate(skills)
    ]
    lines.append(f"{LETTERS[len(skills)]}. None of these: greetings, small talk, general questions, reminders, confirmations, or requests too vague to match a specific skill.")
    user = (
        "Skill pages:\n"
        + "\n".join(lines)
        + f"\n\nUser message: {message}\n"
        + "Which single option fits best? Answer with one letter only."
    )
    messages = [
        {"role": "system", "content": SYSTEM_PROMPTS[prompt_version]},
        {"role": "user", "content": user},
    ]
    return post(
        "/apply-template",
        {"messages": messages, "chat_template_kwargs": {"enable_thinking": False}},
    )["prompt"]


def score_choice(raw_resp, skills):
    valid = LETTERS[: len(skills) + 1]
    id_by_letter = {LETTERS[i]: s["id"] for i, s in enumerate(skills)}
    id_by_letter[LETTERS[len(skills)]] = "none"

    content = (raw_resp.get("content") or "").strip().upper()
    probs_raw = (raw_resp.get("completion_probabilities") or [{}])[0].get("top_logprobs", [])
    bucket = {ch: 0.0 for ch in valid}
    for entry in probs_raw:
        tok = (entry.get("token") or "").strip().upper()
        if len(tok) == 1 and tok in bucket:
            bucket[tok] += math.exp(entry.get("logprob", -100.0))
    total = sum(bucket.values())
    norm = {ch: (bucket[ch] / total if total > 0 else 0.0) for ch in valid}
    top3 = [
        {"letter": ch, "skill": id_by_letter[ch], "prob": round(prob, 4)}
        for ch, prob in sorted(norm.items(), key=lambda kv: -kv[1])[:3]
    ]
    if total > 0:
        picked_letter = max(valid, key=lambda ch: norm[ch])
    elif content and content[0] in valid:
        picked_letter = content[0]
    else:
        picked_letter = "?"
    return {
        "picked_letter": picked_letter,
        "picked": id_by_letter.get(picked_letter, "invalid"),
        "raw": content,
        "top3": top3,
        "mass": round(total, 4),
    }


def summarize_results(rows):
    total = len(rows)
    correct = sum(1 for r in rows if r["ok"])
    none_rows = [r for r in rows if r["expected"] == "none"]
    false_pos = sum(1 for r in none_rows if r["picked"] != "none")
    per_skill = {}
    for r in rows:
        exp = r["expected"]
        st = per_skill.setdefault(exp, {"ok": 0, "total": 0})
        st["total"] += 1
        if r["ok"]:
            st["ok"] += 1
    misses = [r for r in rows if not r["ok"]]
    avg_tokens = round(sum(r["prompt_tokens"] for r in rows) / total, 1) if total else 0.0
    avg_sec = round(sum(r["seconds"] for r in rows) / total, 2) if total else 0.0
    return {
        "total": total,
        "correct": correct,
        "accuracy": round(correct / total, 4) if total else 0.0,
        "none_false_positives": false_pos,
        "none_total": len(none_rows),
        "per_skill": per_skill,
        "avg_prompt_tokens": avg_tokens,
        "avg_seconds": avg_sec,
        "misses": misses,
    }


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--server", required=True)
    p.add_argument("--model", required=True)
    p.add_argument("--prompt", choices=sorted(SYSTEM_PROMPTS), default="v1")
    p.add_argument("--split", choices=["practice", "holdout", "all"], default="practice")
    p.add_argument("--skills", default=str(HERE / "skills.json"))
    p.add_argument("--dataset", default=str(HERE / "pick_dataset.json"))
    p.add_argument("--start", type=int, default=0)
    p.add_argument("--end", type=int, default=0)
    p.add_argument("--out", required=True)
    a = p.parse_args()

    skills = json.loads(pathlib.Path(a.skills).read_text(encoding="utf-8"))
    dataset = json.loads(pathlib.Path(a.dataset).read_text(encoding="utf-8"))
    items = [d for d in dataset if a.split == "all" or d["split"] == a.split]
    if a.start or a.end:
        items = items[a.start:(a.end or len(items))]

    log_path = pathlib.Path("/tmp/llama-skills-pick.log")
    with open(log_path, "w", encoding="utf-8") as log:
        server = subprocess.Popen(
            [a.server, "-m", a.model, "--port", "8097", "-c", "8192", "-np", "1", "-t", "4", "--jinja", "--special", "--no-webui"],
            stdout=log,
            stderr=log,
        )
        try:
            wait_ready(server, log_path)
            rows = []
            for idx, item in enumerate(items, 1):
                prompt_text = build_prompt_text(skills, item["message"], a.prompt)
                t0 = time.monotonic()
                resp = post(
                    "/completion",
                    {
                        "prompt": prompt_text,
                        "n_predict": 1,
                        "temperature": 0.0,
                        "seed": 1,
                        "n_probs": 20,
                        "cache_prompt": True,
                    },
                )
                elapsed = round(time.monotonic() - t0, 2)
                scored = score_choice(resp, skills)
                row = {
                    "id": item["id"],
                    "split": item["split"],
                    "message": item["message"],
                    "expected": item["expected"],
                    "ok": scored["picked"] == item["expected"],
                    "prompt_tokens": resp.get("timings", {}).get("prompt_n", 0),
                    "seconds": elapsed,
                    **scored,
                }
                rows.append(row)
                mark = "OK" if row["ok"] else "MISS"
                print(f"[{idx:02d}/{len(items)}] {mark} {item['id']} exp={item['expected']} got={row['picked']} ({elapsed}s)", flush=True)
            summary = summarize_results(rows)
            payload = {
                "model": pathlib.Path(a.model).name,
                "prompt_version": a.prompt,
                "split": a.split,
                "settings": {"context": 8192, "threads": 4, "enable_thinking": False, "temperature": 0.0, "n_predict": 1, "n_probs": 20},
                "summary": summary,
                "rows": rows,
            }
            pathlib.Path(a.out).write_text(json.dumps(payload, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
            print(f"DONE {a.prompt}/{a.split}: {summary['correct']}/{summary['total']} ({summary['accuracy']*100:.1f}%), none_fp={summary['none_false_positives']}/{summary['none_total']}")
        finally:
            server.kill()
            server.wait(timeout=15)


if __name__ == "__main__":
    main()
