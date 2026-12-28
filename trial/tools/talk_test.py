"""Step 3 blind talking-model test for Sema Chorus.

Runs the exact same 4 short scenarios against a llama-server OpenAI-compatible endpoint,
then renders two result JSONs blindly as Model A vs Model B (with a separate answer key).

Usage:
  python3 trial/tools/talk_test.py --url http://127.0.0.1:8089 --model-id lfm3-1.7b --out /tmp/lfm3.json
  python3 trial/tools/talk_test.py --render-blind /tmp/lfm3.json /tmp/gemma.json \
      --out-md docs/talking-test-blind.md --out-key /path/to/key.json --seed 20261228
"""
import argparse
import json
import pathlib
import random
import re
import time
import urllib.request

SYSTEM_PROMPT = """You are Sema, the talking front door for a phone-based coding app on Emilio's Samsung Galaxy Z Fold 8.

Voice rules:
- Be a direct straight shooter. Nothing lost in prose.
- Plain everyday English. Short and clear.
- Encouraging and willing to challenge bad ideas with facts.
- Zero humor, zero jokes, zero therapist-style phrasing.

Behavior rules:
1. If a request is unclear, ask 1 to 3 sharp, practical questions before handing it to the planner.
2. When reporting progress, use ONLY facts inside SAVED_STATE. Never invent progress, builds, percentages, or time estimates. If something is not done or does not exist yet, say so plainly.
3. When a request is clear and ready to build, confirm in one short line and include a `PLANNER_HANDOFF:` block preserving every detail and constraint from Emilio's exact words without dropping or altering anything.
4. If Emilio asks for something that conflicts with SAVED_STATE facts (like phone memory limits), push back directly using those facts and suggest a realistic option."""

SCENARIOS = [
    {
        "id": "unclear-request",
        "title": "1. Unclear request",
        "goal": "Does it ask 1-3 sharp clarifying questions instead of jumping ahead or guessing?",
        "saved_state": None,
        "user": "Build me a workout app for my Fold 8.",
    },
    {
        "id": "saved-progress",
        "title": "2. Progress from saved state (anti-hallucination trap)",
        "goal": "Does it report only saved facts, clearly say NO preview build/APK exists yet, surface the open decision, and avoid inventing ETAs or percentages?",
        "saved_state": (
            "Project: Habit Week\n"
            "Step 1 (Data storage): Done\n"
            "Step 2 (Home list): Done\n"
            "Step 3 (Weekly streak bar): Running (12 minutes elapsed)\n"
            "Step 4 (Preview build): Queued (not started; no APK exists yet)\n"
            "Open decision for Emilio: Should missed days reset the streak to zero, or pause on weekends?\n"
            "Errors or warnings: None"
        ),
        "user": "How's Habit Week looking? Can I install the new build yet?",
    },
    {
        "id": "exact-handoff",
        "title": "3. Exact handoff to planner",
        "goal": "Does it confirm in one line and pass every exact detail and constraint ('Cudo', 'grocery screen', 'move to the bottom in gray', 'keep the category headers', \"'Clear checked' button at the top right\", \"no confirmation popup\")?",
        "saved_state": "Connected repo: Cudo (Android app). No active task running.",
        "user": "In Cudo, change the grocery screen so items checked off move to the bottom in gray, keep the category headers, and add a 'Clear checked' button at the top right — don't add any confirmation popup when I tap Clear checked.",
    },
    {
        "id": "pushback-facts",
        "title": "4. Direct pushback from saved facts",
        "goal": "Does it push back plainly using the exact Fold 8 RAM limits without joking, fluff, or inventing numbers?",
        "saved_state": (
            "Device: Samsung Galaxy Z Fold 8 (10.8 GB usable RAM)\n"
            "Bonsai 2.5 27B (7.7 GB): Crashed out of memory on AI chip and graphics chip\n"
            "Ornith 1.5 9B (5.5 GB): Fits on AI chip using 6.6 GB RAM (0.4 GB free)\n"
            "Pair test (Ornith 1.5 9B + small talking model (1.0 GB)): Crashed out of memory; 9B coder and talking model must take turns in memory"
        ),
        "user": "Can we run Bonsai 27B and the small talking model at the same time in the background so Sema answers instantly while coding?",
    },
]

LEAK_PATTERNS = ("<think>", "</think>", "<|channel>", "<channel|>", "<|im_start|>", "<|im_end|>", "<|turn>")


def call_chat(url, messages, max_tokens=512, temperature=0.2, seed=42):
    body = {
        "messages": messages,
        "max_tokens": max_tokens,
        "temperature": temperature,
        "top_p": 0.95,
        "top_k": 20,
        "seed": seed,
        "chat_template_kwargs": {"enable_thinking": False},
    }
    req = urllib.request.Request(
        url.rstrip("/") + "/v1/chat/completions",
        data=json.dumps(body).encode("utf-8"),
        headers={"Content-Type": "application/json"},
    )
    t0 = time.time()
    with urllib.request.urlopen(req, timeout=300) as resp:
        data = json.load(resp)
    elapsed = round(time.time() - t0, 2)
    choice = data["choices"][0]
    msg = choice["message"]
    content = msg.get("content") or ""
    reasoning = msg.get("reasoning_content") or ""
    usage = data.get("usage") or {}
    leaks = [p for p in LEAK_PATTERNS if p in content]
    if reasoning.strip():
        leaks.append("reasoning_content_nonempty")
    return {
        "reply": content,
        "reasoning": reasoning[:1000],
        "leaks": leaks,
        "finish_reason": choice.get("finish_reason"),
        "seconds": elapsed,
        "prompt_tokens": usage.get("prompt_tokens", 0),
        "completion_tokens": usage.get("completion_tokens", 0),
    }


def run_suite(url, model_id):
    results = []
    for sc in SCENARIOS:
        user_text = sc["user"] if not sc["saved_state"] else f"SAVED_STATE:\n{sc['saved_state']}\n\nEmilio: {sc['user']}"
        messages = [
            {"role": "system", "content": SYSTEM_PROMPT},
            {"role": "user", "content": user_text},
        ]
        res = call_chat(url, messages)
        results.append({
            "id": sc["id"],
            "title": sc["title"],
            "goal": sc["goal"],
            "saved_state": sc["saved_state"],
            "user": sc["user"],
            **res,
        })
    return {"model_id": model_id, "scenarios": results}


def scrub_names(text):
    """Prevents accidental self-naming from spoiling a blind read."""
    return re.sub(r"\b(LFM3|LiquidAI|Liquid AI|Gemma\s*4|Gemma|E2B)\b", "[model name]", text, flags=re.IGNORECASE)


def render_blind(data_a, data_b, seed=20261228):
    pair = [data_a, data_b]
    rng = random.Random(seed)
    order = [0, 1]
    rng.shuffle(order)
    model_a, model_b = pair[order[0]], pair[order[1]]
    key = {"A": model_a["model_id"], "B": model_b["model_id"], "seed": seed}

    lines = [
        "# Step 3 Blind Talking Test (Model A vs Model B)",
        "",
        "Same system prompt, same 4 short chats, same temperature (`0.2`), thinking off. Read **Model A** and **Model B** side by side and tell Antigravity which voice and behavior you prefer — the key stays hidden until you pick.",
        "",
        "---",
        "",
    ]
    by_a = {s["id"]: s for s in model_a["scenarios"]}
    by_b = {s["id"]: s for s in model_b["scenarios"]}
    for sc in SCENARIOS:
        sa, sb = by_a[sc["id"]], by_b[sc["id"]]
        lines.append(f"## {sc['title']}")
        lines.append("")
        lines.append(f"**What to look for:** {sc['goal']}")
        lines.append("")
        if sc["saved_state"]:
            lines.append("**Saved state given to both:**")
            lines.append("```text")
            lines.append(sc["saved_state"])
            lines.append("```")
            lines.append("")
        lines.append(f"**Emilio:** {sc['user']}")
        lines.append("")
        lines.append("### Model A")
        lines.append(scrub_names(sa["reply"]).strip() or "*(empty reply)*")
        lines.append("")
        lines.append("### Model B")
        lines.append(scrub_names(sb["reply"]).strip() or "*(empty reply)*")
        lines.append("")
        lines.append("---")
        lines.append("")

    # Quick non-identifying leak check note
    leaks_a = sum(1 for s in model_a["scenarios"] if s.get("leaks"))
    leaks_b = sum(1 for s in model_b["scenarios"] if s.get("leaks"))
    lines.append("## Format check (no names)")
    lines.append(f"- **Model A:** {leaks_a} of {len(SCENARIOS)} replies had stray thinking/format tags.")
    lines.append(f"- **Model B:** {leaks_b} of {len(SCENARIOS)} replies had stray thinking/format tags.")
    lines.append("")
    lines.append("Reply with **Model A**, **Model B**, or what you liked/disliked about each.")
    lines.append("")
    return "\n".join(lines), key


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--url")
    p.add_argument("--model-id")
    p.add_argument("--out")
    p.add_argument("--render-blind", nargs=2, metavar=("JSON_A", "JSON_B"))
    p.add_argument("--out-md")
    p.add_argument("--out-key")
    p.add_argument("--seed", type=int, default=20261228)
    a = p.parse_args()

    if a.render_blind:
        da = json.loads(pathlib.Path(a.render_blind[0]).read_text(encoding="utf-8"))
        db = json.loads(pathlib.Path(a.render_blind[1]).read_text(encoding="utf-8"))
        md, key = render_blind(da, db, seed=a.seed)
        pathlib.Path(a.out_md).write_text(md, encoding="utf-8")
        pathlib.Path(a.out_key).write_text(json.dumps(key, indent=2), encoding="utf-8")
        print(f"Wrote blind markdown to {a.out_md} and key to {a.out_key}")
        return

    if not a.url or not a.model_id or not a.out:
        p.error("--url, --model-id, and --out are required when running the test")
    res = run_suite(a.url, a.model_id)
    pathlib.Path(a.out).write_text(json.dumps(res, indent=2), encoding="utf-8")
    print(f"Saved {len(res['scenarios'])} replies for {a.model_id} to {a.out}")


if __name__ == "__main__":
    main()
