# Handoff

Newest state first. Keep this short, and move finished detail into the topic files.

## Now (December 28, 2026)

- **Trial finished.** In the fair rematch, one agent beat the team on both 9B models: 53% against 43% on Qwen3.5-9B, and 55% against 43% on SmolSwarm-9B. No run got a job fully right. Seven small and medium jobs, two repeats each. Report: `2026-12-28-fair-chorus-9b-and-smolswarm` on the `results` branch.
- **Phone tests finished.** On the Fold 8, the AI chip with `GGML_HEXAGON_HOSTBUF=0` scored 11 of 11 with both the 4B and 9B models.
- **Icon and UI direction** are saved. No app code exists yet.

## Waiting on Emilio

- Given the trial result, is the first version built around one agent, or around the team?

## Next

1. Write the UI spec from the locked decisions.
2. Build the first test app with one full loop. Starts after Emilio's answer above.

## Claimed

| Piece | Who | Branch | Since |
|---|---|---|---|
| Nothing yet | | | |

## Files that need a fix

- `docs/sema-chorus-design-v2.md` still says the AI chip's answers are unproven. The later results in `docs/fold8-test-results.md` replace that.

## Log

- **Dec 28, Claude:** added `AGENTS.md` and this file.
- **Dec 28:** saved UI research, locked decisions and mocks.
- **Dec 27 to 28:** fixed five fairness bugs in the team trial (pull request 1), ran the rematch, recorded the 4B and 9B phone tests, added the icon.
