# Handoff

Newest state first. Keep this short, and move finished detail into the topic files.

## Now (December 28, 2026)

- **Trial finished.** In the fair rematch, one agent beat the team on both 9B models: 53% against 43% on Qwen3.5-9B, and 55% against 43% on SmolSwarm-9B. No run got a job fully right. Seven small and medium jobs, two repeats each. Report: `2026-12-28-fair-chorus-9b-and-smolswarm` on the `results` branch.
- **Phone tests finished.** On the Fold 8, the AI chip with `GGML_HEXAGON_HOSTBUF=0` scored 11 of 11 with both the 4B and 9B models.
- **Icon and UI direction** are saved. No app code exists yet.

## Waiting on Emilio

`sema-test-18.apk` is ready on PR #2 (`antigravity/model-tests`, [Actions run 52314860660](https://github.com/EmilioEH/sema-chorus/actions/runs/52314860660)). Install it on your Fold 8 and run Step 1: test the 5 new models one at a time with cool-down, plus coder + talking model pairs. PR #2 stays open until you test and say yes to merge.

## Next

1. Model tests, following [model-tests-plan.md](model-tests-plan.md) (Antigravity).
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

- **Dec 28, Antigravity:** opened PR #2 (`antigravity/model-tests`) with Step 1 speedtest app (`sema-test-18.apk`, engine `b13729` verified to include Hexagon PRs #30627 & #33347): adds Bonsai 2.5 27B Q2_0, Ornith 1.5 9B Q4_0, Gemma 4 12B Q4_0, LFM3 1.7B QAD Q4_0, and Gemma 4 E2B Q4_0 (+ Qwen3.5 9B/4B baselines), per-model chat templates, all-in-one model test, and `:talker` pair RAM co-residency test. Tested: HF checksums (7/7), `trial` unit tests (25/25), Android JVM unit tests + NDK build, and Pixel Fold emulator screens (`build` & `screens` green on run 52314860660). Not yet tested on the real Fold 8. No long trial runs started.
- **Dec 28:** Emilio handed the model tests to Antigravity.
- **Dec 28, Claude:** added `AGENTS.md` and this file.
- **Dec 28:** saved UI research, locked decisions and mocks.
- **Dec 27 to 28:** fixed five fairness bugs in the team trial (pull request 1), ran the rematch, recorded the 4B and 9B phone tests, added the icon.
