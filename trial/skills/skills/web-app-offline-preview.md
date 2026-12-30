# Web app offline preview

Build small single-phone web apps as self-contained HTML, CSS, and JavaScript files that work completely offline inside a locked preview WebView.

## Code
- Reject external `http://` or `https://` `<script>`, `<link>`, `@import`, image, or `fetch()` URLs inside generated app files.
- Open `index.html` in a headless browser and fail on console errors, uncaught page errors, or missing local files.
- Test button clicks and form submissions against the real DOM, asserting visible text updates rather than hidden elements.
- Store per-app data under the app's own `localStorage` keys with JSON parse fallback on corrupt or empty state.

## Facts
- Generated small apps live on the phone and open inside a locked in-app WebView that blocks other sites and other projects' storage (`app/README.md`, 2026-12-30).
- The app's automated web checker opens the page, presses its buttons, and checks its width with up to three fix rounds (`docs/HANDOFF.md`, 2026-12-30).
- Headless checks alone cannot judge whether a page looks attractive or matches what the user meant (`app/README.md`, 2026-12-30).

## Judgment
- Choose a simple single-page flow and clean visual layout that feels natural for a small offline phone utility.
- Write clear empty-state guidance and sensible default sample inputs so the user can try the app on first open.
- Decide which user actions belong on the main screen versus behind a quick toggle or reset button.
