# The app

Sema Chorus as a native Android app. **Sema talks for real, and your own projects get real work.**

- **Talking:** Gemma 4 E4B on the phone (4.2 GB, on the AI chip, with the processor as backup).
- **Planning, writing code and checking:** Qwen3.5 9B on the phone (5.4 GB, chosen in Settings, "Writes the code"). The two take turns in memory. Without it, a job waits and says so. Your own projects never get made-up work.
- **New apps** are small web apps that live on the phone and open inside the app. **Projects on GitHub** get a change on a `chorus/` branch, GitHub's own checks, and only "Keep it" puts it in the main version.
- **Made up:** only the three sample projects and the sample repositories, by `ai/SampleBrain.kt`. They carry the word "Sample" everywhere, and so does every build from before real builds existed.

What leaves the phone: the model downloads come in, and the changed files of a project that lives on GitHub go there with a short note. Your own words are not in that note. Nothing else.

Emilio asked for the full UI with faked replies on December 28, 2026, and said "Connect Gemma next" on December 29.

## How it fits together

| Part | What it does |
|---|---|
| `World.kt` | Everything the app knows, as one value that can be saved and restored |
| `Director.kt` | Runs the work: what comes next, when to stop, what waits for Emilio |
| `ai/Brain.kt` | The only door to an AI: `reply`, `nextQuestion`, `name`, `plan` and `work` |
| `ai/GemmaBrain.kt` | Sema's own voice: `reply`, `nextQuestion` and `name` with Gemma, the rest from the coding brain |
| `ai/CoderBrain.kt` | Plans, writes code, opens the result and fixes what breaks, with the coding model. Says `CantStart` when something is missing |
| `ai/WebCoder.kt` | How the coding model writes a small app: the files it sees, its edits, what gets caught before the app opens, and which version is kept |
| `work/Workspace.kt`, `work/ActionParser.kt` | The files of one job, what may be changed in them, and the tags the coding model works with |
| `work/Page.kt`, `work/PageCheck.kt` | Really opens the app that was made, fills in its boxes and presses its buttons. A page can't reach any other site, or what another project saved |
| `work/GitHubClient.kt`, `work/GitHubVault.kt` | GitHub: the locked-away key, writing only to `chorus/` branches, and merging only the version that was checked |
| `ai/SampleBrain.kt`, `ai/SampleWorld.kt` | The fake AI and the sample projects |
| `talk/Prompts.kt`, `talk/Facts.kt` | The words around your words, and the true state of the work that Gemma gets to see |
| `talk/Conversation.kt` | The one call that talks: what the model reads, the lines that get something done, and the checks afterwards |
| `talk/Moods.kt`, `talk/Interview.kt` | Danger and rough days, and the questions before a plan |
| `talk/Truth.kt` | When a message is about the work, and the few answers about it that only the app gives |
| `talk/Engine.kt`, `src/main/cpp/talk.cpp` | Runs the model with llama.cpp, in its own process |
| `talk/ModelStore.kt` | The download: Wi-Fi only, goes on when you leave the app, checked by its checksum |
| `ChorusModel.kt` | Where you are and what you typed. It outlives folding and closing the app |
| `ui/` | The screens. They never talk to a `Brain`. `Home.kt` has the three pages and the floating bar, `Pearl.kt` draws Sema |

The Director runs one thing at a time, because the two models can't stay loaded together on the Fold 8. Your message waits for the running step, or stops it if you tap "Answer now". A stopped step starts over.

**What the check can say:** that a page opens, that nothing breaks when its buttons are pressed, and that it fits the cover screen. Not whether it looks right or does what you meant, and it says so. The coding model used to review its own work, but in Round 1A 11 of its 12 complaints were wrong, so that is gone.

**Your version:** a project remembers the build you kept (`Project.kept`). The next change starts from those files, and a second change to the same app waits until you decide about the first. Reopening a decision puts the version before it back.

`CoderCheck` (the Job workflow) does whole jobs with both real models on GitHub's computer: a request, the questions, a plan, the code, the page in Chrome, and then a change. The results are on the `app-job-*` branches.

## How Sema talks

**One conversation, one call** (`talk/Conversation.kt`, December 30). Until build 85 the app first sorted every message (what kind is it, which rules fit, which fixed line answers it), and the model only filled in the rest. Emilio: "This just feels like I'm talking to an old school chat bot." Now the model reads the real chat and answers. The words show while they are being written.

What the model reads, in this order, so that the start stays the same and is only read once:

1. Who Sema is, in a few lines. A page of rules made both models stiff. They talked like the page.
2. What is true about Sema: what it can do and what it can't.
3. The lines that get something done: `[look up: ...]`, `[remember: ...]`, `[github]`, `[build: ...]`, `[change NAME: ...]`. One such line is all it takes to add a tool.
4. Right now: the day, the saved facts about the work, your notes.
5. A few lines of a chat with "Dana", which show the voice. As real chat turns they leaked: Sema thought that Dana's dog was yours.
6. The last 16 messages. Old ones go eight at a time.

**What the app still decides,** because it has to be right every time (`ai/GemmaBrain.kt`):

- Danger gets the same plain words and a number to call. Nothing is asked first.
- Pause, continue, renaming, and every button.
- Only an order or a yes starts work, and a bare "ok" after a joke isn't a yes (`Agreed`). When the model wants to build something you didn't ask for, Sema asks "Should I make it?" first.
- Your exact words go to the planner, beside the idea you two settled on.
- What you want remembered is kept in your words, and a note is quoted when the model gets a number in it wrong.
- What leaves the phone for a search goes through the privacy filter. A clear question for a fact is looked up and not answered from the model's head.
- Samples are never called real (`Truth.asksIfReal`).

**What the app checks after the answer** (`Conversation.tidy`, `Claims`):

- The question at the end when the last message had one too, and "let me know if you need anything".
- Broken words, lines said before, and telling you how to feel. Those get another try.
- When an answer says something about Sema or the work, the model is asked from outside, with the facts first, if that is untrue. In the same conversation it called everything fine. A false one is written again, and after three tries the app's own report answers.

**Two ways to talk** (Settings): B alone, or A writes and B checks. With both loaded, the Fold had 0.5 GB of memory left and one answer took 150 seconds. So they take turns, and B is only loaded when the answer says something that could be untrue. In the 18 whole conversations A was wordier than B, took several times as long, and was wrong more often ("Yes, a photo is perfect. But I can't actually see the photo").

**What you see meanwhile** (`talk/Steps.kt`, `ui/Doing.kt`). Emilio asked for this on December 30, 2026:

- Until the first word, a bubble with moving beads, and one small label under the pearl that says what goes on, like "Searching the web" (`WorkLabel`). The app picks it from the step that really runs (`Waits`). It fades out when the words come. Then the words of the answer grow in the same place.
- Under the pearl stands the exact step: "Searching “newest Galaxy Z Fold”".
- A tap on the pearl opens every step with its time, its pages, and what the model wrote and Sema didn't send, with the reason. Nothing in there is made up afterwards. `Did` is saved with the message, for the last sixty or so.
- **Download chat** stands at the top of that panel (`talk/Transcript.kt`, `work/ChatFile.kt`). It saves the open chat as one Markdown file in the phone's Downloads: every message with its time, how each answer came about, its pages, the drafts that weren't sent, the build, the phone and the models. Keys are left out. It goes nowhere else unless you press Share.

**The weather** (`talk/Weather.kt`) comes from [Open-Meteo](https://open-meteo.com), without an account or key. Only the town's name leaves the phone, and then its place on the map. Sema asks for the town once and keeps it with what it knows about you. The model only gets the days you asked for. An answer with a number that isn't in the forecast is thrown away, and so is a temperature in any other answer that nobody looked up.

**Explaining** (`talk/Explain.kt`): "walk me through" and "what would it take" get the big picture and three to five parts in plain words, right away. They never start work.

`TalksCheck` holds 18 whole conversations with the real models (the "Whole conversations" workflow) and prints them, to be read by a person. `TalkCheck` and `VoiceCheck` ask single messages (the Talk workflow), `NinetyCheck` the 90 messages that chose the model.

### Questions before a plan

The app decides what to ask about and when it is enough (`Interview.next`). Gemma finds the words.

- **New app:** at most three. What it's for (only if you didn't say), then the last time it really happened, then one choice about the first screen. Say more up front and you get fewer. A full description gets none.
- **Change:** none when it's clear, one when it only says that something feels bad.
- **"Just build it"** ends the questions, typed or tapped.
- **A catch the app knows** (strangers on day one, sign-up walls, ads, hourly reminders, posting everything) is said out loud before the last question. Gemma alone sees a catch everywhere or nowhere.
- Your words and every answer go to the planner untouched, in `Job.ask`, `Job.answers` and `Job.asked`.

A new project gets its name once you've said what it's for. "Call it Trip Stuff" changes it. A name has to be short and made of your own words, or the app cuts one from what you said.


Engine: llama.cpp `b13729`, the official Snapdragon build, the one from the speed tests. The first time, the AI chip gets four test questions. When it answers one wrong, hangs or falls over, the processor takes over and Settings says so. A model loads when it is needed and leaves memory after a few quiet minutes.

Models: [unsloth/gemma-4-E4B-it-qat-GGUF](https://huggingface.co/unsloth/gemma-4-E4B-it-qat-GGUF) and [unsloth/Qwen3.5-9B-GGUF](https://huggingface.co/unsloth/Qwen3.5-9B-GGUF), no account needed.

## Decided by Emilio

The locked decisions in [docs/ui-research](../docs/ui-research/README.md), and on December 28: the chat slides up from the bar, opens beside the work when unfolded, and pulls up for the whole history. Quiet dividers. Plan and Tasks are one tab.

After trying build 6, also on December 28 (his "Build it into the app"):

- **Three pages with a floating bottom bar:** Sema (the whole chat, where new work starts), Inbox (what needs him, no chat bar) and Projects. The bar hides inside a build or a project, where the chat slides up as before. Unfolded, the side list stays, with Sema on top.
- **Sema is a pearl.** It rests, with small idle moves now and then. While Sema works, it shoots into a corner, the icon's four lines whip out and weave, and they wind up into a new pearl. This is the one place where the icon colors don't mean a status.

On December 29 he tried build 17 on his Fold 8 and said "Lgtm".

## Chosen by Claude, open to change

1. **Inbox:** short rows with one button. A review has its own screen: try the build first, then keep it or ask for a fix.
2. **Unfolded Inbox:** the list on the left, the chosen item open beside it.
3. **Project page:** three tabs, Now, Plan and Notes (the whiteboard). One agent is one line of steps. The line splits only when a team works side by side.
4. **One agent is the default** for new jobs, because it beat the team in the trial. Settings can switch to a team.
5. **When Sema is busy,** the chat says why there is no answer yet and offers "Answer now".
6. **Undo** shows for ten seconds after a decision. Finished items can be reopened.
7. **Settings:** dark, light or match the phone (dark at first), who does the work, whether Sema may search the web, and switches that show the hot, low battery, offline and stuck screens.
8. **First start:** look around with samples, or start empty.
9. **The bar's arrow** opens the chat while the box is empty, and sends once you type.

10. **The pearl flies to the top left,** like the app icon. `PEARL_GOES_TOP_LEFT` in `ui/Pearl.kt` switches it to the top right.
11. **The Sema button in the bar** is a one-color pearl: a circle with a curve of light. The colored pearl turns to mud at that size.
12. **When the pearl moves:** 6 to 14 seconds of stillness between idle moves, the lines both while Sema answers and while it works, and only the newest pearl on the screen moves. "Remove animations" on the phone keeps it still.
13. **A white dot on the Sema button** when it said something you haven't seen.
14. **Unfolded Projects page:** the same cards as folded, next to the side list.

## Building and testing

Every push runs `.github/workflows/app.yml`:

- builds the app and runs the tests of the whole flow,
- draws every screen at the Fold 8's sizes, onto the `app-shots` branch,
- walks through the app on an emulator with the Fold 8's two screen sizes, folding on the way, onto the `app-walk` branch.

Changes to the talking part also run `.github/workflows/talk.yml`:

- **talk** sends the real Gemma about 130 messages through the app's own code on a computer, and fails when it understands less than nine in ten. On December 29 it got 98 of 100 right, and 28 of 30 that were never used to improve it,
- **in-the-app** downloads Gemma inside the app on an emulator, talks to it, closes it halfway and deletes it, onto the `app-talk` branch.

Only the real Fold can show speed, memory and heat.

To build it yourself, run `./get-engine.sh phone` first. It gets llama.cpp.

## Signed builds

Since December 29, 2026 the builds for Emilio's phone are signed with one permanent key, on his "Add the key". So a new build installs over the old one and keeps the app's data and the downloaded model.

- **Test versions come from GitHub** (his "Yes, set it up", December 31, 2026). The workflow "Test version" (`.github/workflows/release.yml`) takes the very file that an App run made and tested, signs it, compares the certificate with `.github/release/certificate-sha256.txt`, and posts it under Releases as `build-<number>`, always as a pre-release. **A main release still needs Emilio's own word.**
- It runs by hand, on `main` only, and only for a build whose App run passed completely, whose code is on `main`, and whose number is higher than the last one. Run it once with "publish" off first.
- **The key is in one place on GitHub:** the Actions secret `SEMA_SIGNING_KEY` (the key's password, a colon, the key file in base64, on one line). Only that workflow may name it. Never put it in a file, a log, a cache or an artifact, and never add a `pull_request_target` workflow. A copy stays in the project's private files, because GitHub never shows a secret again.
- The App run itself still makes the app **without a signature** and puts it on the `app-unsigned` branch. Android refuses to install that file as it is.

**Antigravity:** a build that you sign with another key can't install over his. Android will say that the app is not installed, and removing the old one to make room deletes his data and the 3.3 GB model. For a build he should try, push your branch and leave a note in [docs/HANDOFF.md](../docs/HANDOFF.md). To test your own next to his, change `applicationId`.

The app installs as `com.emilioeh.semachorus.preview`. The font is Inter, under the Open Font License (`INTER-LICENSE.txt`).

## Looking things up

Sema searches the web when a question needs it (`talk/Lookup.kt`). It asks you once before the first search, and there is a switch in Settings. Words that name nothing, like "What's the deal?", never lead to a search (`talk/Gist.kt`): Sema says what is going on, or asks back.

- **What leaves the phone:** the search words, and one or two sentences that Sema writes about what they are for. Never your own message or the chat: the app drops the sentence when nine words in a row are yours, and builds a plain one from the search words. It checks both first, in code, and holds back mail addresses, phone and card numbers, plates, street addresses, names of people you mentioned, and the names of your projects. When in doubt it doesn't search. The panel behind the pearl shows what was sent.
- **Where they go:** to [Parallel](https://parallel.ai), a free search service without an account, which may keep them. Questions about Android code go to Google's own docs, and the town for the weather goes to Open-Meteo.
- **What comes back** is text from strangers. The model on the phone reads it and writes the answer. Every number in the answer has to stand on a page, and the model checks its answer against the pages. If that fails, Sema says that it found nothing clear.
- **GitHub status** (`talk/GitHubLookup.kt`): when you ask about pull requests, GitHub Actions, CI, workflows, or GitHub checks, Sema reads open pull requests and the latest check run from your connected repo directly using your GitHub token. It is strictly read-only and never sends those questions to web search.

## What Sema remembers

Say "remember that…" and the app writes it down in your words (`talk/Recall.kt`): with the project you are in, or under "What Sema knows about you" in Settings, where you can remove every line. Ask about something you told it, and the app searches those notes and your own messages, and quotes what it finds. The model never fills in a gap here. The search goes by words, not by meaning. Meaning comes with the embedding model.
