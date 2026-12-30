# Theme Implementation Guidelines
This page outlines the required standards for handling dark and light themes across all screen builds.

## Code
- Automatically fail the check if any screen hardcodes pure white `#FFFFFF` or pure black `#000000` instead of reading from the theme palette.
- Ensure body text maintains at least a 4.5:1 contrast ratio against its card background in the automated check.

## Facts
- Sema Chorus supports Dark, Light, and Match phone modes, with Dark as the default (app/README.md, 2026-12-30).
- WCAG 2.1 SC 1.4.3 states that normal text needs a minimum 4.5:1 contrast ratio (2026-12-30).

## Judgment
- Use muted surface shades so cards feel calm without heavy borders.
- Decide which single status accent earns full color on each screen.<turn|>
