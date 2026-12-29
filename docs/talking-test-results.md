# Step 3 Talking Model Results

**December 28, 2026.** Chosen blindly by Emilio from [talking-test-blind.md](talking-test-blind.md) (4 shared scenarios, `llama-server b13729`, temperature `0.2`, thinking off, `max_tokens: 512`, `seed: 20261228`).

## Winner

**`Gemma 4 E2B (Q4_0)`** (`gemma4-e2b`, blind **Model B**).

## Key Reveal

| Blind label | Model | File |
|---|---|---|
| Model A | `LFM3 1.7B (QAD Q4_0)` (`lfm3-1.7b`) | `LFM3-1.7B-QAD-Q4_0.gguf` |
| **Model B (winner)** | **`Gemma 4 E2B (Q4_0)`** (`gemma4-e2b`) | `gemma-4-E2B_q4_0-it.gguf` |

## Why `Gemma 4 E2B (Q4_0)` Won

- **Zero format leaks:** `0/4` replies had stray thinking/format tags (vs `2/4` replies on `LFM3 1.7B` emitting raw `</think>` and repeating text until hitting the 512-token limit).
- **No hallucinated handoffs:** On Scenario 2 (status update from saved state), `Gemma 4 E2B` stated progress plainly, said no build exists yet, and surfaced the open decision without inventing a `PLANNER_HANDOFF:` block.
- **Exact handoff:** On Scenario 3, `Gemma 4 E2B` confirmed in one line and preserved all 6 requested details and constraints, though it **reworded the request rather than copying it verbatim**. `LFM3 1.7B` asked redundant questions about details already given, then repeated itself.
- **Fact-based pushback:** On Scenario 4, `Gemma 4 E2B` pushed back concisely using the Fold 8 RAM limits.
- **Follow-up prompt tuning:** On Scenario 1 (unclear request), `Gemma 4 E2B` asked only 1 clarifying question instead of 2–3. Tune the system prompt during app integration so vague requests reliably get 2–3 sharp questions.

## `LFM3` `</think>` Verification (December 28, 2026)

Checked directly against `llama-server b13729` and `LFM3-1.7B-QAD-Q4_0.gguf` on Scenario 2:

- `/apply-template` with `{}` ends in `<|im_start|>assistant\n<think>` (351 prompt tokens; with `enable_thinking: true`, `reasoning_content` held 417 chars and `content` was empty).
- `/apply-template` with `chat_template_kwargs: {"enable_thinking": false}` ends in `<|im_start|>assistant\n<think></think>` (352 prompt tokens; `reasoning_content` was empty and the answer started straight in `content`) — byte-for-byte identical to `--reasoning off` and `reasoning_budget: 0`.
- **Conclusion:** LFM3's thinking really **was** off during the test. The stray `</think>` in 2 of 4 replies came from `LFM3 1.7B` itself.

## Fold 8 Hardware Trade-Off (from [fold8-test-results.md](fold8-test-results.md))

| Model | File Size | AI Chip RAM (Lowest Free) | AI Read 4K (tok/s) | AI Write (tok/s) | CPU RAM (Lowest Free) | CPU Write (tok/s) | Heat |
|---|---|---|---|---|---|---|---|
| **`Gemma 4 E2B (Q4_0)`** | 3.35 GB | 4.4–4.5 GB (1.2–2.1 GB free) | 8,509–10,106 | 34.4–38.6 | 1.5–1.6 GB (4.8–4.9 GB free) | 26.7–33.8 | Warm (30–35 °C) |
| `LFM3 1.7B (QAD Q4_0)` | 1.05 GB | 2.3 GB (2.9 GB free) | 7,544 | 50.0–57.3 | 1.2 GB (4.0 GB free) | 54.1 | Warm (26–29 °C) |

## App Integration Note (`ai/Brain.kt`)

- Because a 9B coder (~6.6 GB RAM) and the talking model cannot stay loaded together on the 12 GB Fold 8 (`10.8 GB` usable RAM), they must take turns in memory regardless of which talking model is chosen. On its own, `Gemma 4 E2B (Q4_0)` leaves comfortable free memory (~1.2–2.1 GB free on AI chip, ~4.8–4.9 GB free on CPU), stays warm, and writes cleanly without format leaks.
- **Pass Emilio's original message directly to the planner:** because `Gemma 4 E2B` reworded Scenario 3 instead of copying it verbatim, the app itself should forward Emilio's original text (plus any clarifying Q&A) straight to the planner rather than relying on the talking model to relay requirements word for word.
