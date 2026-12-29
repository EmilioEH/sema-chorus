# Model tests plan

**December 28, 2026.** Emilio decided that Antigravity takes over all model testing. Claude works on the app UI with him.

**Newer for rounds 1 to 3:** [real-jobs-test-plan.md](real-jobs-test-plan.md) has the job list, the checker and the order.

**Goal:** find which on-phone model is best at each job (plan, build, check, talk). Everything must run on Emilio's Fold 8. No cloud AI in the app.

## Step 1: phone test

Update speedtest/ (the model list is in Plan.kt) with:
- Bonsai 2.5 27B: prism-ml/Ternary-Bonsai-2.5-27B-GGUF, Q2_0 (7.7 GB) or Q2_0-mtp (7.9 GB)
- Ornith 1.5 9B: bartowski/Ornith-1.5-9B-GGUF, Q4_0 (5.5 GB)
- Gemma 4 12B: google/gemma-4-12B-it-qat-q4_0-gguf (7.0 GB)
- For talking: LFM3 1.7B (LiquidAI/LFM3-1.7B-GGUF, about 1 GB at 4-bit)
- For talking: Gemma 4 E2B (google/gemma-4-E2B-it-qat-q4_0-gguf, 3.3 GB)

Compare with the Qwen3.5 9B results in docs/fold8-test-results.md.

For each: does it load, are the answers right, read and write speed, memory, heat. One model at a time, with a cool-down.

Check that the engine build includes llama.cpp PRs 30627 and 33347, which add AI chip support that Bonsai needs. Test with GGML_HEXAGON_HOSTBUF=0.

Bonsai's makers report 8.8 tokens/s writing and 132 reading on a Galaxy S26 Ultra. Not yet checked on his Fold.

Also test each talking model loaded beside each coder: does the pair fit in 12 GB, and how much does it slow the coder?

## Step 2: trial (only models that pass step 1)

**Round 1, each step alone, same input for every model:**

- Plan: turn a request into a plan. One fixed model builds every plan, and hidden tests score the result.
- Build: write the code from the same good plan.
- Check: judge a mix of right and broken code. trial/tasks/*/solution has the right versions. Count missed bugs and false alarms.

**Round 2, whole job:** each model alone, then as a team of itself, with the same token budget.

**Round 3, the mix:** best planner, builder and checker together, against the best result of round 2. Run it even if the teams lose round 2. Skip it only if one model wins every step.

The last rematch had 7 jobs, too few to pick winners. Add more jobs first.

Before: 0 of 175 runs got a job fully right, and the team's checker never failed a step. Report "jobs fully right" as well as the average.

- **Repeats / 17-point tie rule (Dec 28):** Seeds of the same job differed by ~23 points on average in the rematch. Treat gaps under ~17 points as a tie, and rerun close models with 3 repeats (ask Emilio before starting).
- **Provisional models (Dec 28):** `SmolSwarm-9B` has no Fold 8 Step 1 result and runs as `Q4_K_M` while `Qwen3.5-9B` and `Ornith-1.5-9B` run as `Q4_0`. Mark its scores provisional until it passes Step 1.
- **Check scoring (Dec 28):** Keywords only **suggest** a candidate match. An external reviewer (never the model being tested) reads each suggested match against the planted bug and saves `yes`/`no` with a short reason in the results. Save the full problem text in each row. The same rule applies to the 12 real jobs in [real-jobs-test-plan.md](real-jobs-test-plan.md).

## Step 3: talking test

Same short chats for both talking models: does it ask a good question when a request is unclear, report progress from saved state without inventing anything, and pass Emilio's exact words to the planner? Then show Emilio replies without names so he can pick.

## Working rules

Tell Emilio before starting long GitHub runs. Write results in docs/ and update docs/HANDOFF.md after each step.
