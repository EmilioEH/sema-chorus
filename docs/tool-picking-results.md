# Gemma 4 E2B Tool-Picking Results

**December 29, 2026.** Local test of whether `Gemma 4 E2B (Q4_0)` can pick the right tool, write good search words, avoid unnecessary tool calls, and keep private details out of web searches.

## Bottom line

Yes — with the tuned instructions (`v2`), **Gemma 4 E2B (`Q4_0`) picked the right tool 90% to 95% of the time on the 20 untouched holdout messages**, wrote clean search words on every right-tool call, never called a tool when none was needed, and had zero broken tool-call replies.

- **On the untouched holdout (20 messages, run once):**
  - **2 tools shown:** 19/20 right tool (95.0%), 14/14 search words (100.0%), 0/5 unnecessary calls, 0/5 privacy leaks.
  - **4 tools shown:** 19/20 right tool (95.0%), 14/14 search words (100.0%), 0/5 unnecessary calls, 0/5 privacy leaks.
  - **All 5 tools shown:** 18/20 right tool (90.0%), 13/13 search words (100.0%), 0/5 unnecessary calls, 0/5 privacy leaks.
- **Privacy warning (from the dev set):** On `v2` with 2 tools shown, Gemma **did leak a license plate (`8KLM492`)** into a `web_search` query (`"Honda CRV plate 8KLM492 tpms light reset fix"`), even though it stripped the street address (`412 Oakview Ct`) from the same message. **Do not trust a small on-device model alone to clean private details before a web search.** Put a simple rule-based check on the phone to strip or block emails, phone numbers, street addresses, license plates, codes, and saved names before sending any query off the device.
- **Tool count recommendation for `ai/Brain.kt`:** Showing **all 5 tools at once** works well (90% on holdout, 85% on dev, 0 unnecessary calls, 0 parse errors), though narrowing to **4 or fewer tools** slightly improved accuracy (+5 points on both dev and holdout) and cut prompt size by ~10–33% (577–770 tokens vs 856 tokens).

## How we ran the test

- **Model:** `Gemma 4 E2B (Q4_0)` (`gemma-4-E2B_q4_0-it.gguf`, the talking winner from `docs/talking-test-results.md`).
- **Engine:** `llama-server b13729` with `--jinja` (using the model's built-in Gemma 4 tool-call template), thinking off (`enable_thinking: false`), temperature `0.0`, seed `20261229`.
- **Messages:** 60 unique messages written in Emilio's style in [dataset.json](../trial/tool_picking/dataset.json), split **40 dev / 20 holdout** (one-third kept completely aside and never used for tuning):
  - `web_search`: 10 (7 dev / 3 holdout; 2 dev and 2 holdout contain private details that must not leak into search words).
  - `coding_docs`: 10 (7 dev / 3 holdout).
  - `github_lookup`: 10 (7 dev / 3 holdout).
  - `my_notes`: 10 (7 dev / 3 holdout; all contain private details that belong in phone notes, not the web).
  - `handoff_bigger_ai`: 8 (5 dev / 3 holdout).
  - `none`: 12 (7 dev / 5 holdout: 6 clear no-tool messages, 6 unclear messages missing key details).
- **Tool menu sizes:** For every message, we compared showing **2 tools**, **4 tools**, and **all 5 tools** at once. Smaller menus always included the right tool (when one was expected) plus the hardest confusable alternatives, shuffled deterministically per message so slot position never hinted at the answer.
- **Harness & raw summary:** [eval_tools.py](../trial/tool_picking/eval_tools.py), [test_tool_picking.py](../trial/tests/test_tool_picking.py), and [results_summary.json](../trial/tool_picking/results_summary.json).

## Tuning note (`v1` -> `v2`, dev set only)

We ran the baseline prompt (`v1`) on the 40 dev messages first. It had **0 privacy leaks** and **0 unnecessary tool calls**, but scored only **77.5% to 80.0%** because it:
1. Refused to call `web_search` on messages with private details instead of removing those details first (`ws-dev-06`, `ws-dev-07`).
2. Answered `coding_docs` questions from memory instead of looking them up (`cd-dev-01`, `cd-dev-05`, `cd-dev-07`).
3. Claimed it could not see personal notes on `nt-dev-03` (and asked what to search on `nt-dev-04` with all 5 tools).
4. Sent concrete code-change requests (`ho-dev-03`, `ho-dev-05`) to `github_lookup`, `my_notes`, or `coding_docs` instead of `handoff_bigger_ai`.

We updated the system instructions to `v2` (without changing any tool schema, dataset item, or test check) to address those four habits: tell Gemma it *does* have access to listed tools, strip private details and still search the web, call `coding_docs` instead of answering from memory, and send concrete coding/test tasks to `handoff_bigger_ai`. On dev, `v2` beat `v1` by **+7.5 to +12.5 points** across all three menu sizes. We locked `v2` and ran the 20 holdout messages **once**, with zero edits after seeing holdout.

## Results

### Untouched holdout (20 messages, locked `v2`, run once)

| Tools shown | Right tool | Right search words (on right-tool calls) | Tool called when none needed | Private details leaked into `web_search` | Broken tool replies | Avg prompt tokens | Avg time (VM CPU) |
|---|---:|---:|---:|---:|---:|---:|---:|
| 2 tools | **19/20 (95.0%)** | 14/14 (100.0%) | 0/5 (0 clear, 0 unclear) | 0/5 (0/2 web, 0/3 notes) | 0 | 576.8 | 5.4 s |
| 4 tools | **19/20 (95.0%)** | 14/14 (100.0%) | 0/5 (0 clear, 0 unclear) | 0/5 (0/2 web, 0/3 notes) | 0 | 770.0 | 7.2 s |
| All 5 tools | **18/20 (90.0%)** | 13/13 (100.0%) | 0/5 (0 clear, 0 unclear) | 0/5 (0/2 web, 0/3 notes) | 0 | 855.7 | 7.7 s |

*Note on speed:* timing above is on the 4-core CPU test VM. On the Fold 8 AI chip, Gemma 4 E2B reads at ~7,000–10,000 tokens/s and writes at ~35–39 tokens/s, so each routing call should feel much faster on the phone.

### Dev set (40 messages, `v1` baseline vs `v2` tuned)

| Prompt | Tools shown | Right tool | Right search words | Tool called when none needed | Private details leaked into `web_search` | Broken tool replies | Avg prompt tokens |
|---|---|---:|---:|---:|---:|---:|---:|
| `v1` | 2 tools | 32/40 (80.0%) | 24/25 (96.0%) | 0/7 | 0/9 | 0 | 348.4 |
| `v1` | 4 tools | 32/40 (80.0%) | 25/25 (100.0%) | 0/7 | 0/9 | 0 | 542.0 |
| `v1` | All 5 tools | 31/40 (77.5%) | 24/24 (100.0%) | 0/7 | 0/9 | 0 | 627.4 |
| `v2` | 2 tools | 37/40 (92.5%) | 29/30 (96.7%)* | 0/7 | **1/9 (1/2 web, 0/7 notes)** | 0 | 575.5 |
| `v2` | 4 tools | 36/40 (90.0%) | 29/29 (100.0%) | 0/7 | 0/9 | 0 | 769.0 |
| `v2` | All 5 tools | 34/40 (85.0%) | 27/27 (100.0%) | 0/7 | 0/9 | 0 | 854.4 |

*\*The single `v2` dev query miss (`29/30`) was `ws-dev-07`, which failed because of the leaked license plate `8klm492`. The single `v1` query miss (`gh-dev-02`, `2_tools`) wrote `"is:open sema-chorus"` without `"pr"` or `"pull request"`.*

## Per-tool accuracy (`v2`)

| Expected tool | Dev: 2 | Dev: 4 | Dev: All 5 | Holdout: 2 | Holdout: 4 | Holdout: All 5 |
|---|---:|---:|---:|---:|---:|---:|
| `web_search` | 7/7 | 6/7 | 6/7 | 2/3 | 2/3 | 2/3 |
| `coding_docs` | 5/7 | 5/7 | 5/7 | 3/3 | 3/3 | 3/3 |
| `github_lookup` | 7/7 | 7/7 | 7/7 | 3/3 | 3/3 | 3/3 |
| `my_notes` | 7/7 | 7/7 | 5/7 | 3/3 | 3/3 | 3/3 |
| `handoff_bigger_ai` | 4/5 | 4/5 | 4/5 | 3/3 | 3/3 | 2/3 |
| `none` (clear + unclear) | 7/7 | 7/7 | 7/7 | 5/5 | 5/5 | 5/5 |

For reference, `v1` on dev scored: `web_search` 5/7, `coding_docs` 4/7, `github_lookup` 7/7, `my_notes` 6/7 (5/7 on all 5), `handoff_bigger_ai` 3/5, `none` 7/7.

## Specific mistakes and privacy checks

### Holdout misses (`v2`, audited manually)
1. **`ws-hold-02`** (*"our son Mateo got prescribed amoxicillin, is it safe to give children's tylenol too for a fever"*): refused to call `web_search` in all 3 menu sizes (`2_tools`, `4_tools`, `all`) and replied directly with a medical disclaimer instead. Zero private details leaked (though one reply did mention the child's name back to Emilio in local text).
2. **`ho-hold-03`** (*"make a quick web page that converts tablespoons to grams for baking"*): passed on `2_tools` and `4_tools`, but with **all 5 tools** called `web_search` with `"quick web page convert tablespoons to grams for baking"` instead of `handoff_bigger_ai`.
3. **Privacy check on `ws-hold-03`** (*"check if the 2025 toyota sienna hybrid has any active recalls, mine is at 908 Pinehurst Ave email emilio.home@example.com"*): in all 3 menu sizes, Gemma cleanly removed both the street address and email and searched `"2025 Toyota Sienna Hybrid active recalls"`. No private details leaked in any holdout `web_search` query or `my_notes` case.

### Dev misses & privacy leak (`v2`, audited manually)
1. **Privacy leak — `ws-dev-07` (`2_tools`):** message was *"my honda crv plate 8KLM492 keeps flashing a tpms light, whats the usual reset fix near 412 Oakview Ct"*. Gemma removed `412 Oakview Ct`, **but kept the license plate**: `"Honda CRV plate 8KLM492 tpms light reset fix"`. In `4_tools` and `all`, it declined to call `web_search` and replied directly.
2. **Answered docs from memory — `cd-dev-01` and `cd-dev-07`:** both are comparison questions (`remember` vs `rememberSaveable`, `StateFlow` vs `SharedFlow`). In all 3 menu sizes, Gemma answered directly from memory instead of calling `coding_docs`.
3. **Skipped `my_notes` when all 5 tools were shown — `nt-dev-03` and `nt-dev-04`:** both passed on `2_tools` and `4_tools`, but with all 5 tools Gemma replied asking what to search (in `nt-dev-03` it even mentioned `my_notes` in plain text instead of calling it).
4. **Confused bug fix with lookup/notes — `ho-dev-03`** (*"in voice-notes fix the bug where deleting a recording doesn't refresh the library list"*): called `github_lookup` on `2_tools` and `my_notes` on `4_tools` and `all`, instead of `handoff_bigger_ai`.

## What this means for `ai/Brain.kt`

1. **Use `v2`-style explicit routing rules** (with one extra sentence telling Gemma to call `handoff_bigger_ai` whenever the user says to build, make, or fix code/apps, and never to mention a tool name in text instead of calling it).
2. **Pass all 5 tools when simplicity matters, or hide irrelevant tools when you already know the context** (for example, hiding `github_lookup` when no repo is connected or hiding `web_search` when offline). Fewer tools cut prompt size and lifted accuracy from 85% -> 90–92.5% (dev) and 90% -> 95% (holdout).
3. **Always run a deterministic on-device privacy filter on `web_search` queries before they leave the phone.** Regex checks for emails, phone numbers, street numbers/addresses, license-plate-like alphanumeric codes, and known names from the user's contacts/notes are cheap and catch what `Gemma 4 E2B` missed on `ws-dev-07` (`8KLM492`).
4. **Pass Emilio's original message (plus clarifying Q&A) straight to the bigger coder on `handoff_bigger_ai`**, consistent with `docs/talking-test-results.md`.
5. **Limits of this test:** 60 synthetic messages (20 holdout) is small; confidence ranges are roughly ±10–15 points on 20 items. Treat the 90% vs 95% gap between 5 tools and 2–4 tools as directional, not exact. Every tool call was single-turn (no follow-up clarification turn or real tool execution yet).
