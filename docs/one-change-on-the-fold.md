# One real change, start to finish, on the Fold

Plan, December 31, 2026. Nothing in here is built yet. The way of working it moves to the phone is the night shift (`docs/night-shift.md`, code in `trial/night/`).

**The goal:** Emilio writes one wish for Cudo in Sema Chorus. The models on his Fold do all the thinking. GitHub's free computers build the app and try it out. He gets a build to install, with pictures, and nothing reaches Cudo's main without his yes.

## Who does what

| Step | Where | What it is |
|---|---|---|
| The wish, the chat, the yes at the end | Phone | The app he already has |
| 1. Draw the map of the app | GitHub | Code uses every button of today's app and notes which lines run. Once for each version of Cudo, so it can be made ahead |
| 2. Point at the place | Phone, Qwen3.5 9B | One question, about 640 tokens to write |
| 3. Write the whole change | Phone, Spark X2.6 4B | One answer of about 1,900 tokens for each version, thinking included |
| 4. Put it in, build it, do the touch in the old and the new app | GitHub | Code only |
| 5. Look at what is different and judge it | Phone, Qwen3.5 9B | About 9 small questions, together about 340 tokens to write |
| 6. The app's own tests, and everything else in the app tried once more | GitHub | Code only |
| 7. Judge all of that | Phone, Qwen3.5 9B | About 10 to 40 small questions |
| 8. A signed-off build, pictures of before and after | GitHub, then phone | He installs it or says no |

Steps 3 to 5 go round until it is right: up to three rounds for a version, up to five versions.

## The short way there: the phone is the model

All of the way of working is Python that has been tested for days. Writing it again in Kotlin would take long, and its score would start at zero again. So the first version keeps it where it is:

- A job on GitHub runs `trial/night/` **as it was scored**.
- Where that code now asks a model on the same computer, it puts the question in a file on a `chorus/bench-...` branch and waits.
- The phone sees the question, hands it to its own model, and puts the answer back.

The phone runs **llama-server**, the same program, version (b13729) and model files as in the tests. The Sema Test app already carries it (`Tool.SERVER` in `speedtest/.../Plan.kt`) and starts the engine inside the app, which the AI chip needs. So a question is one block of JSON that goes in and one that comes out, with the same answer form and the same limit on thinking. The engine that the chat uses (`talk.cpp`) can do neither of those two, so don't use it for this.

### What the app has to gain

1. **Spark as a second model file** in `ModelStore` (2.4 GB), beside Qwen3.5 9B (5.4 GB), which it has.
2. **llama-server in its own process**, started with the model the question names. Only one model at a time: Qwen alone takes 6.5 GB of the 10.8 GB. The chat model has to be put away too, so the chat waits or answers in between, like the Director does it today.
3. **The bridge:** ask GitHub every few seconds for the next question, answer it, save the answer. Survives a lost connection, a closed app and a restart, because question and answer are files with a number.
4. **Heat and battery:** wait while Android says "severe", stop below 20% unless it's charging. `PhoneHealth` has most of that.
5. **What he sees:** the steps under the pearl in Sema's words, and at the end the build, the pictures and Keep or Not this one.

### What the bench has to gain

1. A workflow that starts on a push to `chorus/bench-*`. The app may already write to `chorus/` branches, so its key needs no new rights as long as it covers this repository. To check.
2. `model.py`: a second way to ask, by file instead of by address. About 60 lines.
3. Several questions at once: the votes of the checker don't depend on each other. That saves waiting.
4. The map of a version of Cudo is kept, so it doesn't get drawn again.

The bench belongs in **this** repository, not in Cudo. Cudo is only read. The first thing written to Cudo is the finished change, on a branch of its own, and only after his yes.

## How long it would take

Token counts are from the text box change (5 versions so far, all with the same kind of answer). GitHub's times are from the runs of December 31. The Fold's speeds are measured for Qwen (2,000 read and 12 written a second). **Spark has never run on his Fold.** The guess is the speed of the other 4B model there, Qwen3.5 4B: 22 written a second.

| | Thinking on the phone | Building and trying on GitHub |
|---|---|---|
| Start | | 1 min |
| Map | | about 5 min, or nothing when it is there already |
| Point at the place | 1 min | |
| Each round: write, build, try, judge | 2.5 min | 1.5 min |
| The last check | 1 to 2 min | about 5 min |

Loading a model takes extra time at every change of turns, and nobody has timed that on the phone. With 20 to 30 seconds a turn:

- **Right on the first go:** about 20 minutes.
- **Three rounds:** about half an hour.
- **All five versions, three rounds each:** over an hour. After that Sema should say that it couldn't do it, and show how far it got.

The slow way (step by step, when no version works) writes ten times as much. It isn't part of the first version on the phone.

## What nobody knows yet

1. **Does Spark give right answers on the AI chip?** Qwen3.5 had a fault there until shared memory was turned off. Spark is built differently and newer.
2. **How fast it is there, and how much memory it takes.** The file is the kind the chip needs (Q4_0).
3. **Heat.** Ten minutes of steady work brought Qwen to "very hot". Here the phone rests while GitHub builds, about a third of the time.
4. **How long loading takes.** Two to four loads for each round.
5. **If Android lets the app work for half an hour** with the screen off.
6. **How good the way of working is on changes it has never seen.** The score on the three locked changes comes first.

## The smallest test that settles 1 to 4

One new entry in **Sema Test** (`speedtest/`), about 10 minutes on his phone, no new kind of app:

1. The usual speed test for Spark: reading, writing, memory, on the AI chip and on the processor.
2. **The real thing:** llama-server with Spark gets the very question of step 3 for the text box change, three times. It notes the seconds and the heat, and code checks if the edits can be used. This also shows if the answer form and the limit on thinking work on the chip.
3. Load Qwen, ask the question of step 2, load Spark again. That times the turns.

He would download 2.4 GB for it, and 5.4 GB for Qwen if Sema Test doesn't have it any more. If Spark fails on the AI chip, the same test shows how it does on the processor. For Qwen3.5 4B that was 18 instead of 22 written a second, so writing would hold up, but reading a question of 5,000 tokens would take most of a minute instead of two seconds.

## In what order

1. Score the way of working on the three locked changes (night shift).
2. The Spark test in Sema Test. It can go to him at any time, it doesn't wait for 1.
3. The bridge, tried first with a computer that plays the phone.
4. The bridge in the app, on his Fold, with **one real wish that he picks**. The result is a build to install. Only if he keeps it does a branch with it go to Cudo.
5. The rest in the app: start it from the chat at night, wake up to it.

## For Emilio to decide

- **His wish would be readable by others.** This repository is public, and so are its job logs. The question to the model contains his wish word for word. For the one test that is fine if he says so. For everyday use the wish should stay on the phone: the bench sends the question with a gap where the wish goes, and the phone fills it in. The answers need the same care, because the models quote him.
- **Writing to the Cudo repository**, even a branch, waits for his yes.
