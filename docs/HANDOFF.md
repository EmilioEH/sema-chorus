# Handoff

Newest state first. Keep this short, and move finished detail into the topic files.

## Now (December 28, 2026)

- **Step 1 phone tests finished** (recorded in [fold8-test-results.md](fold8-test-results.md), measured on Fold 8 `SM-F971U1`, 10.8 GB usable RAM, `sema-test-18.apk` on PR #2, engine `b13729`, `GGML_HEXAGON_HOSTBUF=0`):
  - **Passing coders:** `Qwen3.5-9B` (5.4 GB, 11/11) and `Ornith-1.5-9B` (5.5 GB, 11/11, faster reading at 2,261 tok/s 4K / 1,711 tok/s 16K). `Qwen3.5-4B` (2.6 GB) also passed earlier.
  - **Failed (too big for 12 GB Fold 8):** `Bonsai 2.5 27B Q2_0` (7.7 GB, OOM on AI/GPU) and `Gemma 4 12B Q4_0` (7.0 GB, app killed on load).
  - **Passing talking models:** `LFM3 1.7B QAD Q4_0` (1.0 GB, 1.2 GB RAM / 54 tok/s on CPU, 50–57 tok/s on AI chip) and `Gemma 4 E2B Q4_0` (3.3 GB, 1.5–1.6 GB RAM / 27–34 tok/s on CPU, 34–39 tok/s on AI chip).
  - **Pair test failed (RAM):** `Ornith 1.5 9B + LFM3 1.7B` OOM-killed the app. A 9B coder (~6.6 GB RAM) and a talking model **cannot stay loaded together** on the Fold 8 — they must swap/take turns in memory (UI note for Claude).
- **Trial baseline finished.** In the fair rematch, one agent beat the team on both 9B models: 53% against 43% on Qwen3.5-9B, and 55% against 43% on SmolSwarm-9B. No run got a job fully right. Seven small and medium jobs, two repeats each. Report: `2026-12-28-fair-chorus-9b-and-smolswarm` on the `results` branch.
- **Icon and UI direction** are saved. No app code exists yet.

## Waiting on Emilio

1. Whether to **merge PR #2** (`antigravity/model-tests`, the updated `sema-test-18.apk`).
2. Whether to start **Step 2** (add more coding jobs + prep the Round 1–3 coding trial for Qwen3.5 9B, Ornith 1.5 9B, and SmolSwarm 9B — no long GitHub runs started yet), **Step 3** (short blind talking test for LFM3 1.7B vs Gemma 4 E2B), or both.

## Next

1. Model tests, following [model-tests-plan.md](model-tests-plan.md) — Step 1 done; Steps 2 & 3 next (Antigravity).
2. Settle the UI with Emilio (Claude).
3. Build the first test app with one full loop, once the UI and the models are chosen.

## Claimed

| Piece | Who | Branch | Since |
|---|---|---|---|
| Model tests | Antigravity | `antigravity/model-tests` | December 28 |
| UI design | Claude | none yet | December 28 |

## Files that need a fix

- `docs/sema-chorus-design-v2.md` still says the AI chip's answers are unproven. The later results in `docs/fold8-test-results.md` replace that.

## Log

- **Dec 28, Antigravity:** recorded all Step 1 Fold 8 results in `docs/fold8-test-results.md` (`sema-test-18.apk`, PR #2 still open). Ornith 1.5 9B (11/11), LFM3 1.7B, and Gemma 4 E2B passed hardware tests; Bonsai 2.5 27B Q2_0 and Gemma 4 12B Q4_0 OOM'd on the 10.8 GB usable Fold 8; pair `Ornith 1.5 9B + LFM3 1.7B` OOM'd (9B coder + talker must take turns in RAM). Tested on the real Fold 8 (`Qwen3.5 4B + LFM3` not tested). No long trial runs started.
- **Dec 28, Antigravity:** opened PR #2 (`antigravity/model-tests`) with Step 1 speedtest app (`sema-test-18.apk`, engine `b13729` verified to include Hexagon PRs #30627 & #33347): adds Bonsai 2.5 27B Q2_0, Ornith 1.5 9B Q4_0, Gemma 4 12B Q4_0, LFM3 1.7B QAD Q4_0, and Gemma 4 E2B Q4_0 (+ Qwen3.5 9B/4B baselines), per-model chat templates, all-in-one model test, and `:talker` pair RAM co-residency test. Tested: HF checksums (7/7), `trial` unit tests (25/25), Android JVM unit tests + NDK build, and Pixel Fold emulator screens (`build` & `screens` green on run 52314860660). Not yet tested on the real Fold 8. No long trial runs started.
- **Dec 28:** Emilio handed the model tests to Antigravity.
- **Dec 28, Claude:** added `AGENTS.md` and this file.
- **Dec 28:** saved UI research, locked decisions and mocks.
- **Dec 27 to 28:** fixed five fairness bugs in the team trial (pull request 1), ran the rematch, recorded the 4B and 9B phone tests, added the icon.
