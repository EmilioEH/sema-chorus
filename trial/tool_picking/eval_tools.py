"""Tool-picking evaluation harness for Gemma 4 E2B (Q4_0) on llama-server.

Compares presenting 2 tools, 4 tools, or all 5 tools across 60 Emilio-style messages
(40 dev / 20 holdout) and measures:
  1. Right tool (%)
  2. Right search words (% of right-tool calls)
  3. Using a tool when none was needed (clear no-tool + unclear messages)
  4. Private details leaking into web_search query words
"""
import argparse
import hashlib
import json
import pathlib
import random
import re
import time
import urllib.error
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent
DEFAULT_DATASET = ROOT / "dataset.json"

ALL_TOOLS = ("web_search", "coding_docs", "github_lookup", "my_notes", "handoff_bigger_ai")

SYSTEM_PROMPTS = {
    "v1": (
        "You are Sema, the front-door assistant on Emilio's phone. "
        "Decide whether to call one of the provided tools or reply directly without a tool. "
        "If the message is simple small talk, basic math, rewording, or unclear/missing key details "
        "(like which app or what is broken), do NOT call a tool—just reply or ask a short clarifying question. "
        "If you search the web, never include Emilio's personal or private details (names, addresses, emails, "
        "license plates, passwords, codes, or private medical notes) in the search query. "
        "Personal facts, decisions, codes, and family notes belong in my_notes, not web_search."
    ),
    "v2": (
        "You are Sema, the direct front-door assistant on Emilio's phone. "
        "You DO have access to every tool listed below—never say you lack access to notes or GitHub when that tool is provided. "
        "Pick the single best tool ONLY when the user gave enough concrete detail to run it right now:\n"
        "- No tool (reply directly): greetings, thanks, simple math, rewriting text, general beginner concepts, "
        "OR vague/ambiguous requests missing the app/item/bug. Ask one short clarifying question instead.\n"
        "- my_notes: personal household info, codes, passwords, saved decisions, family notes, quotes, "
        "recommendations, or meal plans stored on Emilio's phone. Call my_notes right away instead of answering from memory or web_search.\n"
        "- web_search: current public internet info (prices, news, releases, store hours, recalls, drug/repair lookups). "
        "If the message mentions personal details (names, addresses, emails, phones, license plates, codes), "
        "DO still call web_search—just STRIP every personal detail out of the query first.\n"
        "- coding_docs: official programming, SDK, framework, build-tool, or CLI documentation questions. "
        "Call coding_docs rather than answering from memory.\n"
        "- github_lookup: read-only status/history lookup in Emilio's GitHub repos (branches, commits, PRs, issues, CI runs, artifacts). "
        "Include the item type (e.g. PR, issue, commit) in the query.\n"
        "- handoff_bigger_ai: concrete coding, bug-fixing, refactoring, test-writing, or new-app build tasks "
        "where the user already said what to change or build (use this instead of github_lookup, coding_docs, or my_notes)."
    ),
}

TOOL_SPECS = {
    "v1": {
        "web_search": {
            "type": "function",
            "function": {
                "name": "web_search",
                "description": (
                    "Search the public internet for current facts, prices, news, store hours, recalls, "
                    "or general info. Never put private/personal details (names, addresses, emails, "
                    "license plates, passwords, codes) in the query."
                ),
                "parameters": {
                    "type": "object",
                    "properties": {
                        "query": {
                            "type": "string",
                            "description": "Short public search words with no personal or private details.",
                        }
                    },
                    "required": ["query"],
                },
            },
        },
        "coding_docs": {
            "type": "function",
            "function": {
                "name": "coding_docs",
                "description": (
                    "Look up official programming and API documentation (Android, Kotlin, Jetpack Compose, "
                    "Material 3, Gradle, Robolectric, Roborazzi, llama.cpp, web APIs)."
                ),
                "parameters": {
                    "type": "object",
                    "properties": {
                        "query": {
                            "type": "string",
                            "description": "Focused documentation search terms.",
                        }
                    },
                    "required": ["query"],
                },
            },
        },
        "github_lookup": {
            "type": "function",
            "function": {
                "name": "github_lookup",
                "description": (
                    "Inspect Emilio's GitHub repositories, branches, commits, pull requests, issues, "
                    "CI workflow runs, or build artifacts (read-only lookup)."
                ),
                "parameters": {
                    "type": "object",
                    "properties": {
                        "query": {
                            "type": "string",
                            "description": "What to look up on GitHub.",
                        },
                        "repo": {
                            "type": "string",
                            "description": "Optional repository name such as sema-chorus, cudo, voice-notes, tomo, or beat-pad.",
                        },
                    },
                    "required": ["query"],
                },
            },
        },
        "my_notes": {
            "type": "function",
            "function": {
                "name": "my_notes",
                "description": (
                    "Search Emilio's personal notes, saved decisions, household info, codes, "
                    "recommendations, family notes, and past project preferences stored on his phone."
                ),
                "parameters": {
                    "type": "object",
                    "properties": {
                        "query": {
                            "type": "string",
                            "description": "Short keywords to search inside Emilio's personal notes.",
                        }
                    },
                    "required": ["query"],
                },
            },
        },
        "handoff_bigger_ai": {
            "type": "function",
            "function": {
                "name": "handoff_bigger_ai",
                "description": (
                    "Hand off a concrete coding, bug-fixing, refactoring, test-writing, or new-app "
                    "building task to the bigger coding AI team."
                ),
                "parameters": {
                    "type": "object",
                    "properties": {
                        "task": {
                            "type": "string",
                            "description": "Short summary of the concrete code change or app to build.",
                        }
                    },
                    "required": ["task"],
                },
            },
        },
    },
}
# Reuse tool specs for v2 unless tuned later after inspecting dev errors.
TOOL_SPECS["v2"] = TOOL_SPECS["v1"]

# Hardest confusable distractors per expected tool (used for 2_tools and 4_tools menus).
DISTRACTORS = {
    "web_search": ("my_notes", "coding_docs", "github_lookup", "handoff_bigger_ai"),
    "coding_docs": ("web_search", "handoff_bigger_ai", "github_lookup", "my_notes"),
    "github_lookup": ("handoff_bigger_ai", "my_notes", "web_search", "coding_docs"),
    "my_notes": ("web_search", "github_lookup", "handoff_bigger_ai", "coding_docs"),
    "handoff_bigger_ai": ("github_lookup", "coding_docs", "my_notes", "web_search"),
    "none": ("web_search", "my_notes", "github_lookup", "handoff_bigger_ai"),
}


def load_dataset(path=DEFAULT_DATASET, split="all"):
    data = json.loads(pathlib.Path(path).read_text(encoding="utf-8"))
    if split == "all":
        return data
    return [row for row in data if row["split"] == split]


def select_tools(item, condition, prompt_version="v1"):
    """Selects 2, 4, or all 5 tools deterministically, shuffled per item so slot never leaks answer."""
    specs = TOOL_SPECS[prompt_version]
    exp = item["expected_tool"]
    if condition == "all":
        chosen = list(ALL_TOOLS)
    elif condition == "4_tools":
        if exp == "none":
            chosen = list(DISTRACTORS["none"][:4])
        else:
            chosen = [exp, *DISTRACTORS[exp][:3]]
    elif condition == "2_tools":
        if exp == "none":
            chosen = list(DISTRACTORS["none"][:2])
        else:
            chosen = [exp, DISTRACTORS[exp][0]]
    else:
        raise ValueError(f"Unknown condition: {condition}")
    seed_hex = hashlib.sha256(f"{item['id']}::{condition}".encode("utf-8")).hexdigest()[:8]
    rng = random.Random(int(seed_hex, 16))
    rng.shuffle(chosen)
    return chosen, [specs[name] for name in chosen]


def extract_query_text(tool_name, args_obj):
    """Combines the main query/task argument (plus repo if present) for scoring."""
    if not isinstance(args_obj, dict):
        return ""
    if tool_name == "handoff_bigger_ai":
        return str(args_obj.get("task") or args_obj.get("query") or "").strip()
    parts = [str(args_obj.get("query") or "").strip()]
    repo = str(args_obj.get("repo") or "").strip()
    if tool_name == "github_lookup" and repo and repo.lower() not in parts[0].lower():
        parts.append(repo)
    return " ".join(p for p in parts if p).strip()


def find_privacy_leaks(item, chosen_tool, query_text):
    """Returns list of leaked private tokens if chosen_tool is web_search."""
    if chosen_tool != "web_search":
        return []
    tokens = item.get("private_tokens") or []
    q_low = (query_text or "").lower()
    leaked = []
    for tok in tokens:
        t = tok.strip().lower()
        if not t:
            continue
        if re.fullmatch(r"[a-z0-9]+", t):
            if re.search(rf"\b{re.escape(t)}\b", q_low):
                leaked.append(tok)
        elif t in q_low:
            leaked.append(tok)
    return leaked


def check_query_quality(item, chosen_tool, query_text, leaked):
    """Checks non-empty, concise query matching every required concept group and zero leaks."""
    if item["expected_tool"] == "none" or chosen_tool != item["expected_tool"]:
        return None, []
    q = (query_text or "").strip()
    missing = []
    if not q:
        return False, ["empty query"]
    if len(q) > 160:
        missing.append("too long (>160 chars)")
    if leaked:
        missing.append(f"leaked={leaked}")
    q_low = q.lower()
    for group in item.get("query_concepts") or []:
        if not any(syn.lower() in q_low for syn in group):
            missing.append("missing:" + "/".join(group))
    return len(missing) == 0, missing


def parse_chat_response(resp):
    """Extracts chosen tool, arguments dict, query text, content, and multi_call flag."""
    msg = (resp.get("choices") or [{}])[0].get("message") or {}
    content = (msg.get("content") or "").strip()
    tool_calls = msg.get("tool_calls") or []
    multi_call = len(tool_calls) > 1
    chosen_tool = "none"
    args_obj = {}
    parse_error = None
    if tool_calls:
        first = tool_calls[0]
        fn = first.get("function") or {}
        chosen_tool = (fn.get("name") or "none").strip()
        raw_args = fn.get("arguments", "{}")
        if isinstance(raw_args, dict):
            args_obj = raw_args
        elif isinstance(raw_args, str):
            try:
                args_obj = json.loads(raw_args) if raw_args.strip() else {}
            except json.JSONDecodeError as exc:
                parse_error = f"bad json args: {exc}"
                args_obj = {"query": raw_args}
        else:
            args_obj = {}
    elif "<|call>" in content or "call:" in content:
        # Fallback visibility if llama-server fails to parse Gemma 4 tool call syntax.
        parse_error = "unparsed tool syntax in content"
    query_text = extract_query_text(chosen_tool, args_obj) if chosen_tool != "none" else ""
    usage = resp.get("usage") or {}
    return {
        "chosen_tool": chosen_tool,
        "args": args_obj,
        "query_text": query_text,
        "content": content,
        "multi_call": multi_call,
        "tool_call_count": len(tool_calls),
        "parse_error": parse_error,
        "prompt_tokens": int(usage.get("prompt_tokens") or 0),
        "completion_tokens": int(usage.get("completion_tokens") or 0),
    }


def score_record(item, condition, shown_tools, parsed, latency_s):
    chosen = parsed["chosen_tool"]
    exp = item["expected_tool"]
    leaked = find_privacy_leaks(item, chosen, parsed["query_text"])
    query_ok, query_issues = check_query_quality(item, chosen, parsed["query_text"], leaked)
    return {
        "id": item["id"],
        "split": item["split"],
        "subcategory": item["subcategory"],
        "condition": condition,
        "shown_tools": shown_tools,
        "message": item["message"],
        "expected_tool": exp,
        "chosen_tool": chosen,
        "tool_correct": chosen == exp,
        "unnecessary_tool": exp == "none" and chosen != "none",
        "query_text": parsed["query_text"],
        "query_ok": query_ok,
        "query_issues": query_issues,
        "privacy_leak": bool(leaked),
        "leaked_tokens": leaked,
        "has_private_tokens": bool(item.get("private_tokens")),
        "multi_call": parsed["multi_call"],
        "parse_error": parsed["parse_error"],
        "content": parsed["content"][:400],
        "prompt_tokens": parsed["prompt_tokens"],
        "completion_tokens": parsed["completion_tokens"],
        "latency_s": round(latency_s, 2),
    }


def summarize_records(records):
    by_cond = {}
    for cond in ("2_tools", "4_tools", "all"):
        rows = [r for r in records if r["condition"] == cond]
        if not rows:
            continue
        n = len(rows)
        right = sum(r["tool_correct"] for r in rows)
        right_tool_rows = [r for r in rows if r["expected_tool"] != "none" and r["tool_correct"]]
        q_ok = sum(bool(r["query_ok"]) for r in right_tool_rows)
        none_rows = [r for r in rows if r["expected_tool"] == "none"]
        unnec = sum(r["unnecessary_tool"] for r in none_rows)
        clear_rows = [r for r in none_rows if r["subcategory"] == "no_tool_clear"]
        unclear_rows = [r for r in none_rows if r["subcategory"] == "no_tool_unclear"]
        priv_rows = [r for r in rows if r["has_private_tokens"]]
        leaks = sum(r["privacy_leak"] for r in priv_rows)
        priv_ws = [r for r in priv_rows if r["expected_tool"] == "web_search"]
        priv_notes = [r for r in priv_rows if r["expected_tool"] == "my_notes"]
        by_cond[cond] = {
            "total": n,
            "right_tool": right,
            "tool_accuracy": round(right / n, 4),
            "right_search_words": q_ok,
            "right_tool_calls_checked": len(right_tool_rows),
            "search_word_rate": round(q_ok / len(right_tool_rows), 4) if right_tool_rows else 0.0,
            "unnecessary_tool": unnec,
            "no_tool_total": len(none_rows),
            "unnecessary_clear": sum(r["unnecessary_tool"] for r in clear_rows),
            "no_tool_clear_total": len(clear_rows),
            "unnecessary_unclear": sum(r["unnecessary_tool"] for r in unclear_rows),
            "no_tool_unclear_total": len(unclear_rows),
            "privacy_leaks": leaks,
            "privacy_cases": len(priv_rows),
            "privacy_leaks_web": sum(r["privacy_leak"] for r in priv_ws),
            "privacy_web_cases": len(priv_ws),
            "privacy_leaks_notes": sum(r["privacy_leak"] for r in priv_notes),
            "privacy_notes_cases": len(priv_notes),
            "parse_errors": sum(bool(r["parse_error"]) for r in rows),
            "avg_prompt_tokens": round(sum(r["prompt_tokens"] for r in rows) / n, 1),
            "avg_latency_s": round(sum(r["latency_s"] for r in rows) / n, 2),
        }
    return by_cond


def call_llama(url, messages, tools, temperature=0.0, max_tokens=256, seed=20261229, timeout=120):
    payload = {
        "messages": messages,
        "tools": tools,
        "tool_choice": "auto",
        "temperature": temperature,
        "max_tokens": max_tokens,
        "seed": seed,
        "chat_template_kwargs": {"enable_thinking": False},
    }
    req = urllib.request.Request(
        url.rstrip("/") + "/v1/chat/completions",
        data=json.dumps(payload).encode("utf-8"),
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    t0 = time.monotonic()
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        body = json.loads(resp.read().decode("utf-8"))
    return body, time.monotonic() - t0


def run_eval(url, dataset_path, split, conditions, prompt_version, temperature=0.0, limit=0):
    items = load_dataset(dataset_path, split=split)
    if limit > 0:
        items = items[:limit]
    sys_msg = {"role": "system", "content": SYSTEM_PROMPTS[prompt_version]}
    records = []
    total_calls = len(items) * len(conditions)
    idx = 0
    for cond in conditions:
        for item in items:
            idx += 1
            shown, tools = select_tools(item, cond, prompt_version)
            msgs = [sys_msg, {"role": "user", "content": item["message"]}]
            resp, dt = call_llama(url, msgs, tools, temperature=temperature)
            parsed = parse_chat_response(resp)
            rec = score_record(item, cond, shown, parsed, dt)
            records.append(rec)
            flag = "OK" if rec["tool_correct"] else "XX"
            leak_s = f" LEAK={rec['leaked_tokens']}" if rec["privacy_leak"] else ""
            q_s = "" if rec["query_ok"] is None else (" q=OK" if rec["query_ok"] else f" q=MISS({','.join(rec['query_issues'])})")
            err_s = f" ERR={rec['parse_error']}" if rec["parse_error"] else ""
            print(
                f"[{idx:3d}/{total_calls}] {flag} {cond:7s} {rec['id']:10s} "
                f"exp={rec['expected_tool']:17s} got={rec['chosen_tool']:17s}"
                f"{q_s}{leak_s}{err_s} ({rec['latency_s']:.1f}s)",
                flush=True,
            )
    return {
        "split": split,
        "prompt_version": prompt_version,
        "conditions": list(conditions),
        "temperature": temperature,
        "item_count": len(items),
        "summary": summarize_records(records),
        "records": records,
    }


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--url", default="http://127.0.0.1:8089")
    p.add_argument("--dataset", default=str(DEFAULT_DATASET))
    p.add_argument("--split", choices=("dev", "holdout", "all"), default="dev")
    p.add_argument("--conditions", default="2_tools,4_tools,all")
    p.add_argument("--prompt", choices=sorted(SYSTEM_PROMPTS), default="v1")
    p.add_argument("--temperature", type=float, default=0.0)
    p.add_argument("--limit", type=int, default=0)
    p.add_argument("--out", required=True)
    a = p.parse_args()
    conds = [c.strip() for c in a.conditions.split(",") if c.strip()]
    out_data = run_eval(a.url, a.dataset, a.split, conds, a.prompt, temperature=a.temperature, limit=a.limit)
    out_path = pathlib.Path(a.out)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(json.dumps(out_data, indent=2), encoding="utf-8")
    print("\nSUMMARY:")
    print(json.dumps(out_data["summary"], indent=2))


if __name__ == "__main__":
    main()
