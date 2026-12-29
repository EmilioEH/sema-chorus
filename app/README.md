# The app

The complete Sema Chorus interface as a native Android app. **Sema really talks. The work is still made up.**

- **Real:** what Sema says to you and the first question about new work. That is Gemma 4 E2B, running on the phone. It starts once you download it in the app (3.3 GB, over Wi-Fi). Until then the replies are written in advance, and the Sema page says so.
- **Made up:** plans, steps, builds, findings and the sample projects. `ai/SampleBrain.kt` writes them until the model tests pick a planner, a builder and a checker.

The only permission is internet, and it is only used for that download. Nothing you say or make leaves the phone.

Emilio asked for the full UI with faked replies on December 28, 2026, and said "Connect Gemma next" on December 29.

## How it fits together

| Part | What it does |
|---|---|
| `World.kt` | Everything the app knows, as one value that can be saved and restored |
| `Director.kt` | Runs the work: what comes next, when to stop, what waits for Emilio |
| `ai/Brain.kt` | The only door to an AI: `reply`, `nextQuestion`, `name`, `plan` and `work` |
| `ai/GemmaBrain.kt` | Sema's own voice: `reply`, `nextQuestion` and `name` with Gemma, the rest from the sample |
| `ai/SampleBrain.kt`, `ai/SampleWorld.kt` | The fake AI and the sample projects |
| `talk/Prompts.kt`, `talk/Facts.kt` | The words around your words, and the true state of the work that Gemma gets to see |
| `talk/Moods.kt`, `talk/SmallTalk.kt`, `talk/Interview.kt` | How Sema sounds: the rules for each kind of talk, the lines written by hand, and the questions before a plan |
| `talk/Truth.kt` | Questions that the saved work answers: is it done, why does it wait, what did the check find. The app writes these answers, not the model |
| `talk/Engine.kt`, `src/main/cpp/talk.cpp` | Runs the model with llama.cpp, in its own process |
| `talk/ModelStore.kt` | The download: Wi-Fi only, goes on when you leave the app, checked by its checksum |
| `ChorusModel.kt` | Where you are and what you typed. It outlives folding and closing the app |
| `ui/` | The screens. They never talk to a `Brain`. `Home.kt` has the three pages and the floating bar, `Pearl.kt` draws Sema |

**To connect the planner, the builder and the checker,** write another class that implements `Brain`, the way `GemmaBrain` does, and hand it to `ChorusModel`. Call `letGo()` on the voice before a 9B model loads, because the two don't fit together. The Director already runs one thing at a time, because a 9B coder and a talking model can't stay loaded together on the Fold 8. Your message waits for the running step, or stops it if you tap "Answer now". A stopped step starts over.

## How Sema understands you

A message takes up to two short turns, because a small model is good at picking and bad at doing two things at once.

1. **What do you mean?** The app writes a short list of everything your message could mean right now: a question about the work, small talk, something Sema can't do, new work in one of your projects, an answer to an open question, pause. Gemma picks a letter. The app does the rest, so Gemma can't do anything that isn't on the list.
2. **What to say?** Only if you were asking or talking. Gemma gets the saved facts and writes one to three sentences. For anything that isn't about the work, see "How Sema sounds".

What the app doesn't leave to Gemma, so it is right every time:

- **Your exact words** go to the planner. Gemma never rewrites a request.
- **"How's it going?" and "what's waiting on me?"** get the app's own report from the saved state.
- **Pause, stop and continue** work without a model.
- **Keeping a build, throwing it away and starting a plan** stay with the buttons. Sema tells you which one.
- **A question never starts work.** When it isn't clear where new work belongs, Sema asks.
- **A new project needs clear words,** like build, make, an app or "something that". Without them Sema asks "Is that something you'd like me to build, or are we just talking?" Words right after a joke are about the joke, unless they clearly ask for work.
- **The facts about your work** (`Truth.kt`): is it done, why does it wait, what did the check find, what changed, how long, and what happens when you keep a build, throw it away or press Start. Gemma knew the facts and still concluded wrong things from them, so now it only says which question it is, and which job when your words don't name one. The app writes the whole answer, one sentence for each saved thing. When it isn't clear which question it is, Gemma answers from the saved facts, as before. For "which one would you pick?" the model picks and the app gives the reason that was saved with the choice. Words that would start work but aren't an order get one more question first: is this asking, or telling?

## How Sema sounds

The guide is [docs/how-sema-talks.md](../docs/how-sema-talks.md). A 2B model can't hold all of it at once, so the work is split three ways: Gemma writes, the app checks, and a few things are written by hand.

**Gemma writes**, but only ever sees the rules and examples for one kind of talk. It first says which kind it is: just chatting, a bad day, a question for a fact, an idea or opinion, or "you got it wrong" (`Mood`). A question for a fact never sees the playful examples, so there is no joke where an answer should be.

**The app checks** every reply (`Manners`) and asks again, up to three times, or cuts the sentence:

- Praise for having an idea, emoji, a second question, pet names, guilt, and promises like "let me look that up".
- Jokes about its own battery and code, which is what a small model falls back on, and jokes about you.
- Its own examples coming back word for word.
- After a fact, Gemma is asked if that is surely right. If not, Sema says it doesn't know.
- After an opinion, Gemma is asked if every sentence in it is true and makes sense. If not, you get a short opinion that says it is only a gut feeling.
- "Did you finish it?" always goes to the saved facts, never to the playful side.
- Words that sound like a job but aren't an order get a second look, so "I'm supposed to be cleaning the garage" starts nothing.
- Wander off while a question is open, and Sema plays along and then brings the question back, once.

**The app answers itself** where a small model gave in, argued or made something up: how many projects there are, "you told me it was done", "what did I tell you last month", what broke and what comes next when a step is stuck, and whether a build can be installed.

**Written by hand** (`SmallTalk.kt`, and `yesAnd` in `Moods.kt`): hello, thanks, good night, "I'm bored", jokes, app ideas, and the pushback on five ideas that come up a lot. Gemma's own jokes weren't funny. Say yes to one of the ideas and Sema starts on it. Someone who talks about hurting themselves always gets the same plain words and a number to call.

### Questions before a plan

The app decides what to ask about and when it is enough (`Interview.next`). Gemma finds the words.

- **New app:** at most three. What it's for (only if you didn't say), then the last time it really happened, then one choice about the first screen. Say more up front and you get fewer. A full description gets none.
- **Change:** none when it's clear, one when it only says that something feels bad.
- **"Just build it"** ends the questions, typed or tapped.
- **A catch the app knows** (strangers on day one, sign-up walls, ads, hourly reminders, posting everything) is said out loud before the last question. Gemma alone sees a catch everywhere or nowhere.
- Your words and every answer go to the planner untouched, in `Job.ask`, `Job.answers` and `Job.asked`.

A new project gets its name once you've said what it's for. "Call it Trip Stuff" changes it. A name has to be short and made of your own words, or the app cuts one from what you said.

`TalkCheck` and `VoiceCheck` run all of this against the real model on GitHub (the Talk workflow) and print every reply, to be read by a person. `TalkCheck.freshTalks` were never used to change anything, so the score of their first run is the honest one. When you tune on one, move it to the others and write a new one.

Engine: llama.cpp `b13729`, the official Android build, on the processor only. That took the least memory on the Fold 8 (1.5 to 1.6 GB, 27 to 34 tokens per second, see [docs/fold8-test-results.md](../docs/fold8-test-results.md)). The model loads when you start typing and leaves memory after five quiet minutes. If Android closes it, the app stays open and loads it again.

Model: [google/gemma-4-E2B-it-qat-q4_0-gguf](https://huggingface.co/google/gemma-4-E2B-it-qat-q4_0-gguf), Apache 2.0, no account needed.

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
7. **Settings:** dark, light or match the phone (dark at first), who does the work, and switches that show the hot, low battery, offline and stuck screens.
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

- **The key is not on GitHub, and never goes there:** not in a file, a secret, a log, a cache or an artifact. Claude keeps it in the project's private files and signs there.
- GitHub builds the app **without a signature** and puts it on the `app-unsigned` branch, with its checksum and commit. Android refuses to install that file as it is.
- Claude takes that file, checks the checksum, signs it and hands it to Emilio.

**Antigravity:** a build that you sign with another key can't install over his. Android will say that the app is not installed, and removing the old one to make room deletes his data and the 3.3 GB model. For a build he should try, push your branch and leave a note in [docs/HANDOFF.md](../docs/HANDOFF.md). To test your own next to his, change `applicationId`.

The app installs as `com.emilioeh.semachorus.preview`. The font is Inter, under the Open Font License (`INTER-LICENSE.txt`).
