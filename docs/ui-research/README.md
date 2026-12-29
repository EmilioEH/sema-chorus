# Sema Chorus — UI/UX Research & Locked Decisions

**Status:** Competitive research, visual references, interactive mockups, and 23 exported PNG screens are saved here. Paused before writing a formal UI spec or building app code.

## Locked-In UX & UI Decisions (Dec 27–28, 2026)

> **Changed by Emilio on Dec 28, 2026, after he tried build 6 on his Fold.** These replace the matching parts of items 1 and 3 below.
> - **There is a bottom bar now:** a floating one with Sema, Inbox and Projects. Sema is the first page and holds the whole chat. Inbox has no text bar. The slide-out drawer and its `≡` button are gone. Unfolded, the left rail stays, with Sema on top.
> - **Sema is a pearl,** with idle moves and a thinking move. It is the only exception to "icon colors are only status".
> - Details: [app/README.md](../../app/README.md).

1. **Layout & Navigation (Refined Approach 1)**
   - **No bottom tab bar** and **no `Sema | Studio` split**.
   - **Left-hand Projects panel:** Pinned left rail when the Fold 8 is unfolded; slide-out drawer via top-left `≡` on the closed cover screen. Holds **Inbox** at the top (with pending count), the **Projects** list (geometric progress rings + live status), and **`+ New project`** (connect an existing GitHub repo or start from a plain-English idea).
   - **Home screen = Inbox:** Borderless list showing **Needs you** (decisions + reviews) and **Completed**, with a **Main Orchestrator text input bar** pinned at the bottom (`Give Sema a task or start a project…`).
   - **Unified Project View:** One view per project with a compact live Chorus visualization at the top, a single horizontal strip **`Active · Plan · Whiteboard · Tasks`** (all interactive), and a project-scoped command bar (`Direct <Project>…`).

2. **Reviews & Inputs**
   - Hybrid inputs: one-tap **`Approve / Deny`** or question-specific buttons alongside free-form text.
   - Context-aware review cards adapt to the work: a readable document for plans, visual POCs for art/UI, and a download/install button for app builds — always paired with specific agent guidance on what to look closely at.

3. **Visual Style & Color Rule**
   - **Vibe:** Linear Mobile + Nothing OS (quiet precision + tactile geometric signal graphics).
   - **Information clarity & actions:** Things 3 (borderless rows, breathing room, actions right beside the info).
   - **Color discipline:** Use standard neutral UI surfaces, borders, and text — do **not** tint app backgrounds Deep Forest `#1D221C`. Use Claude's icon colors strictly as meaningful information signals:
     - **Sage `#6B9074`** — Ready / Done
     - **Ochre `#E9A131`** — Decision needed
     - **Lilac `#A593BF`** — Working now
     - **Brick `#E05432`** — Flag / Warning

4. **Voice & Copy**
   - Sema's voice follows [How Sema talks](../how-sema-talks.md) (approved December 29, 2026; it replaces "zero humor"). In short: right before charming, a curious researcher during work, playful only when Emilio wanders off topic, bad news explained in plain words.
   - Still true: straight, nothing lost in prose, no therapist phrasing (`"Tell Sema anything"` was rejected).

5. **Running & Pacing**
   - Always run right away on battery or plugged in, pausing only on real Fold 8 heat/battery safety cutoffs.

## Files in This Folder

| File | What's inside |
| --- | --- |
| [competitor-ui-screens.md](competitor-ui-screens.md) | Real mobile screens & pattern notes from Claude Duet, Meta Muse, OpenAI Dots, and Google Gemini Agent (15 images in [competitor-screens/](competitor-screens/)) |
| [minimal-ui-references.md](minimal-ui-references.md) | Four minimalist UI reference directions: Things 3, Linear Mobile, Nothing OS, and minimalist phone (12 images in [minimal-ui-refs/](minimal-ui-refs/)) |
| [mocks/exported-mock-screens.md](mocks/exported-mock-screens.md) | All 23 exported 2× Retina PNG screens inline from both mocks ([mocks/exported-screens/](mocks/exported-screens/)) |
| [mocks/sema-chorus-refined-mock.html](mocks/sema-chorus-refined-mock.html) | Interactive clickable prototype of the refined layout (browser-tested on unfolded & closed cover views) |
| [mocks/sema-chorus-approach-mocks.html](mocks/sema-chorus-approach-mocks.html) | Interactive clickable comparison of Approaches 1, 2, and 3 |
| [mocks/sema-chorus-mock-screens.zip](mocks/sema-chorus-mock-screens.zip) | Downloadable archive containing all 23 exported PNG screens (`approach-mocks/` and `refined-mock/`) |
