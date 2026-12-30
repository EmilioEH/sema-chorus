# Small app scope interview

Clarify a new small app idea or vague change request in a few brief turns before planning, so the builder gets the user's real goal without guesswork.

## Code
- Cap pre-plan clarifying questions at 3 for a new app (0 if the user already gave a full description) and 1 for a vague change request.
- Stop asking immediately when the user types or taps `Just build it`.
- Pass the user's exact original message (`ask`) plus verbatim `asked` and `answers` lists straight to the planner without summarizing or rewriting them.
- Generate the short project name strictly from words the user used (falling back to a trimmed slice of their words if a draft name is invalid).

## Facts
- In the Step 3 talking test, Gemma 4 E2B reworded one request instead of copying it verbatim, so the app passes the user's exact words itself (`docs/HANDOFF.md`, 2026-12-28).
- Known early-scope catches flagged by the app include strangers on day one, sign-up walls, ads, hourly reminders, and posting everything publicly (`app/README.md`, 2026-12-30).
- Gemma 4 E4B (Unsloth's `UD-Q4_K_XL` file, 4.22 GB) is the app's talking model after scoring 0/30 wrong on status/unknowable facts (`trial/voice/results.md`, 2026-12-29).

## Judgment
- Ask concrete questions grounded in the last real time the user ran into the problem rather than abstract feature wish-lists.
- Surface one real practical catch (such as scope creep, sign-up friction, or offline limits) before proposing the first screen.
- Decide when a user message is just brainstorming an idea or venting, rather than an instruction to start building.
