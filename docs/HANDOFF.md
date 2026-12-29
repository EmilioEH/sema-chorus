# Handoff

Newest state first. Keep this short, and move finished detail into the topic files.

## Now (December 28, 2026)

- **PR #5 merged** (`1ad4057`): all 5 Step 2 / Step 3 review fixes (17-pt tie / 3-repeat rule, `smolswarm-9b` provisional marker, suggestion-only `check_suite` planted-bug matching requiring external `yes`/`no` + short reason, `_step_check` ignoring missing later-step web files, and `talking-test-results.md` updates).
- **Real jobs setup ready in PR #6** (branch `antigravity/real-jobs`, no long `Trial` run started, `trial/runs/current.json` untouched):
  - **12 Android real jobs proved (12/12):** under `trial/real_tasks/` (11 fetched from `EmilioEH/cudo` and `EmilioEH/voice-notes` by commit with `.git`/`.github` stripped; `new-dinner-picker` local empty Compose starter + solution with `report_separately: true`). Start passes existing non-screenshot tests and fails hidden checks; real change passes both; jobs 1, 3, and 7 save cover + inner Roborazzi PNGs.
  - **Lookup tools, live app drivers, and app-running checker:** `<list/>`, `<search/>`, `<read/>` (`workspace.py`, `actions.py`, `prompts.py`); persistent Robolectric TCP JSON-lines app drivers (`trial/tools/android_driver/`, verified live on Cudo, Vox Motif, Dinner Picker); `app_check()` / `review_with_app()` (zero code shown, 25-action cap, `couldnt_check` explicit, max 2 fix rounds); matching `<app .../>` tools for `solo`.
  - **Checker benchmark & CI wiring:** 24 mutations (`missing_part` + `regression` across all 12 jobs) proved unique (`count=1`) and compiling with `:app:compileDebugKotlin` (**24/24 OK**); `real_check_suite.py` (48 cases: `clean`, `start`, `missing_part`, `regression`, suggestion-only keyword matching requiring external `yes`/`no` + reason); sharded CI jobs in `plan.py` (1 job/task for `real_check_code` and `real_check_app`); conditional Java 17 / Android SDK 36 / build-tools 35.0.0 + Gradle and `vox-libs` cache in `trial.yml`; `model_swaps` tracking (`llm.py`, `run.py`); `report.py` separates `new-dinner-picker`, shows readable job kinds, aggregates sharded `real_check_*` runs, prints zero-solved note, and adds `Real Checker Comparison`.
  - **Timing finding & KV-cache fix:** local VM 4-core CPU speed for `Qwen3.5-9B Q4_0` (`9.9–10.3 tok/s` read, `4.16 tok/s` write, `10.35 GB` RSS at `-c 24576`) matches GitHub Actions Round 1A (`9.6–10.0 tok/s` read, `3.85–3.91 tok/s` write). Caught and fixed a KV-cache miss between `_explore_for_plan()` and `plan()` in `chorus.py` (plus shorter `(NL)` `<list/>` entries and search-first hint). A full job (~25–45 min on 4-core CPU) exceeds the VM's 10-minute command limit, so ready for a 1-job GitHub timing run after PR #6 merges and Round 1A finishes.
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
- **Step 2 Round 1 Part A finishing on GitHub Actions** (`2026-12-28-step2-round1a-check-and-build`, run `52408905124`): **45 of 46 jobs done (0 failed, 1 running: `ornith-1.5-9b / all check_suite 1`)**. Warm-up only — **no winner picked from it yet**. First two `check_suite` artifacts downloaded for external review (`smolswarm-9b` provisional, `qwen3.5-9b-q4_0`).
- **Trial baseline finished.** In the fair rematch, one agent beat the team on both 9B models: 53% against 43% on Qwen3.5-9B, and 55% against 43% on SmolSwarm-9B. No run got a job fully right. Seven small and medium jobs, two repeats each. Report: `2026-12-28-fair-chorus-9b-and-smolswarm` on the `results` branch.
- **The complete app UI is ready to try, build 17,** in PR #4 ([pull/4](https://github.com/EmilioEH/sema-chorus/pull/4), branch `claude/app-ui`), with sample AI replies. New after Emilio tried build 6 on his Fold: a floating bottom bar (Sema, Inbox, Projects) and Sema as an animated pearl. Build 17 was tested on an emulator at the Fold 8's two screen sizes, not on the real phone yet. Real models connect through one interface, `ai/Brain.kt`. See `app/README.md` on that branch for what was decided and what is open to change.
- **Icon and UI direction** are saved.

## Waiting on Emilio

1. **PR #6 (real jobs harness):** whether to merge PR #6 (`antigravity/real-jobs`) once reviewed, then go-ahead to run a single GitHub timing job before any full real-jobs run.
2. **PR #4, the app UI:** try build 17 on the Fold 8, then say what to change or that it can be merged.
3. Any full real-jobs run (or 3-repeat rerun) will wait for Emilio's go-ahead with job count and estimated runtime.

## Next

1. Model tests, following [real-jobs-test-plan.md](real-jobs-test-plan.md) (adds to [model-tests-plan.md](model-tests-plan.md)) — 12 real jobs + 24 checker mutations + app-running checker ready in PR #6; let Round 1A (`52408905124`) finish (warm-up only), review its 3 `check_suite` artifacts externally with `yes`/`no` + short reason, merge PR #6, run 1 timed real job on GitHub Actions to confirm wall-clock cost, then ask Emilio before starting full real-jobs runs (Antigravity).
2. Build the complete UI as a native Android app, with sample AI replies behind one interface (Claude). Emilio, December 28: go forward with the full UI build and fake the AI replies while the models are still being tested.
3. Connect the chosen models to that interface, once Emilio has tried the UI and the models are chosen.

## Claimed

| Piece | Who | Branch | Since |
|---|---|---|---|
| Model tests (real jobs) | Antigravity | `antigravity/real-jobs` | December 28 |
| App UI (`app/`), sample AI replies | Claude | `claude/app-ui` | December 28 |

## Files that need a fix

- `docs/sema-chorus-design-v2.md` still says the AI chip's answers are unproven. The later results in `docs/fold8-test-results.md` replace that.

## Log

- **Dec 28, Antigravity:** opened PR #6 (`antigravity/real-jobs`, left open) with all 12 proved Android real jobs (`trial/real_tasks/`, 24/24 proved compiling checker mutations), lookup tools, live Robolectric app drivers, app-running checker + `real_check_suite.py`, sharded `plan.py` + conditional Android SDK 36 setup in `trial.yml`, `model_swaps` tracking, `report.py` updates, KV-cache prefix fix in `chorus.py`, and compact `<list/>` output. Timed VM CPU (`Qwen3.5-9B Q4_0`: `9.9–10.3 tok/s` read, `4.16 tok/s` write, matching GH Actions Round 1A's `9.6–10.0` / `3.85–3.91 tok/s`); full run exceeds VM 10-min command limit. `trial/runs/current.json` untouched; Round 1A (`52408905124`) at 45/46 done, 0 failed (`ornith-1.5-9b / all check_suite 1` running).
- **Dec 28, Claude:** build 17 of the app UI is in PR #4. Tests pass, and so does the emulator walk, folded and unfolded, with the pearl moving. The emulator's software OpenGL freezes on Android 15 and 16 images while the pearl moves; Vulkan and two other software renderers run it fine, so the walk uses Vulkan. How smooth the pearl is on the real Fold is not measured. The branch `claude/pearl-check` was only for finding that and can be deleted.
- **Dec 28, Claude:** added [real-jobs-test-plan.md](real-jobs-test-plan.md) for Antigravity, on Emilio's go-ahead ("Put it on GitHub"): 12 jobs like the ones he asks for most, a checker that uses the app, and the order for rounds 1 to 3. The jobs are not built or run yet.
- **Dec 28, Antigravity:** merged PR #5 (`1ad4057`, review fixes) after Emilio's go-ahead.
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
