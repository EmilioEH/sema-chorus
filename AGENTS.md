# Working on Sema Chorus

Emilio builds this project with two AI agents: **Antigravity** and **Claude**. Neither can see the other's chats. This repo is the only thing both can see, so anything that matters has to be written here.

## Before you start

1. Pull the latest `main`.
2. Read [docs/HANDOFF.md](docs/HANDOFF.md). It says what is happening now, what is next and who has claimed what.
3. Check open pull requests and branches.

## Where the truth lives

| Topic | File |
|---|---|
| Overview | `README.md` |
| Current state and next steps | `docs/HANDOFF.md` |
| Architecture | `docs/sema-chorus-design-v2.md` |
| Layout, colors, voice, pacing | `docs/ui-research/README.md` |
| Measured phone results | `docs/fold8-test-results.md` |
| Model tests: jobs, checker and order | `docs/real-jobs-test-plan.md`, which adds to `docs/model-tests-plan.md` |
| Icon files | `assets/icon/` |
| Team against one agent | `trial/`, with reports on the `results` branch |

If two files disagree, go by the newer dated decision and fix the older file in the same change. If the dates don't settle it, ask Emilio.

## Sharing the work

- **Claim it first.** Add your piece to "Claimed" in the handoff file and push that before you start.
- **One piece, one branch, one pull request.** Name branches `antigravity/<topic>` or `claude/<topic>`. Small notes and handoff updates can go straight to `main`.
- **Leave the other agent's open branch alone.** Comment on its pull request instead.
- **Never force-push `main`.**
- **Write down decisions** in the file for that topic, with the date and who decided. Emilio's decisions outrank both agents.
- **Leave a handoff** when you stop, even halfway: what changed, what you tested, what you did not test, and what comes next.

## Rules

- This repo is public. No keys, private details, or links to private chats.
- Merging app work waits for Emilio's yes. He tests on his own Fold 8 first.
- Test versions of the app (pre-releases) may go out when all checks pass, through the workflow "Test version" only (Emilio's yes, December 31, 2026). A main release waits for his own word.
- The signing key is the Actions secret `SEMA_SIGNING_KEY`. Only `.github/workflows/release.yml` may use it. See "Signed builds" in `app/README.md`.
- Say what was measured on the real phone and what was only tried on an emulator.
- Explain things to Emilio in short, plain words.

## Tests

```
cd trial && python3 -m unittest tests.test_harness
```

GitHub Actions also checks the trial tasks and builds the speed test app. Changing `trial/runs/current.json` on `main` starts a long trial run, so do that only on purpose.
