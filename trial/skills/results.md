# Skills test results (Gemma 4 E4B)

**December 30, 2026.** Tested **Gemma 4 E4B** (Unsloth's `gemma-4-E4B-it-qat-UD-Q4_K_XL.gguf`, 4.22 GB, the app's talking model) on two jobs:
1. Picking the right skill page (or none) from 8 short Android and web app skills.
2. Turning a short mixed-order interview into a 3-part skill page (`## Code`, `## Facts`, `## Judgment`).

## Bottom line

- **Picking a skill works very well:**
  - Practice set (40 messages): **`v1` got 37/40 (92.5%)** with `0/8` false picks on `none`; **`v2` got 40/40 (100.0%)** with `0/8` false picks on `none`.
  - New untouched set (20 messages, locked `v2`, run once): **20/20 (100.0%)** with `0/4` false picks on `none`.
- **Sorting a mixed interview into 3 parts needs code help:**
  - All **6/6** pages had the exact three headings, dropped **0/37** items, and invented **0** fake sources, dates, rules, or facts.
  - Only **27/37 items (73.0%)** landed cleanly in the right part with proper source/date handling (`Code` 12/13, `Facts` 8/12, `Judgment` 7/12).
  - **0/3 unsourced claims** got flagged with `(needs source and date)` — Gemma dropped hedging words like *"I read somewhere"* and *"I also heard"*, and turned one unsourced claim (*"most users abandon search after 300 ms"*) into a hard rule under `## Judgment`.
  - All **6/6** generated pages ended with a stray `<turn|>` token.

## Model and settings

- **Model:** `unsloth/gemma-4-E4B-it-qat-GGUF` (`gemma-4-E4B-it-qat-UD-Q4_K_XL.gguf`, verified SHA256 `df0fd4ee07072c607c29a0a1cb4f98918426cca12f45a2776bdd6ee6d09a4de3`).
- **Engine:** `llama-server b13729` on this 4-core CPU VM, `--jinja --special`, 8K context, 4 threads, thinking off (`enable_thinking: false`).
- **Picking settings:** single-letter choice (`A`–`I`), `n_predict=1`, `temperature=0.0`, `n_probs=20`. Average time on this CPU VM was `13.2s` (`v1`, 405 tokens) to `16.4s` (`v2`, 505 tokens) per call because `llama.cpp b13729` re-evaluated the Gemma 4 prompt despite `cache_prompt: true` (`f_sim_best = 0.944`). On the Fold 8 AI chip this should be much faster.
- **Interview settings:** `n_predict=900`, `temperature=0.2`, `top_k=64`, `top_p=0.95`, `seed=1`. Average time was `41.7s` per interview on this CPU VM.

## The 8 example skills

Every skill in `trial/skills/skills/` has three short sections: **Code** (same answer every time), **Facts** (with source and date), and **Judgment** (what the model decides or writes).

| Skill | File | What it covers |
|---|---|---|
| `fold-screen-layout` | `skills/fold-screen-layout.md` | Cover vs unfolded layouts, tap targets, no horizontal overflow |
| `web-app-offline-preview` | `skills/web-app-offline-preview.md` | Offline HTML/CSS/JS mini-apps, locked WebView, `localStorage`, no external URLs |
| `android-build-check` | `skills/android-build-check.md` | Gradle compile/test loops, duplicate import cleanup, build reverts, memory caps |
| `github-branch-merge` | `skills/github-branch-merge.md` | `chorus/` branches, no force-push to `main`, green checks before merge, 422 clash |
| `privacy-and-secrets` | `skills/privacy-and-secrets.md` | Blocking PII, API keys, signing keys, and auth headers on redirects |
| `plain-ui-copy` | `skills/plain-ui-copy.md` | Short plain-language labels, empty states, and error text without jargon or emoji |
| `local-data-backup` | `skills/local-data-backup.md` | Atomic temp-file writes, upgrade-safe JSON defaults, undo/reopen, delete confirmations |
| `small-app-scope-interview` | `skills/small-app-scope-interview.md` | 1–3 pre-plan questions, early catches, `"Just build it"`, exact user words, short naming |

## Part 1: Picking the right skill

### Scores

| Run | Prompt | Split | Right skill | Wrong skill | Picked `none` on a real skill | Picked a skill on `none` | Avg tokens | Avg time (CPU) |
|---|---|---|---:|---:|---:|---:|---:|---:|
| `practice_v1` | `v1` | 40 practice | 37/40 (92.5%) | 2 | 1 | 0/8 | 404.6 | 13.18 s |
| `practice_v2` | `v2` | 40 practice | 40/40 (100.0%) | 0 | 0 | 0/8 | 505.6 | 16.34 s |
| **`holdout`** | **`v2` (locked, run once)** | **20 new** | **20/20 (100.0%)** | **0** | **0** | **0/4** | **505.3** | **16.46 s** |

*Transparency note:* An earlier partial `v1` draft run had put `User message:` *before* the skill list and timed out at 38/40 (`34/38`, with all 4 misses picking `none`: `p-fold-2`, `p-web-3`, `p-gh-4`, `p-priv-3`). Moving the static skill menu before `User message:` fixed 3 of those 4 misses on its own (`37/40` in `practice_v1`). Based solely on the 3 remaining `practice_v1` misses, we updated `skills.json` descriptions for 3 skills (`localStorage`, auth headers on redirects, `"Just build it"` / exact words) and wrote the general `v2` system prompt. All 40 practice messages stayed identical. Holdout messages were tightened to more natural wording *before* holdout was ever run, then `v2` was run on holdout **once**.

### Per-skill accuracy

| Expected skill | `practice_v1` | `practice_v2` | `holdout` (`v2`) |
|---|---:|---:|---:|
| `fold-screen-layout` | 4/4 | 4/4 | 2/2 |
| `web-app-offline-preview` | 3/4 | 4/4 | 2/2 |
| `android-build-check` | 4/4 | 4/4 | 2/2 |
| `github-branch-merge` | 4/4 | 4/4 | 2/2 |
| `privacy-and-secrets` | 3/4 | 4/4 | 2/2 |
| `plain-ui-copy` | 4/4 | 4/4 | 2/2 |
| `local-data-backup` | 4/4 | 4/4 | 2/2 |
| `small-app-scope-interview` | 3/4 | 4/4 | 2/2 |
| `none` | 8/8 | 8/8 | 4/4 |

### Every skill-picking miss

**`practice_v1` (3 misses):**

| ID | Message | Expected | Picked | Top probabilities | Why it missed |
|---|---|---|---|---|---|
| `p-web-4` | *"keep the packing list items in browser localStorage inside this phone app with no outside calls"* | `web-app-offline-preview` | `local-data-backup` | `local-data-backup` 0.879, `web-app-offline-preview` 0.104, `none` 0.005 | `localStorage` was inside `web-app-offline-preview.md`, but omitted from its short `skills.json` summary, so the model matched "keep items" to `local-data-backup`. Fixed once the summary mentioned `browser localStorage`. |
| `p-priv-3` | *"don't forward the authorization header when downloading the archive redirect"* | `privacy-and-secrets` | `none` | `none` 0.272, `privacy-and-secrets` 0.227, `fold-screen-layout` 0.169 | Auth-header redirect stripping was in `privacy-and-secrets.md`, but missing from its short summary. The model hedged toward `none`. Fixed once the summary mentioned `auth headers on redirects`. |
| `p-int-3` | *"I tapped just build it, stop asking questions and pass my exact original words to the planner"* | `small-app-scope-interview` | `android-build-check` | `android-build-check` 0.665, `none` 0.242, `small-app-scope-interview` 0.040 | The word `"build"` pulled it to `android-build-check`, because `"Just build it"` and passing exact words were not mentioned in the `small-app-scope-interview` summary. |

**`practice_v2`:** 0 misses. One close call worth noting: **`p-int-3`** (*"I tapped just build it, stop asking questions and pass my exact original words to the planner"*) was picked right at **0.574** vs `none` at **0.423**. Every other practice item and every holdout item scored `>= 0.85`.

**`holdout` (`v2`, run once):** 0 misses (20/20).

*(Limit: 20 holdout messages with 8 distinct skills is small — real conversations with 30+ overlapping skills will be harder, so treat 100% here as encouraging rather than a final ceiling.)*

## Part 2: Turning a short interview into a 3-part skill page

Six short interviews (37 tagged answers total, including **3 unsourced/undated claims**) were written with **natural questions** and **mixed, out-of-order answers** so the model had to sort each item itself rather than copying sections in order. Every generated file in `trial/skills/interview_outputs/` was read by hand and logged in [interview_audit.json](interview_audit.json).

### Scores

| Metric | Result |
|---|---|
| Pages with exact 3 headings (`Code`, `Facts`, `Judgment`) | **6/6 (100%)** |
| Pages ending with stray `<turn|>` token | **6/6** (formatting glitch, easy to strip in code) |
| Tagged items fully right (`ok`) | **27/37 (73.0%)** |
| Wrong section (`wrong_part`) | **8/37** (includes 1 duplicated across two sections and 1 unsourced claim) |
| Right section, missing `(needs source and date)` flag | **2/37** |
| Dropped items | **0/37** |
| Invented sources or dates | **0/37** |
| Extra/hallucinated rules or facts | **0** |
| Unsourced claims properly flagged | **0/3** |

By expected part:

| Expected part | Right (`ok`) | Missed |
|---|---:|---:|
| `Code` | **12/13 (92.3%)** | 1 (`ias-2` put in Judgment) |
| `Facts` | **8/12 (66.7%)** | 4 (all 3 unsourced claims unflagged, plus `csv-4` merged into Code) |
| `Judgment` | **7/12 (58.3%)** | 5 (`an-6`, `csv-6`, `ias-5`, `ias-6` in Code; `qsf-5` duplicated in Code and Judgment) |

### Every interview-sorting miss (10 total)

| Interview | Item ID | Expected | Actual | Exact model text | Why it missed |
|---|---|---|---|---|---|
| `offline-timer-app` | `ota-4` | `Facts` + flag | `Facts` (no flag) | *"Chrome pauses background timers after 5 minutes."* | Dropped the hedge *"I read somewhere"* and omitted `(needs source and date)`, making an unverified claim look proven. |
| `android-notifications` | `an-4` | `Facts` + flag | `Facts` (no flag) | *"Android 17 supports live updates on the lock screen."* | Dropped the hedge *"I also heard"* and omitted `(needs source and date)`. |
| `android-notifications` | `an-6` | `Judgment` | `Code` | *"Draft a short notification title under 40 characters."* | Put a writing task in `Code`, likely triggered by the number `40 characters` (length checking is code; drafting the title is judgment). |
| `export-share-csv` | `csv-4` | `Facts` | `Code` | *"Double internal quotes within quoted CSV fields (per RFC 4180, October 2005)."* | Kept the source and date, but folded the RFC 4180 fact into the `Code` bullet instead of listing it under `Facts`. |
| `export-share-csv` | `csv-6` | `Judgment` | `Code` | *"Use friendly column header names matching the user's wording."* | Put a naming preference in `Code`, likely because it appeared in the same sentence as the CSV quoting rule. |
| `quick-search-filter` | `qsf-4` | `Facts` + flag | `Judgment` (no flag) | *"Ensure search operations complete in under 300 ms to prevent user abandonment."* | Turned an unsourced claim (*"most users abandon search if it takes longer than 300 ms"*) into a hard rule under `Judgment` without flagging the missing source/date. |
| `quick-search-filter` | `qsf-5` | `Judgment` | `Code` + `Judgment` | `[Code]` *"Choose 2 or 3 fields..."* / `[Judgment]` *"Determine which 2 or 3 fields..."* | Duplicated the same answer into both sections instead of picking `Judgment` once. |
| `icon-and-splash` | `ias-2` | `Code` | `Judgment` | *"Check that launcher PNGs are exported at exact required sizes with no transparency on the background layer."* | Placed an exact, checkable PNG export rule inside `Judgment` instead of `Code`. |
| `icon-and-splash` | `ias-5` | `Judgment` | `Code` | *"Judge whether the icon reads clearly as a silhouette at small home-screen size."* | Put a bullet starting with *"Judge"* into `Code` — followed turn order from the mixed transcript rather than meaning. |
| `icon-and-splash` | `ias-6` | `Judgment` | `Code` | *"Decide whether to simplify fine details before shipping."* | Put a bullet starting with *"Decide"* into `Code` instead of `Judgment`. |

## What this means for Sema Chorus

1. **Short routing summaries matter a lot.** Every `v1` practice miss happened because a detail inside the skill page was missing from its 1-line summary in `skills.json`. Keep summaries aligned with the rules inside each skill, and put the static skill list *before* the user's message.
2. **Do not ask Gemma 4 E4B to sort a whole mixed interview in one pass.** It never dropped an item and never made up a source, which is great — **but** it misfiled 1 in 4 items (`Code` vs `Judgment` in particular) and dropped hedging on **all 3** unsourced facts.
3. **Use code around skill creation:**
   - Either interview **one section at a time** (ask for Code checks, then Facts with source/date, then Judgment) or classify each extracted bullet individually with a single-letter `choose` call.
   - Check every bullet under `## Facts` in code: if it has no source or date, append `(needs source and date)` automatically instead of trusting the model to flag it.
   - Strip stray `<turn|>` tokens in code (all 6 outputs had one).
