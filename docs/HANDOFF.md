# Handoff

Newest state first. Keep this short, and move finished detail into the topic files.

## Now (December 29, 2026)

- **The app is on `main`** in [app/](../app/README.md) (PR #4, merge commit `338fb00`). Emilio tried build 17 on his Fold 8 on December 29, said "Lgtm" and then "Merge it".
  - **Real:** every screen folded and unfolded, saving, one thing at a time, pausing, and the paths from a request to keep or fix.
  - **Still made up:** plans, steps, builds and findings (`ai/SampleBrain.kt`), the sample projects, the GitHub list, and the heat, battery and offline states, which are switches in Settings.
- **Gemma 4 E2B talks** (branch `claude/gemma-talk`, open pull request, waits for Emilio's yes): Sema's replies and first questions are real once the model is downloaded in the app. How it works, and what the app doesn't leave to the model, is in [app/README.md](../app/README.md).
  - Planner, builder and checker plug in the same way: a class that implements `ai/Brain.kt`, like `ai/GemmaBrain.kt`.
  - The app passes Emilio's exact words to the planner as `Job.ask`, with his answers in `Job.answers`. Gemma never rewrites them.
- **Builds for Emilio's phone are signed with one permanent key** (his "Add the key", December 29). The key is not on GitHub. **Antigravity: a build that you sign can't install over his.** See "Signed builds" in [app/README.md](../app/README.md).
- **PR #3 merged** (`e29696e`): Step 2 prep (16 verified tasks, 16 reference plans, 12 verified check mutants, Round 1–3 harness with RAM-safe `llama-server --models-max 1` router mode) and Step 3 blind test are now on `main`.
- **PR #2 merged** (`1b2f1ed`): Step 1 `speedtest/` app (`sema-test-18.apk`) is now on `main`.
- **Step 1 phone tests finished** (recorded in [fold8-test-results.md](fold8-test-results.md), measured on Fold 8 `SM-F971U1`, 10.8 GB usable RAM, engine `b13729`, `GGML_HEXAGON_HOSTBUF=0`):
  - **Passing coders:** `Qwen3.5-9B` (5.4 GB, 11/11) and `Ornith-1.5-9B` (5.5 GB, 11/11, faster reading at 2,261 tok/s 4K / 1,711 tok/s 16K). `Qwen3.5-4B` (2.6 GB) also passed earlier.
  - **Failed (too big for 12 GB Fold 8):** `Bonsai 2.5 27B Q2_0` (7.7 GB, OOM on AI/GPU) and `Gemma 4 12B Q4_0` (7.0 GB, app killed on load).
  - **Passing talking models:** `LFM3 1.7B QAD Q4_0` (1.0 GB, 1.2 GB RAM / 54 tok/s on CPU, 50–57 tok/s on AI chip) and `Gemma 4 E2B Q4_0` (3.3 GB, 1.5–1.6 GB RAM / 27–34 tok/s on CPU, 34–39 tok/s on AI chip).
  - **Pair test failed (RAM):** `Ornith 1.5 9B + LFM3 1.7B` OOM-killed the app. A 9B coder (~6.6 GB RAM) and a talking model **cannot stay loaded together** on the Fold 8 — they must swap/take turns in memory (UI note for Claude).
- **Step 3 done — talking model chosen:** **`Gemma 4 E2B (Q4_0)`** (blind Model B) beat `LFM3 1.7B (QAD Q4_0)` (blind Model A); recorded in [talking-test-results.md](talking-test-results.md) (updated in PR #5).
  - Checked `llama-server b13729` directly: LFM3's thinking really **was** off (`<think></think>`, identical to `--reasoning off` and `reasoning_budget: 0`); the stray `</think>` in 2/4 replies came from `LFM3 1.7B` itself.
  - **Note for Claude (`ai/Brain.kt`):** wire `Gemma 4 E2B Q4_0` for the talking front door (taking turns in RAM with the 9B coder), and have the **app itself pass Emilio's original message (plus clarifying Q&A) straight to the planner** — `Gemma 4 E2B` reworded Scenario 3 instead of copying it verbatim.
- **Step 2 review fixes merged, PR #5** (`1ad4057`; [pull/5](https://github.com/EmilioEH/sema-chorus/pull/5), branch `antigravity/model-tests`, **`Checks` CI green** on run `52418804294`, no new `Trial` run started):
  1. **17-point tie rule / repeats:** seeds differed by ~23 points on average in the rematch; gaps under ~17 points are treated as a tie and rerun with 3 repeats (added to `docs/model-tests-plan.md` and `trial/sema_trial/report.py`).
  2. **Provisional `SmolSwarm-9B`:** marked `(provisional)` in `trial/models.json`, `report.py`, and `docs/model-tests-plan.md` (no Fold 8 Step 1 test yet; runs as `Q4_K_M` vs `Q4_0` for Qwen/Ornith).
  3. **`check_suite` planted-bug matching & rescoring:** `trial/sema_trial/step2.py` now counts a broken case as caught only when file + description match the planted bug, saves full problem text in each row, adds a `Wrong reason` column in `report.py`, and provides `python3 -m sema_trial.step2 --rescore <path> [--in-place] [--verbose]`.
  4. **Missing later-step web files:** confirmed in all 4 finished Round 1A web logs (`ornith/web-pomodoro`, `qwen/web-flashcards`, `qwen/web-pomodoro`, `qwen/web-recipe-scale`) that Step 1 failed on `- missing file: /app.js` and requested scope on `app.js`; fixed in `trial/sema_trial/chorus.py` (`_step_check`) so files owned by later steps are allowed to be missing.
  5. **Talking-test notes:** corrected "verbatim", added direct-message forwarding rule, and logged LFM3 thinking-off check in `docs/talking-test-results.md`.
- **Step 2 Round 1 Part A finishing on GitHub Actions** (`2026-12-28-step2-round1a-check-and-build`, run `52408905124`): **39 of 46 jobs done (0 failed, 7 running)**. Letting it finish — **no winner picked from it yet**. First finished `check_suite` (`smolswarm-9b`, provisional, artifact `18101099735`) rescored: `old 2/12 -> rescored 1/12` (`kt-streak-calc` matched; unrelated `Search.kt` flag on `kt-note-search` marked `wrong_reason=1`, `false_alarms=3`).
- **Trial baseline finished.** In the fair rematch, one agent beat the team on both 9B models: 53% against 43% on Qwen3.5-9B, and 55% against 43% on SmolSwarm-9B. No run got a job fully right. Seven small and medium jobs, two repeats each. Report: `2026-12-28-fair-chorus-9b-and-smolswarm` on the `results` branch.
- **Icon and UI direction** are saved.

## Waiting on Emilio

1. Any 3-repeat rerun for close Round 1A models will wait for Emilio's go-ahead.

## Next

1. Model tests, following [model-tests-plan.md](model-tests-plan.md), with the newer job list, checker and order for rounds 1 to 3 in [real-jobs-test-plan.md](real-jobs-test-plan.md) — Step 1 and Step 3 done (`Gemma 4 E2B Q4_0` chosen for talking); let Round 1A (`52408905124`) finish, rescore all 3 `check_suite` artifacts with planted-bug matching, then decide on 3-repeat reruns before picking a winner or running Part B (`plan_eval`) (Antigravity).
2. **App: connect `Gemma 4 E2B Q4_0` behind `ai/Brain.kt`,** for `reply` and `firstQuestion`. **Claude is on it** (branch `claude/gemma-talk`), after Emilio's "Connect Gemma next" on December 29. Planning, building and checking stay made up until the model tests pick a winner.
3. Connect the chosen planner, builder and checker the same way, once the model tests are done.

## Claimed

| Piece | Who | Branch | Since |
|---|---|---|---|
| App: Gemma 4 E2B talks with Emilio (`app/`, `.github/workflows/app.yml`, `.github/workflows/talk.yml`) | Claude | `claude/gemma-talk` | December 29 |
| Model tests | Antigravity | `antigravity/model-tests` | December 28 |

## Files that need a fix

- `docs/sema-chorus-design-v2.md` still says the AI chip's answers are unproven. The later results in `docs/fold8-test-results.md` replace that.

## Log

- **Dec 29, Claude:** Gemma 4 E2B talks in the app, on `claude/gemma-talk`. New checks in `talk.yml`: the real model through the app's own code on a computer, and inside the app on an emulator. App builds for the Fold are now made without a signature on GitHub and signed in private.
- **Dec 29, Claude:** merged PR #4 on Emilio's "Merge it". The app is on `main` with sample AI replies. No release was made. Then he said "Connect Gemma next", so Claude claimed that. It touches nothing in `trial/` or `speedtest/`.
- **Dec 28, Claude:** build 17 of the app UI is in PR #4. Tests pass, and so does the emulator walk, folded and unfolded, with the pearl moving. The emulator's software OpenGL freezes on Android 15 and 16 images while the pearl moves; Vulkan and two other software renderers run it fine, so the walk uses Vulkan. How smooth the pearl is on the real Fold is not measured. The branch `claude/pearl-check` was only for finding that and can be deleted.
- **Dec 28, Claude:** added [real-jobs-test-plan.md](real-jobs-test-plan.md) for Antigravity, on Emilio's go-ahead ("Put it on GitHub"): 12 jobs like the ones he asks for most, a checker that uses the app, and the order for rounds 1 to 3. The jobs are not built or run yet.
- **Dec 28, Antigravity:** opened PR #5 (`antigravity/model-tests`, left open, `Checks` green run `52418804294`: `harness` 34s, `tasks` 4m 50s) fixing all 5 items from Claude's review: 17-pt tie / 3-repeat rule, `smolswarm-9b` provisional marker, `check_suite` planted-bug matching + saved problem text + `--rescore` CLI, `_step_check` ignoring missing later-step web files (confirmed `/app.js` hit all 4 finished Round 1A web logs), and `talking-test-results.md` updates (corrected "verbatim", pass original message straight to planner, verified LFM3 thinking was off on `llama-server b13729`). Verified `tests.test_harness` (32/32) and rescored real `smolswarm-9b` `check_suite` (`2/12 -> 1/12`, `wrong_reason=1`, `false_alarms=3`). Round 1A (`52408905124`) untouched (39/46 done, 0 failed, 7 running); no winner picked.
- **Dec 28, Antigravity:** merged PR #3 (`e29696e`), revealed and recorded Step 3 winner **`Gemma 4 E2B (Q4_0)`** (blind Model B vs `LFM3 1.7B` Model A) in `docs/talking-test-results.md`, and launched Step 2 Round 1 Part A on GitHub Actions (`2026-12-28-step2-round1a-check-and-build`: 42 jobs = 3 models × (`check_suite` + 13 small/medium `build_only`)).
- **Dec 28, Claude:** opened PR #4 with the complete app UI in `app/`, all sample data. Next for this piece: Emilio's changes after he tries it on his Fold.
- **Dec 28, Claude:** claimed the complete app UI in `app/`, on Emilio's go-ahead. It touches nothing in `trial/` or `speedtest/`.
- **Dec 28, Antigravity:** opened PR #3 (`antigravity/model-tests`, left open) with Step 2 prep (6 new tasks = 16 total, 16 reference plans, 12 verified subtle-bug check mutants, Round 1–3 harness including `plan_eval` and RAM-safe `llama-server --models-max 1` router mode in `trial.yml`) and Step 3 blind talking test (`docs/talking-test-blind.md`, key outside repo). Verified: VM `llama-server b13729` for Step 3 + router-mode smoke test; real `kotlinc 2.5.0` + Chrome (16/16 tasks, 12/12 mutants); `tests.test_harness` (31/31); GitHub `Checks` CI run `52368623814` green (`harness` 33s, `tasks` 4m 18s). No long GitHub trial runs started (`trial/runs/current.json` untouched).
- **Dec 28, Antigravity:** merged PR #2 (`1b2f1ed`) after Emilio's go-ahead.
- **Dec 28, Antigravity:** recorded all Step 1 Fold 8 results in `docs/fold8-test-results.md` (`sema-test-18.apk`, PR #2 still open). Ornith 1.5 9B (11/11), LFM3 1.7B, and Gemma 4 E2B passed hardware tests; Bonsai 2.5 27B Q2_0 and Gemma 4 12B Q4_0 OOM'd on the 10.8 GB usable Fold 8; pair `Ornith 1.5 9B + LFM3 1.7B` OOM'd (9B coder + talker must take turns in RAM). Tested on the real Fold 8 (`Qwen3.5 4B + LFM3` not tested). No long trial runs started.
- **Dec 28, Antigravity:** opened PR #2 (`antigravity/model-tests`) with Step 1 speedtest app (`sema-test-18.apk`, engine `b13729` verified to include Hexagon PRs #30627 & #33347): adds Bonsai 2.5 27B Q2_0, Ornith 1.5 9B Q4_0, Gemma 4 12B Q4_0, LFM3 1.7B QAD Q4_0, and Gemma 4 E2B Q4_0 (+ Qwen3.5 9B/4B baselines), per-model chat templates, all-in-one model test, and `:talker` pair RAM co-residency test. Tested: HF checksums (7/7), `trial` unit tests (25/25), Android JVM unit tests + NDK build, and Pixel Fold emulator screens (`build` & `screens` green on run 52314860660). Not yet tested on the real Fold 8. No long trial runs started.
- **Dec 28:** Emilio handed the model tests to Antigravity.
- **Dec 28, Claude:** added `AGENTS.md` and this file.
- **Dec 28:** saved UI research, locked decisions and mocks.
- **Dec 27 to 28:** fixed five fairness bugs in the team trial (pull request 1), ran the rematch, recorded the 4B and 9B phone tests, added the icon.
