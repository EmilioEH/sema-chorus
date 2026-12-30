# Quick Search and Filter Implementation Guide
This page outlines the requirements for implementing effective and performant search and filtering functionality in small applications.

## Code
- Choose 2 or 3 fields (e.g., title, tag, or note text) to search within for a specific app.
- Match queries case-insensitively after trimming whitespace.
- Show every item again when the search box is cleared.
- Escape regex special characters when matching literal substrings.

## Facts
- Keyword recall in Sema runs fully locally without sending queries off the phone (from trial/tool_picking/results_summary.json dated 2026-12-29).

## Judgment
- Determine which 2 or 3 fields are worth searching for that specific app.
- Write a short helpful empty-results line when nothing matches.
- Ensure search operations complete in under 300 ms to prevent user abandonment.<turn|>
