# One real change, start to finish, on the Fold

Plan, December 31, 2026. Nothing in here is built yet. The way of working it moves to the phone is the night shift (`docs/night-shift.md`, code in `trial/night/`).

**The goal:** Emilio writes one wish for Cudo in Sema Chorus. The models on his Fold do all the thinking. GitHub's free computers build the app and try it out. He gets a build to install, with pictures, and nothing reaches Cudo's main without his yes.

## Who does what

| Step | Where | What it is |
|---|---|---|
| The wish, the chat, the yes at the end | Phone | The app he already has |
| 1. Draw the map of the app | GitHub | Code uses every button of today's app and notes which lines run. Once for each version of Cudo, so it can be made ahead |
| 2. Point at the place | Phone, Qwen3.5 9B | One question, about 640 tokens to write |
| 3a. Plan the steps | Phone, Qwen3.5 9B | One answer, about 3,500 tokens with thinking. Left out when Claude or another app made the plan ("Plan for Sema") |
| 3b. Write each step | Phone, Qwen3.5 9B when the plan comes from outside, else Spark X2.6 4B | One answer for each step: that place of the file, written anew. 100 to 650 tokens, no thinking first |
| 4. Put it in, build it, do the touch in the old and the new app | GitHub | Code only |
| 5. Look at what is different and judge it | Phone, Qwen3.5 9B | About 9 small questions, together about 340 tokens to write |
| 6. The app's own tests, and everything else in the app tried once more | GitHub | Code only |
| When something is wrong: find the reason | Phone, Qwen3.5 9B, then Spark again | Why, where, and what to change there. That becomes one more step |
| 7. Judge all of that | Phone, Qwen3.5 9B | About 10 to 40 small questions |
| 8. A signed-off build, pictures of before and after | GitHub, then phone | He installs it or says no |

Steps 3b to 5 go round until it is right: up to four rounds for a plan, up to three plans. If none is right, he hears that, and sees the closest one.

## The short way there: the phone is the model

All of the way of working is Python that has been tested for days. Writing it again in Kotlin would take long, and its score would start at zero again. So the first version keeps it where it is:

- A job on GitHub runs `trial/night/` **as it was scored**.
- Where that code now asks a model on the same computer, it puts the question in a file on a `chorus/bench-...` branch and waits.
- The phone sees the question, hands it to its own model, and puts the answer back.

The phone runs **llama-server**, the same program, version (b13729) and model files as in the tests. The Sema Test app already carries it (`Tool.SERVER` in `speedtest/.../Plan.kt`) and starts the engine inside the app, which the AI chip needs. So a question is one block of JSON that goes in and one that comes out. Inside, Qwen answers in a fixed form with a limit on its thinking, and Spark answers in plain code. The engine that the chat uses (`talk.cpp`) can do neither of those two, so don't use it for this.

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

Token counts are from the runs of December 31 in which Sema planned for itself (text box, group box). GitHub's times are from the same day. The Fold's speeds are measured for Qwen (2,000 read and 12 written a second). Spark ran on his Fold for the first time that same day: about 2,000 read and 23 to 26 written a second on the AI chip, loaded in 3.3 seconds, 1 GB of memory free at the fullest with many other apps open. That test stopped for heat before its real question, after speed tests in a row without breaks.

**With a plan from outside, only Qwen was needed so far.** The five right map pills were all written by Qwen 9B (a mistake in our code had both writers be the checker's model). Worked out from those runs, one change of that size is 4 to 13 minutes of thinking on the Fold and a guessed 8 to 12 minutes on GitHub, so about 15 to 25 minutes before any breaks for heat.

| | Thinking on the phone | Building and trying on GitHub |
|---|---|---|
| Start | | 1 min |
| Map | | about 5 min, or nothing when it is there already |
| Point at the place | 1 min | |
| Plan (left out when it comes from outside) | 5 min | |
| Each round: write the steps, build, try, judge | 1 to 3 min | 1.5 min |
| The last check | 1 min | about 5 min |

Loading a model takes extra time at every change of turns, and nobody has timed that on the phone. With 20 to 30 seconds a turn:

- **Right on the first go:** about 20 to 25 minutes, with a plan from outside about 15.
- **Three rounds:** about 35 minutes.
- **All three plans, four rounds each:** well over an hour. After that Sema should say that it couldn't do it, and show how far it got.

On test computers, thinking and building together, a finished change took 14 to 65 minutes.

## What nobody knows yet

1. **Do both models give right answers on the AI chip to questions of this size?** Qwen3.5 had a fault there until shared memory was turned off.
2. ~~If Spark is needed at all when the plan comes from outside.~~ No: on a computer the same job took 18 minutes with Spark and Qwen in turns, and 14 with Qwen alone (one run each).
3. **Heat.** Ten minutes of steady work brought Qwen to "very hot". Here the phone rests while GitHub builds, about a third of the time.
4. **How long loading takes.** Two to four loads for each round.
5. **If Android lets the app work for half an hour** with the screen off.
6. **How good the way of working is on changes it has never seen.** The score on the three locked changes comes first.

## The test on his Fold

`speedtest/` with `-Pspark=1` builds its own small app. Qwen gets the six questions of one whole change (the four steps of the map pill, finding a reason, mending), as the bench asks them, with at least 30 seconds of rest between them, as when GitHub builds. When the phone gets very hot, it rests until it has cooled down. At Android's "critical" level, or 43 °C at the battery, the test stops. Code checks every answer: as many pieces as asked for, the same brackets as the old place, the names that the step gives. If Spark's file is there from the first test, it gets the same questions afterwards. The first version began with speed tests in a row and the processor at full load, and was too hot before the question that mattered.

## In what order

1. Score the way of working on the three locked changes (night shift).
2. The test on his Fold. It can go to him at any time, it doesn't wait for 1.
3. The bridge, tried first with a computer that plays the phone.
4. The bridge in the app, on his Fold, with **one real wish that he picks**. The result is a build to install. Only if he keeps it does a branch with it go to Cudo.
5. The rest in the app: start it from the chat at night, wake up to it.

## For Emilio to decide

- **His wish would be readable by others.** This repository is public, and so are its job logs. The question to the model contains his wish word for word. For the one test that is fine if he says so. For everyday use the wish should stay on the phone: the bench sends the question with a gap where the wish goes, and the phone fills it in. The answers need the same care, because the models quote him.
- **Writing to the Cudo repository**, even a branch, waits for his yes.
