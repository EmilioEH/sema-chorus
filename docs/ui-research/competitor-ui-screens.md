# Competitive UI Screen Study: Proactive AI Agents

This gallery puts real mobile screens from **Claude Duet**, **Meta Muse**, **OpenAI Dots (ChatGPT Dots)**, and **Google Gemini Agent** side by side. Looking at the actual screens makes it easy to compare how each app handles navigation, background progress, approvals, and finished work before we sketch anything for **Sema Chorus**.

---

## 1. Claude Duet

![Claude Duet Morning Brief lock-screen notification](competitor-screens/claude-duet-2.png)

![Claude Duet Chat tab with inline Email approval card and Edit / Send buttons](competitor-screens/claude-duet-3.png)

![Claude Duet Tasks tab with circular status rings and floating bottom navigation pill](competitor-screens/claude-duet-4.png)

![Claude Duet task detail view showing visual slide deck previews and reply composer](competitor-screens/claude-duet-6.png)

**UI Forms & Patterns**
- **Navigation shell:** A calm floating bottom pill holds three main views (**Chat**, **Tasks**, and **Make** / compose) with a **separate circular computer button** beside it on the right. Inside a single task, the tab bar disappears and turns into a focused `+ Reply to task` bar with a microphone button.
- **Morning brief & entry point:** Starts outside the app as one single warm notification card summarizing what's ready instead of buzzing all morning.
- **Task list & background status:** Uses three color-coded circular progress rings you can read in half a second: a dotted blue spinner (**Working**), a solid green ring (**Ready for review**, popped out on an elevated card), and an amber ring (**Needs input**, showing a small thumbnail preview of the finished slides right inside the list).
- **Approval card:** An oversized white rounded card floats right inside chat with a structured preview (`To`, `Subject`, summary sections) and two equal pill buttons at the bottom: outlined **Edit** and solid black **Send**.
- **Top bar:** Minimal circular menu button on the left, centered emblem or page title, and initials (`KA`) / workspace shortcut on the right.
- **Visual tone:** Warm off-white cream paper, crisp card shadows, soft greens and terracotta accents. Feels calm, editorial, and grown-up rather than chatty or technical.

*Sources: [Claude Duet on Google Play](https://play.google.com/store/apps/details?id=com.anthropic.aibo&hl=en_US), [Claude Duet product page](https://claude.com/product/claude-duet).*

---

## 2. Meta Muse

![Meta Muse Checkout approval card with website preview, payment method, and Deny / Allow buttons](competitor-screens/meta-muse-2.png)

![Meta Muse live background task showing Booking reservation status pill and seat-map preview card](competitor-screens/meta-muse-3.png)

![Meta Muse Connectors screen with Available / Connected segmented switch](competitor-screens/meta-muse-4.png)

![Meta Muse Ideas feed listing proactive suggestions with icons and short explanations](competitor-screens/meta-muse-5.png)

**UI Forms & Patterns**
- **Navigation shell:** Looks like a familiar consumer messenger with **no bottom tab bar**—just a rounded `+ Message` composer with a mic button at the bottom, a simple two-line menu circle on the top left, and a call/gift pill on the top right.
- **Living header status:** The centered plush avatar wears a small pill label (`Muse`) that **changes directly into the current action** (for example, `Booking reservation...`) while working in the background. *(Tradeoff: in these screens the floating avatar overlaps chat bubbles scrolling underneath it.)*
- **Background work card:** Instead of scrolling raw text logs, Muse shows a simplified visual snapshot of what its browser is doing (like a clean movie seat grid) with a single **Open browser** button to peek in.
- **Approval card:** Very clear safety stop for sensitive actions—states the exact site and action at the top, shows a live page preview plus a `Review order` link, lists the card/total, and finishes with equal **Deny** (light gray) and **Allow** (solid bright blue) pill buttons.
- **Proactive Ideas feed & Connectors:** Separates "things I can help you with" into a clean vertical divider list with small 3D icons and first-person pitches (`"I can follow up on your airline refund"`), and uses a classic **Available / Connected** segmented tab switcher for connected apps.
- **Visual tone:** Airy white-and-blue consumer polish paired with a cute plush mascot. Very approachable for non-technical users, though a little playful/toy-like for serious building.

*Source: [Muse from Meta on Google Play](https://play.google.com/store/apps/details?id=com.facebook.aura&hl=en_US).*

---

## 3. OpenAI Dots (ChatGPT Dots)

![OpenAI Dots Activity View list and vertical Progress timeline for a delayed delivery](competitor-screens/openai-dots-activity.png)

![OpenAI Dots Plugins access menu, plain-English Behavior rules screen, and chat draft approval card](competitor-screens/openai-dots-privacy.png)

![Redesigned ChatGPT mobile app showing Home, Dot, and More tab bar with customizable tile grid](competitor-screens/openai-dots-mobile-redesign.jpg)

**UI Forms & Patterns**
- **Navigation shell:** Adds the agent right into ChatGPT's new **3-icon bottom bar** (**Home**, **Dot** mascot icon in the center, and **More** 4-dot grid). The **More** tab is a spacious 2-column card grid (`Space`, `Projects`, `Images`, `Scheduled`, `Codex`, `Plugins`, `Customize`, `Sites`), and long-pressing any tile pops up **Reorder** / **Pin to tab bar** so you choose what lives within thumb reach.
- **Activity View & Progress timeline:** One of the clearest background-tracking forms of the four apps. The list pairs a short bold title, two-line plain-English summary, small clock badge for active watches, and a soft rounded icon on the right. Tapping an item opens a summary sentence followed by a **vertical checkmark timeline** with plain timestamps (`Yesterday · 9:41 AM`).
- **Plain-English rules screen:** A dedicated **Behavior** card toggles between `ChatGPT` and your named Dot (`Iggy`), letting you type standing rules in normal sentences—like `"Always ask me before sending emails"`.
- **Approval pattern:** Shows a compact gray card inside chat (`Draft to Priya and Marcus`) with a single **Review draft** pill button and a reassuring line underneath: `"Nothing has been sent yet."` Users can also uninstall connected plugins quickly from a dark floating popover menu.
- **Visual tone:** Ultra-clean white surfaces mixed with playful pastel blob characters and colored bubbles (blue/pink). Feels lightweight and tidy, though it still shares space with a much larger super-app.

*Sources: [Bringing dots to more people in ChatGPT (OpenAI)](https://openai.com/index/bringing-dots-to-more-people-in-chatgpt/), [Redesigned ChatGPT app overview (Engadget)](https://www.engadget.com/2335533/how-to-access-redesigned-chatgpt-app/).*

---

## 4. Google Gemini Agent

![Google Gemini Agent dark welcome screen with glowing four-point spark and Let's get started button](competitor-screens/gemini-agent-1.jpg)

![Google Gemini Agent single continuous conversation introducing itself in short chat bubbles](competitor-screens/gemini-agent-2.jpg)

![Google Gemini Agent quote-to-reply composer referencing an earlier message in the continuous thread](competitor-screens/gemini-agent-reply.jpg)

![Google Gemini Agent long-press message menu with thumbs up/down reactions and Reply / Copy / Share actions](competitor-screens/gemini-agent-menu.jpg)

**UI Forms & Patterns**
- **Navigation shell:** Stripped to the absolute bone—**no bottom tab bar at all**. Just a two-line menu circle top left, a glowing spark emblem top center, a profile/`...` pill top right, and a floating `+ Ask Gemini` composer pill at the bottom (with mic and live-voice button).
- **Short text-message pacing:** Instead of giant wall-of-text paragraphs, the agent introduces itself and talks in **short, separate chat bubbles** (`Hi Marco`, then three quick bubbles) so it reads like texting an assistant rather than reading a document.
- **How it handles "one continuous thread":** Because everything stays in one long scroll, Gemini borrows two familiar messaging patterns to keep replies organized:
  - **Quote-to-reply:** An inline quoted banner (`↩ No major rainstorm... ✕`) attaches right inside the composer bar so you can follow up on an older topic cleanly.
  - **Long-press context menu:** Dims the chat behind it, pops thumbs up/down reactions above the bubble, and shows a compact action sheet (`Reply`, `Copy`, `Share`, `Select`, `Listen`, `Report`).
- **Visual tone:** Deep pure-black AMOLED canvas with soft charcoal bubbles, crisp white typography, and a single glowing multi-color spark as the focal point. Extremely calm and battery-friendly, though it hides task queues and ongoing background items instead of showing them side by side like Duet or Dots.

*Sources: [Meet the new Gemini agent (Google Blog)](https://blog.google/innovation-and-ai/products/gemini-app/new-gemini-agent/), [Gemini agent rollout hands-on (9to5Google)](https://9to5google.com/2026/12/16/gemini-agent-rollout/).*

---

## Side-by-Side UI Pattern Comparison

| Pattern | Claude Duet | Meta Muse | OpenAI Dots | Gemini Agent |
|---|---|---|---|---|
| **Navigation shell** | Floating 3-tab pill (**Chat / Tasks / Make**) + detached computer button | No tab bar (single messenger screen + side menu) | 3-icon bottom bar (**Home / Dot / More** customizable grid) | No tab bar (single thread + side menu) |
| **Home / main view** | Chat + morning brief card | Continuous chat with plush avatar header | Home chat + dedicated **Dot** hub | One pure-black continuous chat thread |
| **Background task status** | Color-coded circular rings (**Working / Ready / Needs input**) in Tasks list | Header pill changes to live action (`Booking reservation...`) + visual card | **Activity View** list + vertical checkmark **Progress** timeline | Stays quiet inside the thread (minimal visual queue) |
| **Approval & safety UI** | Large inline preview card with equal **Edit / Send** pill buttons | Full checkout preview card with total + equal **Deny / Allow** buttons | Compact **Review draft** card + plain-English **Behavior** rules box | Check-in promises inside chat before external actions |
| **Finished work shelf** | Dedicated **Make** tab + inline slide previews inside Tasks | File/PDF/DOCX preview cards inside chat | Tiles in **More** (`Projects`, `Images`, `Sites`) | Inline replies + quote-to-reply to find older items |
| **Visual tone** | Warm cream paper, calm editorial | Bright white + blue, cute 3D plush mascot | Clean white + pastel blob mascots | Pure black AMOLED + single glowing spark |

---

## What This Means for Sema Chorus on Your Fold 8

1. **Give Sema Chorus a calm 3-part frame—not a giant hidden thread.**
   On a phone where local models actually take minutes (or run overnight while charging), **Claude Duet's Task list with color-coded status rings** and **OpenAI Dots' vertical checkmark Progress timeline** are far easier to trust than Gemini's single endless scroll—you want to see at a glance what's *Running*, *Waiting for you*, and *Ready to try*.
2. **Use Claude's 4-strand icon the smart way.**
   Gemini proves how powerful one centered, glowing mark is without clutter, and Meta Muse proves how helpful a live status pill under that mark is (`Working...`). Sema's woven 4-strand icon can do both cleanly in the header—**without** overlapping scrolled messages the way Muse's large avatar does.
3. **Borrow the big, unmistakable Approval Card.**
   Both Claude Duet (**Edit / Send**) and Meta Muse (**Deny / Allow**) make the moment before an irreversible action impossible to miss: a plain-English summary card, a visual preview of what changed, and two equal pill buttons. Pairing that with **OpenAI Dots' plain-English Behavior rules** lets you decide what Sema can do alone vs. when it must pause before touching GitHub.
4. **Add a quiet "Results / Builds" shelf instead of burying finished apps.**
   Claude Duet's visual preview thumbnails inside Tasks and dedicated `Make` space beat digging back through chat history to find an APK or summary you asked for yesterday.
5. **Perfect natural split for your Fold 8's two screens.**
   - **Closed (narrow cover screen):** Behaves like **Claude Duet** or **Gemini**—one focused view at a time with a clean floating bottom bar.
   - **Open (wide unfolded screen):** Pairs the **Tasks / Activity timeline** on the left with the active **Chat, Approval Card, or Build preview** on the right—turning the best parts of Duet and Dots into a single glanceable desk.
