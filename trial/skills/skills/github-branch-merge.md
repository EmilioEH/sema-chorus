# GitHub branch and merge

Make repository changes safely on feature branches, verify CI checks pass, and keep `main` and existing user work protected at all times.

## Code
- Block direct pushes, force-pushes, or branch deletions against `main` or `master`; automated app changes write only to `chorus/` branches.
- Run `git fetch` and compare against the newest `main` SHA before creating or updating a pull request.
- Refuse to squash-merge a pull request unless its exact head commit matches the tested SHA and all CI checks are completed and green.
- Treat any `422` branch-update response as a conflict (`Clash`) and stop instead of overwriting concurrent edits.

## Facts
- This repository is public, and agents must never force-push `main` (`AGENTS.md`, 2026-12-28).
- The app's GitHub client enforces `chorus/` branch prefixes and merges only after checks pass and the user taps "Keep it" (`app/README.md`, 2026-12-30).
- GitHub does not let the app remove draft status later, so pull requests opened by the app default to non-draft (`app/src/main/java/com/emilioeh/semachorus/work/GitHubClient.kt`, checked 2026-12-30).

## Judgment
- Write a clear pull request title and short summary describing what changed, what was tested, and what was not tested.
- Decide whether a failed CI run looks like a real code regression or a flaky runner timeout worth inspecting before retrying.
- Summarize merge conflicts in plain language so the user knows whether to keep the latest `main` or ask for a fresh attempt.
