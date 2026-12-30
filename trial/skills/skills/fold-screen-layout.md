# Fold screen layout

Keep Android and web screens readable on both the narrow cover screen and the wide inner screen, with comfortable tap targets and no clipped controls.

## Code
- Run layout checks at both emulator sizes (`1248x1972` at `480 dpi` folded, `2448x1848` at `445 dpi` unfolded).
- Fail the check if horizontal scroll overflow occurs (`scrollWidth > clientWidth`) on a web screen at cover width.
- Verify interactive buttons and icons meet at least `48x48 dp` (Android) or `44x44 px` (web) touch targets.
- Keep current screen state and form drafts outside the fold-sensitive composable so folding does not reset inputs.

## Facts
- The emulator cover test size is `1248x1972` at `480 dpi` (`app/emulator.sh`, 2026-12-30).
- The emulator unfolded test size is `2448x1848` at `445 dpi` (`app/emulator.sh`, 2026-12-30).
- The target phone is a Samsung Galaxy Z Fold 8 (`SM-F971U1`) running Android 17 (`docs/fold8-test-results.md`, 2026-12-28).

## Judgment
- Decide whether a screen should show a single stacked column when folded and a list-plus-detail split when unfolded.
- Choose which secondary controls tuck into a menu or collapse into a pill on the cover screen so the main view stays uncluttered.
- Review cover and inner screenshots to judge spacing, readability, and whether the primary action is obvious on first glance.
