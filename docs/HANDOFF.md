# Handoff

Newest state first. Keep this short, and move finished detail into the topic files.

## Now (December 28, 2026)

- **Trial finished.** In the fair rematch, one agent beat the team on both 9B models: 53% against 43% on Qwen3.5-9B, and 55% against 43% on SmolSwarm-9B. No run got a job fully right. Seven small and medium jobs, two repeats each. Report: `2026-12-28-fair-chorus-9b-and-smolswarm` on the `results` branch.
- **Phone tests finished.** On the Fold 8, the AI chip with `GGML_HEXAGON_HOSTBUF=0` scored 11 of 11 with both the 4B and 9B models.
- **Icon and UI direction** are saved. No app code exists yet.

## Waiting on Emilio

Nothing right now. The model tests decide between one agent and the team.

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

- **Dec 28:** Emilio handed the model tests to Antigravity.
- **Dec 28, Claude:** added `AGENTS.md` and this file.
- **Dec 28:** saved UI research, locked decisions and mocks.
- **Dec 27 to 28:** fixed five fairness bugs in the team trial (pull request 1), ran the rematch, recorded the 4B and 9B phone tests, added the icon.
