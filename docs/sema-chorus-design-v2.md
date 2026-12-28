# Sema Chorus — Design Document

*Status: Corrected copy, waiting for the trial result. The original is unchanged in `sema-chorus-design.md`.*  
*Date: December 27, 2026, version 2*  
*Target Device: Samsung Galaxy Z Fold 8 (256 GB, 12 GB RAM, Android 17 / One UI 9)*  
*Package Name: `com.emilioeh.semachorus` (Preview: `com.emilioeh.semachorus.preview`)*  
*Repository: `EmilioEH/sema-chorus` (Public)*

---

## What changed in this copy

Your decisions are all the same. These are the corrections, and why:

1. **Screens.** The sizes in the first version (6.5" and 8.0") belong to the Fold 8 **Ultra**. Yours is 5.5" outside (1248 x 1972) and 7.6" inside (1848 x 2448). The battery size was right.
2. **The research on teams.** The first version said organized teams beat solo work on small models. For code, that isn't shown yet. The study tested the 9B model in teams and found it rarely did better than one agent. The good SmolSwarm results are from math only.
3. **What the study did find.** Clear file ownership and stop rules saved a third or more of the work at about the same quality. They didn't make the results better by themselves.
4. **The AI chip.** The first version never mentioned your phone's AI chip. It reads code far faster than the processor. **Measured on your Fold on December 27:** an ordinary app can use it, and it reads 400 lines of code in about 1 second. But its one check answer was wrong, so it is *not* the plan yet. A second test finds out why.
5. **"In parallel".** There is now a plain section on what one phone can really do at the same time (section 7G). On your Fold, four agents at once wrote 1.9 times as much as one, so each ran at about half speed.
6. **A test comes first.** A trial (team against one agent) and a phone speed test now come before Phase A. If the team doesn't help, we change the plan before building the app around it.
7. **SmolSwarm without thinking.** That model was trained with thinking turned off, so the app must keep it off for that model.
8. **The quick judge.** The paper behind it says it works well for large models. The 4B model is weaker at it, so the trial also records what the judge picks.
9. **The signing key.** Claude can't put a key into GitHub Secrets from here, so that one step needs you when the real app gets built.

---

## 1. Plain-English Overview (for Emilio)

**Sema Chorus** is a normal Android app built specifically for your Galaxy Z Fold 8. You install it the same way you install `Cudo` and `Voice Notes`, connect your GitHub account once, and download a free AI model inside the app.

**Sema** (from the Greek word for *signal*) is the free AI engine running on your phone. **Sema Chorus** is what happens when one signal isn't enough: rather than forcing a single assistant to juggle every step in one messy line, Chorus brings together a coordinated group of specialized agents around one shared **Team Whiteboard** and workspace. Your phone holds one AI brain in memory at a time. So the specialists share that one brain and take quick turns, wearing different hats (section 7G says when they can work at the same moment). That keeps your Fold 8 inside its 12 GB of memory:

- **Architect / Planner** splits a big request into bite-sized, ordered milestones (each owning its own small set of files) so nobody tries to hold the whole app in their head at once.
- **Idea Makers (on tricky steps)** sketch two competing plans or fixes on the whiteboard instead of jumping at the first guess.
- **Instant Jev-Style Judge** uses the already-loaded phone AI in fast multiple-choice mode — no long essays, no extra memory, no cloud cost — to pick the stronger idea, spot the right files quickly, and referee whether a milestone is truly done or stuck.
- **Milestone Builder** works on one milestone at a time inside its claimed files.
- **Tester & Final Reviewer** verify each milestone with real automated tests (or an on-phone web browser check), bank a clean checkpoint before moving on, and review the combined result at the end.

You can use Sema Chorus **both** to build big multi-step features and upgrades in your existing apps (`Cudo`, `Voice Notes`, `Timer`, `Beat Pad`, etc.) overnight while charging **and** to start **brand-new small web apps** from scratch with a live interactive preview right on your phone before anything is published to GitHub.

When a task finishes, your phone notifies you with a plain-English summary, milestone checklist, previews (screenshots, a live interactive preview for web apps, or a **separate side-by-side "Preview" copy** of an Android app installed next to your real app so your real data is never touched), and simple buttons: **Approve & Save to Main** (or **Approve & Publish to GitHub** for a brand-new web app), **Ask for Changes**, or **Discard**. Nothing ever changes any live app until you tap Approve.

---

## 2. Intent and the Why

- **Name & concept (decided by Emilio):** **Sema** (Greek for *signal*) refers to the on-device AI itself. **Sema Chorus** is what happens when one signal isn't enough — coordinating specialized agents (taking rapid turns on-device) so small open-weight models achieve substantially harder engineering work together.
- **Who it serves:** Emilio, who actively builds and maintains Android apps (`cudo`, `voice-notes`, `timer`, `muzac-houz`), static web PWAs (`beat-pad`, `draw-pad`, `loop-pad`, `flappy-pad`, `snake-pad`, etc.), and a TypeScript monorepo (`emilioharrison-com`) through AI coding agents rather than hand-coding.
- **Why build it:** Emilio repeatedly hits usage limits on Antigravity and Claude Duet. While smaller open-weight models cannot match frontier models in a single shot, Emilio wants to trade one-shot brilliance for longer, structured **multi-agent swarm collaboration** running locally on his Galaxy Z Fold 8 with zero AI usage limits or per-token API costs.
- **Research grounding (Dec 2026):**
  - **Teams of small models do better at math, after training for it:** Hugging Face's **`SmolSwarm-9B`** (Dec 2026, fine-tuned from `Qwen3.5-9B`) scored 76.0% as a team of four on AoPS-400, against 65.0% for one agent with the same number of tokens (SmallMath-600: 85.2% against 80.3%). The normal 9B model gained much less from a team: 67.7% against 65.5%. These teams had no leader, thinking was turned off, and nothing was tested on code.
  - **Teams of small models on code: not shown to help yet.** *Decentralized Agent Swarms* (`arXiv:2612.31265`, Dec 2026) tested `Qwen3.5-9B` on code against one agent. NL2RepoBench: 2.0 points worse with one worker in the team setup, 0.2 better with eight. Terminal-Bench Lite: 16.1 points worse with one, still 4.6 worse with eight. Doc2RepoBench: up to 8.3 points better, mostly because more runs handed in their work at all. A larger model (27B) did gain from teams.
  - **What helped in that study:** a shared workspace (up to twice the score, for one frontier model), clear ownership and stop rules (a third or more fewer tokens at a similar score), and, for the 9B model, advice on *how to talk to each other* written by a stronger model (44.7 to 71.8 on part of Terminal-Bench Lite).
  - **Why the question is still open:** those teams all worked at once with no leader. Sema Chorus has an architect, one builder at a time and hard file ownership. Nobody has tested that shape with a model this small. The trial in Phase 0 does.
  - **On-device quick judging:** *Releasing the Inner Jev* (`arXiv:2610.17205`, Oct 2026) showed that open models can pick between lettered options in one pass, with no extra training. The large models (27B and 31B) came close to Jev that way. `Qwen3.5-4B` was tested too and is clearly behind them, so its verdicts should be treated as a hint until they are checked on real tasks.
- **Network boundary (decided by Emilio):** *Only the AI model inference* must run 100% locally on the Fold 8. Internet access is explicitly permitted and expected for the surrounding pipeline (GitHub repository sync, GitHub Actions builds/tests, pull requests, APK releases, and downloading model files from Hugging Face).

---

## 3. Goals, Non-Goals, and Anti-Goals

### Goals
1. **100% on-device LLM inference:** Embedded `llama.cpp` runs local open-weight models directly on the Fold 8 with unlimited usage and zero AI API cost.
2. **Structured Turn-Taking Chorus (Swarm):** One shared workspace, an append-only **Team Whiteboard (`swarm_board_posts`)**, Architect milestone decomposition (**2–8 owned milestones** for big features; **1 milestone** for quick requests), hard file-ownership enforcement per milestone, and **Best-of-2 candidate proposals** on tricky architecture steps or stubborn errors.
3. **Built-In On-Device Jev-Style Decision Engine:** Fast single-pass calibrated multiple-choice scoring (`llama_get_logits_ith`) on the already-loaded local model — zero extra RAM, zero cloud cost — powering fast file triage, Idea A vs. B judging, and stop-early/stuck refereeing.
4. **New Small Web App Creation (`+ New App`):** Build self-contained static web PWAs locally in a fresh workspace, verify with hidden `WebView` smoke tests + live interactive preview, and publish to GitHub only when Emilio approves.
5. **True Overnight Runs:** Per-milestone verification checkpoints and multi-hour plugged-in execution (up to **4 hours / 8 milestones** overnight while charging) that survive process death, thermal pauses, and phone restarts.
6. **Non-developer-first UX & Fold 8 layouts:** Single-pane cover screen + two-pane 7.6" unfolded workspace featuring a live **Team Whiteboard** tab, human steering notes, plain-English change summaries, visual previews (Roborazzi screenshots, interactive web `WebView` preview, and one-tap side-by-side Preview APKs with separate package IDs), and **Approve / Ask for Changes / Discard** controls (raw code diff behind an optional collapsed toggle).
7. **Hard security boundaries:** GitHub and optional Hugging Face tokens sealed in Android Keystore (AES-256-GCM), injected solely in the Kotlin HTTP layer, scrubbed from logs/errors, and never placed in LLM prompts. Autonomous writes or merges to `main` are impossible in code.

### Non-Goals (v1)
- No **official TypeSafe Jev cloud API** in v1 (cloud-only paid API; would bend Emilio's 100% local zero-cost inference rule — built-in on-device Jev mode covers v1).
- No **brand-new greenfield native Android app scaffolding** from scratch in v1 (creating Gradle/NDK/signing pipelines from nothing); `+ New App` creates self-contained static web PWAs, while Android work targets existing Android repos.
- No proactive scheduled repository monitoring, autonomous task invention, or daily morning briefs (Emilio explicitly chose **Task queue** for v1).
- No consumer-assistant features from the original Gemini research pack (email, calendar, notification triage, SMS, or UI automation of other apps).
- No Termux dependency and no on-device `gradle`, `node`, `python`, or shell execution.
- No cloud LLM fallback or paid inference APIs; no Google Play Store distribution (single-user personal signed APK).

### Anti-Goals (Failure even if technically working)
- Artificially restricting the agent to tiny single-pass bug fixes instead of letting organized multi-milestone runs tackle real features.
- Unstructured agent chatter where workers collide on files, overwrite each other's edits, or spin indefinitely without stopping rules.
- Requiring command-line setup, Termux management, or developer fluency to install, authenticate, review, or approve changes.
- Overheating the Fold 8, draining battery unplugged, or unexpectedly burning through private-repo GitHub Actions minutes during overnight runs.
- Silently merging broken or unreviewed code to `main`, editing `.github/**` or Gradle wrapper scripts autonomously, or leaking API tokens into board posts, logs, PR text, or model context.

---

## 4. Verified Hardware & Platform Constraints

- **Target hardware:** Samsung Galaxy Z Fold 8 — 256 GB UFS 4.0 storage, **12 GB RAM** (1 TB tier has 16 GB; design must fit 12 GB), Qualcomm **Snapdragon 8 Elite Gen 5** (Oryon CPU + **Adreno 840** GPU), **Android 17 / One UI 9**, 5.5" cover screen (1248×1972) and 7.6" inner foldable display (1848×2448, 4:3), 4,800 mAh battery. *(Samsung's own specifications for the Galaxy Z Fold8. The 6.5"/8.0" sizes belong to the Fold8 Ultra.)*
- **Single-model RAM residency & curated catalog:** Load strictly **one** LLM at a time.
  1. **`Qwen3.5-4B` (`Q4_K_M`, ~2.7–2.9 GB, Apache 2.0) — Recommended Default.** Hybrid 3:1 Gated DeltaNet + Gated Attention keeps KV-cache memory ~4× smaller than pure Transformers (~3.5–4.5 GB RSS at 16K context).
  2. **`Qwen3.5-9B` (`Q4_K_M`, ~5.6 GB, Apache 2.0) — Deep Coding (Charging).** 8K–16K context with `ActivityManager.MemoryInfo` preflight free-RAM check; automatically notifies and falls back to `Qwen3.5-4B` if RAM is tight.
  3. **`SmolSwarm-9B` (`Q4_K_M` or `Q5_K_S`, ~5.6–6.2 GB, fine-tuned from `Qwen3.5-9B` by Hugging Face Swarms, Dec 2026) — Experimental Swarm Specialist (Charging).** Self-distilled specifically to collaborate on a shared message board. Clearly labeled in the UI as *"Experimental — trained on math swarms; available to test for coding teamwork"*, sharing the same 12 GB RAM preflight check and fallback.
  4. **Local `.gguf` import** via Android Storage Access Framework (SAF).
  - *For the AI chip:* a `Q4_0` file of the same models (4B: 2.58 GB, 9B: 5.38 GB). `Q4_K_M` also runs there. The speed test compares them.
  - *SmolSwarm-9B runs with thinking off in every role*, because that is how it was trained and measured.
  - *Why no `Q2`/`Q3` quants:* Tool-calling and calibrated decision reliability degrade sharply below `Q4_K_M`.
- **The three chips that can run the model** *(new; measured on Emilio's Fold 8 on December 27, 2026)*. Speeds are tokens a second (one token is about three quarters of a word), with `Qwen3.5-4B-Q4_0` and llama.cpp `b13729`:
  | Chip | Reading, 4,096 tokens | Writing, short text / after 4,096 tokens | Memory used | Was its answer right? |
  | :--- | :--- | :--- | :--- | :--- |
  | **AI chip** (Hexagon) | 3,707 | 22.5 / 20.9 | 4.5 GB | **No.** One question, one try |
  | **Graphics chip** (Adreno 840, OpenCL) | 369 | 19.7 / 15.2 | 3.9 GB | Not shown by the first test |
  | **Processor** (Oryon) | 76 | 19.8 / 10.4 | 2.7 GB | Not shown by the first test |
  - The AI chip read 512 tokens at 3,864 and 16,384 tokens at 2,519 a second. The phone got warm, and the battery went from 27 to 32 °C. How speed holds up over ten minutes of steady work wasn't recorded.
  - What it means: agents mostly read. An agent that reads 12,000 tokens and writes 500 needs about 4 seconds to read and 24 to write on the AI chip. On the graphics chip the reading takes over half a minute, and on the processor over two and a half minutes.
  - **Don't plan around the AI chip until its answers are proven.** Speed is worth nothing if the text is wrong. Others report the same fault with this model family on a Galaxy S26 Ultra, which has the same chip (llama.cpp issue 32994): the engine shares memory with the chip, and part of the text gets lost. Turning that off (`GGML_HEXAGON_HOSTBUF=0`) fixed it there and cost about 5% speed. The answer test checks that on this Fold. The graphics chip is the fallback, once its answers are checked too.
  - What a normal app needs: two lines in the manifest (`uses-native-library` for `libcdsprpc.so` and `libOpenCL.so`), the engine files unpacked at install, and `ADSP_LIBRARY_PATH` set before the engine loads. No root and no signing by Qualcomm.
  - Risks: this part of llama.cpp is marked experimental. On some older chips it gave wrong text or hung forever. So the engine runs in its own process that can be stopped and restarted, and a known question is asked first to see if the answer is right. If not, the app falls back to another chip.
  - Not settled: whether Qualcomm's SDK terms cover the small file that runs on the chip. llama.cpp ships it under its own MIT license. To check before a public release of the app.
- **No Android Virtualization Framework (AVF) Linux Terminal:** Confirmed disabled by Samsung/Qualcomm firmware on Snapdragon Galaxy Z Fold 8 (`non-protected VMs` unavailable).
- **Multi-hour overnight background & thermal governance (Android 17 / One UI 9):**
  - Active runs execute inside a Foreground Service with a persistent notification and partial `WakeLock` held only during active generation/sync.
  - **Android 17 `dataSync` timeout handling:** Android limits `dataSync` foreground services to 6 hours in a rolling 24-hour window (firing `Service.onTimeout()`). Before timeout hits (or inside `onTimeout()`), checkpoint the current milestone state cleanly to Room SQLite, release resources safely, and notify/schedule continuation cleanly — OR use `specialUse` with valid user-initiated local compute justification *(builder verifies best Play-free Android 17 behavior on One UI 9)*.
  - **Thermal monitor:** `PowerManager.getCurrentThermalStatus()` pauses inference at `THERMAL_STATUS_SEVERE` (or higher), unloads model if sustained, and auto-resumes once cooled to `THERMAL_STATUS_MODERATE` or below after a brief cooldown.
  - **Battery & overnight mode:** Unplugged runs pause after **45 minutes** active inference or below **20% battery** (prompting *"Plug in to continue remaining milestones"* with all completed milestone checkpoints saved). Optional **"Run only while charging & on Wi-Fi"** toggle for overnight queues.
- **GitHub Actions CI budget (milestone-aware):**
  - **Public repos** (`cudo`, `voice-notes`, `beat-pad`, `draw-pad`, `snake-pad`, `emilioharrison-com`, `sema-chorus`, etc.): unlimited free Actions minutes → verify **every milestone** via Actions by default.
  - **Private repos** (`timer`, `muzac-houz`, `thinker`): share GitHub Free's 2,000 min/month pool → default to **batched CI verification** *(our call)*: run deterministic local syntax/bracket checks + Jev referee between intermediate milestones, and run GitHub Actions CI at **midpoint + final milestone** (max **4 CI pushes/task** default, configurable to per-milestone in Settings) so an overnight 6–8 milestone swarm never drains monthly quota unexpectedly.

---

## 5. Approaches Considered & Picked

### Research-pack candidates ruled out
- **`alexeyw/knotwork`:** Actively maintained (Apache-2.0, v0.15), *but* explicitly does not write/run code and lacks GGUF/`llama.cpp` and OAuth.
- **`Exorust/opencyclone`:** Early prototype relying on hidden virtual display + Accessibility + Shizuku wireless debugging; breaks on reboot and Android 17 / One UI 9 restrictions.
- **Android 17 Linux Terminal (AVF):** Unavailable on Snapdragon Galaxy Z Fold 8.
- **JGit on Android:** Avoided due to Android 17/POSIX friction and heavy pack-history cloning (e.g., `voice-notes` is ~312 MB including history).
- **Unstructured peer-to-peer swarm:** Ruled out by Dec 2026 coding-swarm research (`arXiv:2612.31265`) showing small 9B models hurt performance when racing in free-form parallel workspaces.

### Three build approaches evaluated
| Approach | Summary | Trade-Offs | Outcome |
| :--- | :--- | :--- | :--- |
| **1. Standalone Native Fold 8 App** | Kotlin + Jetpack Compose APK with embedded `llama.cpp` JNI (following `voice-notes` and `cudo`), built-in Jev logit scoring, GitHub REST/Git Data API, Room Swarm Board + milestone log, Foreground Service, Fold split-screen UI, in-app PWA `WebView` preview. | Best everyday phone UX, zero Termux babysitting, strongest Keystore token isolation, native approval notifications, one-tap side-by-side Preview APK installs. Trade-off: compiled builds/tests run online on GitHub Actions (1–3 min round-trip), and higher upfront Kotlin/JNI engineering. | **Picked by Emilio** |
| **2. Termux Local Daemon + Web UI** | F-Droid Termux running `llama-server`, Python/TS agent daemon, `git`, `gh`, `node`, controlled via a browser UI. | Faster prototyping and instant local CLI tests for JS/Python repos. Trade-off: high setup/maintenance friction for a non-developer, One UI 9 background kills and reboot breakage, weaker secret isolation, clunky APK diff/install UX. | Rejected |
| **3. Native Compose UI + Termux Engine** | Native Fold UI talking over localhost to Termux for inference and shell tools. | Native UI plus local shell tools. Trade-off: two separate apps/runtimes to install and keep alive; if One UI kills Termux, the app stalls. | Rejected |

---

## 6. User Experience & Screens (What Emilio Sees)

### A. Zero-CLI Onboarding
1. **Connect GitHub *(our call)*:** Guided Fine-Grained Personal Access Token flow. One tap opens GitHub's token page alongside a 3-step visual checklist specifying minimum permissions:
   - *Repository access:* "Only select repositories" (Emilio chooses which repos Sema Chorus may touch) or "All repositories"
   - *Permissions:* `Contents` (Read & write), `Pull requests` (Read & write), `Actions` (Read & write), `Issues` (Read, optional), `Metadata` (Read — auto-selected). *(Optional for auto-creating repos on `+ New App`: `Administration` Read & write; without it, Sema Chorus still works via a 1-tap guided empty-repo link.)*
   - Sealed immediately in Android Keystore (`AES-256-GCM`), verified via `GET /user` + repo listing, with calm expiry reminders. Wrapped behind `GitHubAuthProvider` for future OAuth Device Flow support.
2. **Download Local AI Model:** Curated catalog with three launch entries:
   - **`Qwen3.5-4B` (Q4_K_M, ~2.8 GB) — Recommended default**
   - **`Qwen3.5-9B` (Q4_K_M, ~5.6 GB) — Deep Coding (best while charging)**
   - **`SmolSwarm-9B` (Q4_K_M / Q5_K_S, ~5.6–6.2 GB) — Experimental Swarm Specialist (trained on math swarms; charging)**
   - Includes free-storage check, resumable Foreground Service download with pause/retry, SHA-256 checksum verification (deleting corrupted files), `"Use Local Model File"` SAF `.gguf` importer, and optional Keystore-sealed Hugging Face token.
3. **Pick Favorite Repos:** Lists accessible GitHub repos sorted by most recently updated, badging repo type (`Android App`, `Web App`, `Other`), automated-test status, and side-by-side Preview readiness.

### B. Fold-Responsive Workspace
- **Cover screen (folded, `< 600dp`):** Single-pane navigation between **Queue** and **Settings & Models**; tapping a task opens full-screen **Task Detail** with **Progress**, **Team Whiteboard**, and **Approval** views.
- **Inner screen (unfolded 7.6", `>= 600dp`):** Two-pane master-detail split:
  - **Left pane (~38%):** Repo filter chips + **Task Queue** grouped into *Needs Your Attention* (`NEEDS_REVIEW`, `NEEDS_INPUT`), *Running*, *Queued* (badging any task waiting for an earlier task on the same repo), and *Done / Handed Off / Discarded* + two clear action buttons: **`+ New Task`** and **`+ New App`**.
  - **Right pane (~62%):** Selected task header (repo/app name, status badge, elapsed time, milestone counter e.g. `3/5`, CI rounds, active model) + tabbed body:
    - **Progress tab:** Visual milestone checklist (*M1 ✓ → M2 ✓ → M3 Editing… → M4 → M5*), plain-English live activity feed, steering bar (**"Send guidance"**), and the **Approval Card** when finished.
    - **Team Whiteboard tab:** Live view of the Chorus specialists' short, plain-English posts tagged by role badge (*Architect*, *Idea A*, *Idea B*, *Jev Judge* with confidence meter bar, *Builder*, *Tester*, *Reviewer*, *You*), plus a quick **"Post note to team"** input so Emilio can steer the team anytime.
- **`+ New Task` sheet:** Choose a repo, pick **Task Mode** (`Auto` default — Architect picks 1-milestone vs. 2–8 milestone Chorus run; `Quick` — 1 milestone; `Chorus (Overnight)` — multi-milestone + Best-of-2 judging), pick model profile (`Default 4B` / `Deep 9B` / `SmolSwarm-9B` if downloaded), and enter a plain-English request *or* pick an open GitHub Issue.
- **`+ New App` sheet:** App name + plain-English description of a brand-new small static web PWA (optional theme/style note). Builds strictly locally inside a fresh workspace — **no GitHub repo is created until Emilio approves**, avoiding cluttered abandoned repos.

### C. Approval Card (Non-Developer First)
Shown when a task reaches `NEEDS_REVIEW`:
- **Plain-English Summary & Milestone Checklist:** 2–4 sentence overview + completed milestones list (e.g., *"5 of 5 milestones completed & verified"*) + friendly count/list of files updated.
- **Status Badge:**
  - *Green — All Checks Passed* (CI green or web smoke test clean)
  - *Amber — Passed with Notes / No Automated Tests* (Path C repo or minor reviewer caveats)
  - *Red — Needs Help* (`NEEDS_INPUT` with plain-English explanation and last error/blocker)
- **Repo-Aware Preview / Test Controls:**
  - **Android repos with Roborazzi screenshots (`cudo`, `voice-notes`, etc.):** Inline PNG screenshots from the passing `check.yml` `screenshots` artifact (tap to zoom full screen).
  - **Android repos with side-by-side Preview builds (*decided by Emilio*):** Target Android apps (`cudo`, `voice-notes`, `timer`, `muzac-houz`, and `sema-chorus` itself) receive a minimal one-time `preview` build type (`applicationIdSuffix = ".preview"`, app name suffix `" Preview"`, **reusing each repo's existing release signing keystore** *(our call)* so previews update cleanly over prior previews without wiping preview data and preserve checks like `cudo`'s `CN=Cudo` cert check) plus a `workflow_dispatch` preview mode in `build.yml` (or dedicated `preview.yml`). For `voice-notes`, the preview variant also disables/renames colliding secondary entrypoints (widget, Quick Settings tile, `QuickRecord` launcher alias) *(our call)*. **`Build & Install Test App`** triggers the preview build on `chorus/...`, downloads the `.preview` APK, and opens Android's installer (`FileProvider` + `REQUEST_INSTALL_PACKAGES`) side-by-side next to the live app — never touching live data. If a repo hasn't been opted in yet, Sema Chorus detects that and displays a clear warning instead of silently overwriting the live app. **`Discard`** also deletes any GitHub pre-release/tag created for that task branch.
  - **Static web PWAs & `+ New App` (`beat-pad`, `draw-pad`, `loop-pad`, `flappy-pad`, new local web apps):** **`Try Live Preview`** opens an in-app `WebView` serving the task's edited local workspace via `WebViewAssetLoader` (detecting root `index.html` *or* `wrangler.jsonc` `assets.directory`, e.g., `./public`). Repos requiring a build step with no static entrypoint (e.g., `emilioharrison-com`) skip live preview in v1.
  - **Optional collapsed toggle:** **`View Code Changes`** renders the colored unified diff.
- **Decision Actions:**
  - **For existing repos — `Approve & Save to Main`:** Disabled unless the latest commit passed verification (or is a Path C repo with no automated suite). Ensures a PR exists from `chorus/<shortId>-<slug>` → default branch, checks strictly that `defaultBranchHeadSha == baseCommitSha` *(our call)*, performs a **squash merge** *(our call)* via GitHub API, and deletes the temporary `chorus/...` branch. If `main` moved while the task ran, offers **`Re-run on Latest Version`**, which deterministically replays the saved diff onto latest `main` first (zero LLM calls if clean) and re-verifies, invoking Stage 2 only on conflicts or test failures.
  - **For `+ New App` — `Approve & Publish to GitHub`:** Checks whether the GitHub token allows creating repos (`POST /user/repos`); if allowed, creates the new repo (letting Emilio choose Public or Private, defaulting to Private) and pushes the full verified PWA as the initial commit via Git Data API (with optional Cloudflare-ready `index.html`/PWA files). If the token lacks repo-creation permission, opens a guided 1-tap browser flow to create an empty repo on GitHub and lets Emilio pick it to push to *(our call — avoids forcing broad account-admin permissions on the default token)*.
  - **`Ask for Changes`:** Appends plain-English feedback as a `HUMAN_NOTE` on the Team Whiteboard and re-queues from Stage 2 on the same workspace/branch.
  - **`Discard`:** Confirms once, deletes remote `chorus/...` branch + any test pre-release/tag created for that branch, removes local workspace files, and marks `DISCARDED`.

### D. Notifications
- **Ongoing low-priority notification:** repo/app name, current milestone & role (e.g., `M3/5 · Builder` or `M2/5 · Jev Judge`), elapsed time, plus **Pause** and **Stop**.
- **High-priority alerts:** `Ready for Review` (`NEEDS_REVIEW`), `Needs Your Input` (`NEEDS_INPUT`), and `Paused (Thermal / Battery / Unplugged Limit / Waiting for Wi-Fi or Charger)`.

---

## 7. System Architecture & Technical Design

```mermaid
flowchart TD
    UI["Compose UI (Queue, Team Whiteboard, Progress, Previews)"] --> Orchestrator["Sema Chorus Orchestrator (Foreground Service)"]
    Orchestrator --> DB[("Room SQLite: tasks, task_milestones, swarm_board_posts, task_events")]
    Orchestrator --> LLM["Sema LlamaEngine JNI (llama.cpp: Generate + Jev scoreOptions)"]
    Orchestrator --> Workspace["Single Shared Workspace (work/ & base/ copy-on-write)"]
    Orchestrator --> Preview["WebView Smoke Test & Live Preview"]
    Orchestrator --> GitHub["GitHubClient (OkHttp + Keystore Token Interceptor)"]
    Keystore["Android Keystore (AES-256-GCM Vault)"] --> GitHub
    GitHub --> GHAPI["GitHub REST, Tarball, Git Data & Actions APIs"]
```

### A. Repository Snapshot & Sync *(Our Call — Tarball + Git Data API, No JGit)*
- **Existing repos:** Record default branch + `baseCommitSha`, fetch `GET /repos/{owner}/{repo}/tarball/{baseCommitSha}`, extract into `filesDir/workspaces/<taskId>/work/` (excluding `.git`). Track copy-on-write originals of modified files in `base/` for exact unified diffs without doubling storage.
- **`+ New App`:** Initialize an empty local `work/` + `base/` workspace directly (no network call required until Emilio taps Approve & Publish).
- **Atomic checkpoint pushes:** Push milestone checkpoints and final commits via GitHub's Git Data API (`blobs` → `tree` → `commit` → `ref`) onto `chorus/<shortId>-<slug>`. Never pushes to `main`/`master`; `force = false` hardcoded.
- **Disk hygiene:** Clean up `workspaces/<taskId>/` once `MERGED` or `DISCARDED` (retaining board posts, milestones, summaries, and diffs in SQLite). Cap cached APK downloads and warn when storage is low.

### B. Sema On-Device Inference Engine & Built-In Jev Decision Mode
- **Native build (`libsemachorus.so`):** C++ JNI bridge statically linking a pinned `llama.cpp` commit via CMake `FetchContent` (mirroring `EmilioEH/voice-notes/app/src/main/cpp/CMakeLists.txt`).
  - ABI: `arm64-v8a` with `-DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod+fp16` (+ `GGML_CPU_KLEIDIAI=ON` if supported cleanly by the pinned revision).
  - **Chip choice** *(changed)*: the app picks the fastest chip whose answers were right on this phone. That could be the AI chip (`GGML_HEXAGON=ON`), if the answer test clears it, then the graphics chip (`GGML_OPENCL=ON`), then the processor. A Settings switch can force one. On an error or a wrong check answer it falls back to the next.
  - The engine can come from llama.cpp's own Snapdragon release (CPU, Adreno and Hexagon in one package) instead of being built from scratch. It runs in a separate process, because a stuck chip session can only be cleared by ending the process that holds it.
  - Worth testing later: `Qwen3.5-4B` with its built-in "guess ahead" part (MTP). One report on this chip shows a 9B model writing almost twice as fast with it.
- **Generative mode (`generate`):** Full Jinja chat-template rendering (`common_chat_templates`) supporting Qwen3.5 / SmolSwarm thinking toggles (`enableThinking`), JSON/grammar-constrained tool calls with 1 repair retry, and `head_state` prefix reuse (`llama_state_seq_get_data` / restore) for Gated DeltaNet recurrent layers.
- **Built-in Jev Decision Mode (`DecisionEngine.scoreOptions`):**
  - Exposed directly on the loaded `LlamaHandle` — **zero extra RAM, zero extra model load, zero cloud calls**.
  - Signature: `scoreOptions(prompt: String, options: List<String>, swapDebias: Boolean = true): FloatArray`.
  - Execution: renders prompt with thinking disabled (`enableThinking = false`), maps options to single-token uppercase letter labels (`A`..`Z`, max 26 per pass; hierarchical chunked tournament if >26), prefills prompt reusing `head_state` prefix when shared, reads last-token logits via `llama_get_logits_ith(ctx, -1)`, extracts the option-letter logits, and applies calibrated softmax (`temperature = 1.0`).
  - **Order-swap debiasing:** For binary / 2-option comparisons (`WORKER_A` vs `WORKER_B`), evaluates both `[A, B]` and `[B, A]` label orders and averages the un-swapped probabilities to cancel positional bias.
  - **Interface abstraction:** Orchestrator calls `DecisionEngine` so an optional fine-tuned open Jev LoRA adapter (supported natively by `llama.cpp`) can be plugged in later without rewriting Chorus logic.
- **Lifecycle & validation:** Strictly serialized via a single coroutine mutex (never two concurrent loads/generations). Unloads after 5 min idle when queue is empty (or immediately on `TRIM_MEMORY_RUNNING_CRITICAL` / `THERMAL_STATUS_SEVERE`). During build/setup, pin verified GGUF revisions free of mid-2026 truncated `ssm_conv1d.weight` export bugs and store exact URLs, byte sizes, and SHA-256 hashes.

### C. Durable Multi-Milestone Structured Chorus Orchestrator
- **Room SQLite tables:**
  - `tasks`: id, isNewApp, repoOwner, repoName, defaultBranch, branchName, baseCommitSha, lastCommitSha, latestPrNumber, title, prompt, swarmMode (`AUTO` / `QUICK` / `CHORUS`), modelProfile (`DEFAULT_4B` / `DEEP_9B` / `SMOLSWARM_9B`), status (`QUEUED`, `RUNNING`, `PAUSED`, `NEEDS_INPUT`, `NEEDS_REVIEW`, `HANDED_OFF`, `MERGED`, `DISCARDED`, `FAILED`), currentStage, activeMilestoneId, ciRoundsUsed, totalLlmCalls, activeInferenceMs, errorSummary, summaryMarkdown, createdAt, updatedAt.
  - `task_milestones`: id, taskId, orderIndex, title, description, ownedPathsJson, acceptanceCriteria, status (`PENDING`, `IN_PROGRESS`, `VERIFIED`, `FAILED`, `SKIPPED`), commitSha, ciRoundsUsed, llmCallsUsed.
  - `swarm_board_posts`: id, taskId, milestoneId (nullable), seq, timestamp, authorRole (`ARCHITECT`, `WORKER_A`, `WORKER_B`, `JEV_JUDGE`, `BUILDER`, `VERIFIER`, `REVIEWER`, `HUMAN`), postType (`MILESTONE_PLAN`, `CANDIDATE_IDEA`, `JUDGE_VERDICT`, `DISCOVERY`, `CHECKPOINT`, `DEFECT`, `SCOPE_REQUEST`, `HUMAN_NOTE`), summaryText, payloadJson. (Append-only; secrets scrubbed prior to insert.)
  - `task_events`: append-only low-level execution log (`TOOL_CALL`, `TOOL_RESULT`, `COMMIT_PUSHED`, `CI_STARTED`, `CI_COMPLETED`, `WEB_SMOKE_TEST`, `STATUS_CHANGE`, `ERROR`) for crash recovery and diagnostics.
  - `task_artifacts`: downloaded Roborazzi screenshots, preview APK paths, diff snapshots.
  - `repo_configs`: pinned repos, detected repo type (`ANDROID`, `STATIC_WEB`, `OTHER`), `staticWebRoot`, `hasCiWorkflow`, `ciRequiresPullRequest`, `hasDispatchBuildWorkflow`, `hasSideBySidePreview`.
- **Same-repo queue scheduling *(decided by Emilio)*:** Strictly **serialized per repository**. Only one active/unsettled task (`RUNNING`, `PAUSED`, `NEEDS_INPUT`, or `NEEDS_REVIEW`) may exist per repo at a time; later tasks for the same repo wait in `QUEUED` until the prior task is `MERGED`, `DISCARDED`, or `HANDED_OFF`. Different repos and `+ New App` tasks continue running back-to-back overnight.
- **Target repo scope *(updated per Emilio's Preview APK choice)*:** Non-Android target repos remain strictly untouched in v1. Public Android repos (`cudo`, `voice-notes`) receive their minimal one-time `preview` buildType + preview workflow dispatch addition via **pull requests** *(our call — never direct blind pushes to `main`)* in Phase C below. Private Android repos (`timer`, `muzac-houz`, currently inaccessible without authorization) are deferred until Emilio grants access; Sema Chorus safely detects and warns on any repo not yet opted in instead of overwriting live data.
- **Turn-Taking Structured Chorus Pipeline (fresh context per role turn, bounded ≤ 16K tokens on 4B):**
  1. **Stage 0 — Fast File Triage (Jev Mode) & Scout:** Build deterministic repo file tree in Kotlin (excluding `build/`, `node_modules/`, binary assets). When a repo has **> 20 source files**, run Jev `scoreOptions` in 1–2 quick batched passes over path+brief summaries to surface the top candidate files before Scout reads anything. Scout posts concise `DISCOVERY` notes to the Team Whiteboard. (Skipped on empty `+ New App` workspaces.)
  2. **Stage 1 — Architect Decomposition & Ownership (`enableThinking = true`):**
     - Reads the prompt + `DISCOVERY` notes + `HUMAN_NOTE` posts.
     - In `CHORUS` mode (or `AUTO` when the request spans multiple modules/files or is `+ New App`): generates **Best-of-2 Candidate Architecture Plans** (`WORKER_A` and `WORKER_B` at slightly varied temperatures, posted as `CANDIDATE_IDEA`) and runs **Jev Judge** (`swapDebias = true`) to select the stronger plan (`JUDGE_VERDICT` with confidence bar on the board).
     - Locks **1 milestone** (for small requests / `QUICK` mode) or **2–8 ordered milestones** (`task_milestones`), each with explicit **`ownedPaths`** (≤ 6 files per milestone), interface contracts between milestones, and concrete acceptance criteria — posted as `MILESTONE_PLAN`.
     - Only pauses in `NEEDS_INPUT` if the request itself is genuinely ambiguous (`needsClarification == true`) — **never** merely because a feature spans > 8 total files!
  3. **Stage 2 — Per-Milestone Execution Loop (M1 → Mk, single shared workspace):**
     - **File-Ownership Enforcement (Kotlin code):** Milestone Builder tools (`edit_file`, `create_file`, `delete_file`) reject edits outside the milestone's `ownedPaths`. If Builder genuinely needs another file, it posts a `SCOPE_REQUEST` to the board (auto-approved up to **+3 extra files per milestone** as long as not hard-blocked and logged clearly on the board; beyond +3 pauses to `NEEDS_INPUT`).
     - **Milestone Build (`enableThinking = false`):** Scoped edits + deterministic pre-push checks (non-empty diff, no hard-blocked paths, build-script human gate, JSON/XML validation, JS/KT/HTML/CSS balanced-bracket lexer).
     - **Milestone Verify & Fix:**
       - **Path A (Branch/PR CI repos — e.g., `cudo`, `voice-notes`, `snake-pad`):** Public repos verify every milestone via Actions; private repos default to midpoint + final milestone CI (local checks + Jev referee on intermediate milestones). Auto-opens a Draft PR if a workflow only triggers on `pull_request`. Deterministic Kotlin log extractor trims failing logs to ≤ 150 lines / ~6,000 chars.
       - **Path B (Static web PWAs & `+ New App` — e.g., `beat-pad`, `draw-pad`, `loop-pad`, `flappy-pad`):** Automated hidden `WebView` smoke test served via `WebViewAssetLoader` from `staticWebRoot` (root `.` or `wrangler.jsonc` `assets.directory`), catching `console.error`, uncaught exceptions, promise rejections, and missing local relative assets.
       - **Path C (Other repos with no CI and no static entrypoint, e.g., `emilioharrison-com`):** Local static syntax checks + clear note `"No automated test suite found on GitHub"`.
     - **Smart Chorus Recovery on Stuck Errors:** If Fix Attempt 1 fails with a similar error signature, generate **Best-of-2 Candidate Fix Proposals** (`WORKER_A` vs `WORKER_B`) posted on the Team Whiteboard, let **Jev Judge** pick the winning fix (`JUDGE_VERDICT`), and apply Attempt 2.
     - **Jev Stop-Early / Stuck Referee:** After verification (or repeated failure), call `scoreOptions` with `{MILESTONE_COMPLETE, NEEDS_POLISH, STUCK_ASK_HUMAN}` + acceptance criteria + compact diff/test summary.
       - Verified + `MILESTONE_COMPLETE` (or high-confidence pass): commit milestone checkpoint (`CHECKPOINT` post) onto `chorus/<shortId>-<slug>` (or save local snapshot for unpublished `+ New App`), mark `VERIFIED`, advance to next milestone.
       - `NEEDS_POLISH` (once max per milestone if budget remains): run 1 quick polish pass and re-verify.
       - `STUCK_ASK_HUMAN` (or milestone cap hit): pause cleanly in `NEEDS_INPUT` with plain-English explanation.
  4. **Stage 3 — Final End-to-End Verification & Independent Cross-Milestone Reviewer (`enableThinking = true`):**
     - Ensure final combined diff across all milestones passes full CI (Path A, downloading `screenshots` artifact if present) or `WebView` smoke test (Path B).
     - Fresh-context Reviewer inspects only: original request + `HUMAN_NOTE`s, milestone checkpoint summaries, combined unified diff (chunked per milestone if large), and final verification summary. At most **1 cross-milestone fix pass** (re-running final verification).
  5. **Stage 4 — Approval Gate:** Generate plain-English final summary + milestone checklist, set `NEEDS_REVIEW`, notify Emilio.

### D. Hard Safety & Upgraded Overnight Budget Controls (Enforced in Kotlin Code)
- **Secret isolation:** Tokens encrypted via Android Keystore (`AES-256-GCM`), injected solely by OkHttp `Interceptor` restricted to `api.github.com` / `huggingface.co` (no cross-host auth header forwarding on redirects), and regex-scrubbed before persistence in `task_events`, `swarm_board_posts`, or LLM prompts.
- **Hard-blocked paths & Git operations:**
  - Never push to, create, or delete `main`/`master`/default branch; never delete branches not prefixed `chorus/`; `force = false` hardcoded.
  - Hard-block edits/deletions to `.github/**` (including workflows and runner helper scripts like `get-native.sh` / `search-vocab.sh`), `.git/**`, `gradlew`, `gradlew.bat`, `gradle/wrapper/**`, and binary executables.
  - **Build-script human gate *(our call)*:** Any edit touching `*.gradle.kts`, `settings.gradle.kts`, `gradle.properties`, `build.gradle`, `buildSrc/**`, or `package.json` `scripts` pauses in `NEEDS_INPUT` for explicit human tap before pushing.
  - Never create/delete repositories except explicit user tap on **`Approve & Publish to GitHub`** for a `+ New App` task.
- **Upgraded Budgets (configurable in Settings):**
  - **Per milestone:** max **15 LLM calls**, max **3 verification/fix rounds**, max **6 owned files** (+3 via logged `SCOPE_REQUEST`).
  - **Per task (Plugged-in / Overnight Chorus):** up to **8 milestones**, max **4 hours** cumulative active inference time, max **12 total CI pushes** on public repos (**4 total CI pushes** default on private repos).
  - **Per task (Unplugged / On-the-Go):** pauses gracefully after **45 minutes** active inference or below **20% battery**, keeping every completed milestone checkpoint safe and prompting *"Plug in to continue remaining milestones."*
  - **Hitting any cap or repetition loop** (2 consecutive identical failing tool calls / zero-diff patches): pauses to `NEEDS_INPUT` with **`Allow More Budget`** / **`Keep Draft for Handoff`** (`HANDED_OFF` — never merges failing code; keeps branch + Draft PR + *"Copy Handoff Prompt"* for Antigravity or Claude Duet) / **`Discard`**.

### E. App's Own Build, Signing & Release Pipeline
- New **public** repository `EmilioEH/sema-chorus` *(decided by Emilio — unlimited free GitHub Actions minutes like `cudo` and `voice-notes`; no user tokens or personal data are ever stored in the repository)*. Creating the repo, provisioning the signing key into **GitHub Actions Secrets** *(our call — fork PRs can never read Secrets and they never expire after 7 days)*, and verifying live CI builds are part of the implementation plan.
- *Signing key, in practice:* Claude can't write GitHub Secrets from its workspace. When Phase A starts, Emilio adds the key once on GitHub's own page, with steps to follow. The key must never live only in the Actions cache: two other apps lost theirs that way.
- Ships with side-by-side `.preview` build type (`com.emilioeh.semachorus.preview`, label `Sema Chorus Preview`, reusing the app's release keystore *(our call)*) from day one:
  - `.github/workflows/check.yml`: non-`main` branch tests + Roborazzi Fold cover/inner screenshots (`screenshots` artifact) + `x86_64` native smoke test (tiny real GGUF verifying JNI load, `head_state` snapshot/restore, and `scoreOptions` logits).
  - `.github/workflows/build.yml`: `main` release APK + `workflow_dispatch` preview APK using the signing keystore stored in **GitHub Actions Secrets**.
- *Self-hosting caveat:* Sema Chorus can later point at its own repo on `chorus/*` branches while `.github/**`, `gradlew`, and `gradle/wrapper/**` remain protected.

### F. Phased v1 Delivery & Validation *(Our Call)*
All features remain in v1. Two small tests come first, then three buildable phases so Emilio can test a working APK on his Fold 8 early:
- **Phase 0 — Test the idea before building on it** *(new)*:
  - **Team against one agent:** ten small coding jobs like Emilio's own (web apps and Kotlin changes), done by one agent and by the Chorus from this document. Same model, same token limits, scored by hidden tests that run the code. It runs on GitHub's free machines.
  - **Phone speed test:** a tiny app that measures reading, writing, memory and heat on all three chips of the Fold 8, checks that the answers are right, and tries 1, 2 and 4 agents at once. *Speeds are in (section 4). A short answer test comes next.*
  - **What happens next:** if the team clearly wins, build Phase A as written. If there is no difference, Phase A starts with one strong agent plus the parts that cost little (checks, file ownership, fresh-eyes review), and the full team stays an option. If one agent clearly wins, Emilio decides how the Chorus should change first.
- **Phase A — First Installable APK (Core Chorus Loop):** Compose Fold layouts, Keystore GitHub token auth, `Qwen3.5-4B` download/verify, embedded `llama.cpp` JNI (`generate`, `head_state` reuse, Jev `scoreOptions`), Team Whiteboard + Architect milestone breakdown + file-ownership enforcement, Path A CI + log extractor, side-by-side Preview APK installer, Approve / Ask for Changes / Discard / Handoff.
- **Phase B — Full Overnight Chorus & `+ New App`:** `Qwen3.5-9B` & `SmolSwarm-9B` catalog entries, Best-of-2 Worker A/B + Jev recovery, `+ New App` local-only PWA builder & publish flow, hidden `WebView` smoke test & Live Preview, overnight 4-hour thermal/battery/timeout orchestration, Settings switch to force a chip.
- **Phase C — Android Repo Preview PRs:** Pull requests adding `.preview` builds to `cudo` and `voice-notes` (handling `voice-notes`'s widget, tile, and `QuickRecord` alias cleanly). Private Android repos (`timer`, `muzac-houz`) wait until Emilio grants access.
- **Hardware validation loop:** Because CI has no physical Fold 8, automated CI + the `x86_64` real-GGUF smoke test validate code and native engine first; then Emilio runs an on-phone Fold 8 check via sideloaded APK (confirming 12 GB RAM RSS, real model quality, Jev calibration, thermals, and One UI 9 overnight behavior before settling defaults like the chip).

---

### G. What "in parallel" can mean on one phone *(new)*
Emilio's idea is that the specialists work in parallel. This is what one Fold 8 can really do:
- **One brain, many hats.** Two copies of the 9B model don't fit in 12 GB. Two copies of the 4B model might, but they would fight over the same chip and memory, so nothing gets faster.
- **Several agents on one brain at the same moment: possible.** llama.cpp has *parallel slots*: one loaded model writes for several agents at once, a word for each in turn. Each agent gets slower, but together they can write more, because the model's weights are loaded from memory once for all of them.
- **Measured on this Fold's AI chip** *(December 27)*: one agent writes 22.8 tokens a second, two write 35.9 together, and four write 42.5 together. So four agents get 1.9 times as much done as one, and each runs at about half speed. These are speeds only. Whether the answers stay right with several agents at once is not checked yet.
- **It also costs memory.** Each agent keeps its own notes in memory, about 16,000 tokens each.
- **Things that really run side by side already:** while the model writes, GitHub can build and test the last milestone, and the phone can run the web app check.
- **Best use, if the answers are right too:** the two idea makers write at the same moment, and so do reviewers of different files. Builders still go one after the other, because they change the same files. *The design below stays with quick turns until the answers are proven.*

---

## 8. What's Left to the Builder

- Exact Material 3 visual theme, role badges, confidence meter bar, palette, typography, and icons across Fold 8 cover and unfolded screens.
- Exact Kotlin package layout, Gradle/AGP/Kotlin versions (aligning with `voice-notes`/`cudo`, JDK 17), Room schema/DAO definitions, and OkHttp/kotlinx.serialization DTOs.
- Exact pinned `llama.cpp` commit hash, `CMakeLists.txt` flags, and JNI implementation of both `generate` and `scoreOptions` (`llama_get_logits_ith` + `head_state` reuse + swap-debiased softmax).
- Exact verified Hugging Face repo/filenames, byte sizes, and SHA-256 checksums for `Qwen3.5-4B`, `Qwen3.5-9B`, and `SmolSwarm-9B` GGUFs (verified loadable and free of truncated-tensor export bugs).
- Exact Android 17 Foreground Service type/timeout continuation implementation verified cleanly with overnight checkpointing.
- Exact system prompts, tool JSON schemas, Team Whiteboard summary formatting, and log-extractor regexes.
- Comprehensive test suite using fake `LlmEngine` / `DecisionEngine`, OkHttp `MockWebServer`, and an `x86_64` native smoke test with a tiny real GGUF covering: token scrubbing, file-ownership enforcement + `SCOPE_REQUEST`, hard-blocked & build-script gates, `scoreOptions` swap debiasing, Best-of-2 recovery, batched private-repo CI scheduling, `+ New App` local-only lifecycle + publish flow, per-repo queue serialization, `main`-move diff replay, overnight checkpoint resume, thermal/battery/unplugged pausing, and Fold cover/inner Roborazzi screenshots.

---

## 9. Decisions & Summary of Calls Made on Emilio's Behalf

### Decided by Emilio
- **App Name & Identity:** **Sema Chorus** (`Sema` = the on-device AI signal; `Chorus` = coordinated specialist agents working together; package `com.emilioeh.semachorus`, repo `EmilioEH/sema-chorus`).
- **Repository Visibility:** **Public** (`EmilioEH/sema-chorus`) for unlimited free GitHub builds (no user tokens or personal data ever stored in the repo).
- **Approach:** Standalone native Fold 8 Android app (no Termux, no CLI setup).
- **Privacy / network boundary:** 100% local AI model inference on the Fold 8; internet allowed for GitHub, automated builds/tests, PRs, APK releases, and model downloads.
- **Rhythm:** User-driven task queue (not proactive background repo scanning).
- **Chorus & Jev architecture:** Structured **Team Whiteboard Chorus** (Architect milestone decomposition, shared workspace, clear file ownership, Best-of-2 proposals on tricky steps, live whiteboard tab), **Built-in On-Device Jev-Style Judge** (fast multiple-choice refereeing with zero extra RAM/cloud cost), and **`SmolSwarm-9B`** included in the free model picker alongside `Qwen3.5-4B` and `Qwen3.5-9B`.
- **Android test builds:** Side-by-side `"Preview"` copies next to each live app (never overwriting live app data).
- **Multiple tasks for the same app:** One at a time per app — wait for approval/discard/handoff before starting the next task on the same repo (different apps keep running overnight).

### Calls Made on Emilio's Behalf (Easy to Override)
1. **Model defaults & experimental labeling:** `Qwen3.5-4B` (~2.8 GB) as recommended default; `Qwen3.5-9B` (~5.6 GB) and `SmolSwarm-9B` (~5.6–6.2 GB, labeled *Experimental — trained on math swarms*) for plugged-in runs; strictly one model loaded at a time.
2. **GitHub sign-in & `+ New App`:** Guided 3-step token setup inside the app where Emilio picks which repos to share. Brand-new small web apps (`+ New App`) build and preview 100% locally first — nothing is created on GitHub until he taps **Approve & Publish** (no broad admin token permission required unless he wants 1-tap automatic repo creation).
3. **Private-repo CI pacing:** Public repos run GitHub tests after every milestone (free/unlimited). Private repos (`Timer`, `Muzac Houz`, `Thinker`) run quick local checks between milestones and GitHub tests at the midpoint + end by default (max 4 test runs/task) so overnight runs never eat up monthly private minutes.
4. **Overnight, safety & handoff limits:** Up to 8 milestones / 4 hours while plugged in; pauses cleanly at 45 minutes or 20% battery when unplugged (or when the phone gets too hot), saving every finished milestone. Never merges broken code (offering **Keep Draft for Handoff** with a copy-ready note for Antigravity or Claude Duet instead). Hard-blocks edits to `.github/**` and Gradle wrapper files, and asks before pushing edits to build/script files.
5. **Target app scope & preview signing:** Non-Android web apps stay untouched in v1 (`beat-pad`, `draw-pad`, `loop-pad`, `flappy-pad` get on-phone smoke tests + live preview; `snake-pad` uses its GitHub tests; `emilioharrison-com` sticks to basic syntax checks). Public Android apps (`Cudo`, `Voice Notes`) get their small one-time side-by-side Preview setup via pull requests, reusing each app's existing signing key so preview updates keep preview data (`Timer` and `Muzac Houz` wait until Emilio grants access).
6. **Build order, signing safety & Fold 8 check:** Sema Chorus's signing key is stored in GitHub Actions Secrets (safer and never expires after 7 days). We ship in 3 phases so Emilio can test a working Fold 8 APK early (Phase A core loop → Phase B full overnight Chorus, `SmolSwarm-9B`, and `+ New App` → Phase C Preview PRs for `Cudo` and `Voice Notes`), verified first by automated checks and then tuned on Emilio's real Fold 8.
