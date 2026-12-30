# Plain UI copy

Write short, direct, plain-language interface text, button labels, empty states, and error messages for non-developer users.

## Code
- Flag banned jargon words in user-facing strings (for example: `token`, `webhook`, `stdout`, `JSON`, `NPE`, `stack trace`, `mutex`) unless the user explicitly asked for technical detail.
- Reject empty or whitespace-only labels, and enforce concise button text (1 to 4 words) where space is tight on the cover screen.
- Strip duplicate whitespace, emoji, and raw markup tags from generated reply text before rendering it on screen.
- Require every error banner to pair a plain statement of what went wrong with the single concrete action the user can take next.

## Facts
- Emilio prefers short, plain words without developer jargon when the app explains status or errors (`AGENTS.md`, 2026-12-28).
- The app keeps humor out of factual answers, and factual status replies come from saved app state rather than freeform model guessing (`app/README.md`, 2026-12-30).
- The interface uses quiet dividers, minimal chrome, and reserves the icon colors for meaningful status signals (`app/README.md`, 2026-12-30).

## Judgment
- Choose button labels that describe the exact outcome (for example, `Keep it` or `Delete the old one`) rather than vague labels like `Submit` or `OK`.
- Rewrite rough technical failures into one calm, honest sentence that neither blames the user nor hides what failed.
- Decide whether an empty screen needs a helpful prompt to start or can stay completely quiet.
