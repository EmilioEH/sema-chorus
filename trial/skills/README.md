# Skills test (`trial/skills/`)

Tests whether **Gemma 4 E4B** (Unsloth's `gemma-4-E4B-it-qat-UD-Q4_K_XL.gguf`, the app's talking model) can:
1. Pick the right skill page (or none) from 8 short Android and web app skills using single-letter choice (`A`–`I`).
2. Turn a short interview into one 3-part skill page (`## Code`, `## Facts`, `## Judgment`), preserving sources and dates and flagging unsourced claims instead of inventing them.

Results and every single miss are written in [results.md](results.md).

## Files

| File | What it is |
|---|---|
| `skills/*.md` | 8 example skills, each with `## Code`, `## Facts` (source + date), and `## Judgment` |
| `skills.json` | Index of the 8 skills with short routing summaries |
| `pick_dataset.json` | 60 Emilio-style messages: 40 `practice` (4 per skill + 8 `none`), 20 `holdout` (2 per skill + 4 `none`, run once) |
| `run_pick.py` | Skill-picking runner matching the app's single-letter `choose` pattern (`llama-server b13729`, thinking off) |
| `pick_results.json` | Full raw outputs, probabilities, summaries, and misses for practice and holdout |
| `interviews.json` | 6 short interviews with 37 tagged user answers, including 3 unsourced/undated claims |
| `run_interview.py` | Generates one Markdown skill page per interview and parses its sections |
| `interview_outputs/*.md` | Exact raw skill pages written by Gemma 4 E4B |
| `interview_results.json` | Metadata, token counts, timing, and section parse for each interview |
| `interview_audit.json` | Manual item-by-item audit of all 37 tagged items plus extra/hallucinated lines |
| `results.md` | Plain-English write-up with every miss listed |

## Reproduce

1. Download Gemma 4 E4B (Unsloth) outside the repo:
   ```bash
   bash trial/voice/get-model.sh m6 /tmp/sema-talk-test/models/gemma-4-E4B-it-qat-UD-Q4_K_XL.gguf
   ```
2. Run skill picking (`--prompt v1`/`v2`, `--split practice` for tuning, `--split holdout` once when locked):
   ```bash
   python3 trial/skills/run_pick.py --server /path/to/llama-server \
     --model /tmp/sema-talk-test/models/gemma-4-E4B-it-qat-UD-Q4_K_XL.gguf \
     --prompt v1 --split practice --out /tmp/pick_v1_practice.json
   ```
3. Run interview-to-skill-page conversion:
   ```bash
   python3 trial/skills/run_interview.py --server /path/to/llama-server \
     --model /tmp/sema-talk-test/models/gemma-4-E4B-it-qat-UD-Q4_K_XL.gguf
   ```
4. Run offline checks:
   ```bash
   python3 -m unittest trial/tests/test_skills.py
   ```
