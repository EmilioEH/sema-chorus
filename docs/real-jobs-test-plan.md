# Real jobs test plan

**December 28, 2026.** Written by Claude for Antigravity, on Emilio's go-ahead. It adds to `docs/model-tests-plan.md`.

**Why:** Emilio wants the trial to test what he does most. He mostly asks for one change to an Android app that already exists, often in under 20 words. The 16 jobs in `trial/tasks/` are 9 web apps and 7 plain Kotlin jobs, 6 of them start from nothing, and their requests run 131 to 475 words.

**What it should answer**

1. Does a team of different models beat the best single model on this kind of work?
2. Does a checker that runs the app catch more mistakes than one that only reads the code?

## 1. The jobs

Eleven come from real changes in Emilio's two public apps, [Cudo](https://github.com/EmilioEH/cudo) and [Vox Motif](https://github.com/EmilioEH/voice-notes). One is a new app. Start each job from the commit just before the change. The change itself is one right answer, not the only one.

The requests below are new wording in Emilio's style, not quotes. Give the models exactly these words, with no extra details.

| # | Job | Kind | Request | Change (start one commit earlier) |
|---|---|---|---|---|
| 1 | cudo-map-pill | Change a screen | Can the little map fold into a small pill? Remember if I folded it | cudo `4aeca52` |
| 2 | cudo-frame-fill | Change a screen | New frames shouldn't have a background color. Add a few light colors I can pick for it | cudo `a567e1b` |
| 3 | cudo-group-box | Change a screen | When I pick a group just show one box around it, not one on every item | cudo `a8d6776` |
| 4 | vox-todo-count | Change a screen | When I filter to-dos to one person, say how many are theirs | voice-notes `007131b` |
| 5 | cudo-blank-name | Small feature | If I clear a frame's name the helper should name it again | cudo `ca5eb80` |
| 6 | vox-todo-date | Small feature | Some to-dos have no date. Let me set one | voice-notes `268b69b` |
| 7 | cudo-double-line | Fix | Why are there two lines after the mode button in the bottom bar | cudo `2d2851b` |
| 8 | vox-wrong-day | Fix | I left the app open overnight and yesterday's recordings still say today | voice-notes `4dde5f6` |
| 9 | vox-undo-message | Fix | If I do two things fast the undo message is still about the first one | voice-notes `35270a1` |
| 10 | cudo-text-box | Change behavior | The handles on a text box should make it wider, not make the text bigger | cudo `113ede5` |
| 11 | cudo-font-search | Change behavior | Show the built in fonts first when I search fonts | cudo `e083f7e` |
| 12 | new-dinner-picker | New app | Make me an app where I type in dinners and it picks one for me. Don't pick the same one twice in a row | empty Android project |

Report job 12 on its own line and leave it out of the average, because Emilio seldom starts from nothing.

**Setting them up**

- Fetch the apps by commit id during the run. Don't copy their code into this repo.
- Remove `.git` and everything newer than the starting commit, so the answer can't be found.
- Before a job counts, prove three things: the starting code fails the hidden checks, the real change passes them, and the app's existing tests pass on both.
- Swap out any job that can't pass that proof, and write down why. Claude chose these by reading the code and has not built or run any of them.

**Hidden checks**

- Check only what the request asks for, plus "the old things still work". Never require a name, label or place that the request doesn't give.
- Several designs can be right. For job 6, any clear way to set a date passes if the date is saved and the to-do moves to the right group.
- Don't reuse the apps' own new tests as they are. Some call functions that only exist after the change, so a different right answer would not compile.
- Job 8 needs a way to set the day in a test. Add that to the starting copy for every model.
- Jobs 1, 3 and 7 are about looks. Where a test can't decide, save before and after pictures at both Fold 8 screen sizes and let a person judge them without seeing which model made them.

## 2. Changes the trial needs first

**Let the models look things up.** Today the trial shows a model the project's files up to 30,000 characters. These apps hold about 260,000 to 1,350,000, and one file alone can pass 100,000. So give every model the same three tools:

- list the files
- search the code for words
- open part of a file

Changes must also be possible without rewriting a whole file. Count reading against the budget as now. Finding the right place is part of the test, so don't name the files in the request.

**Build the real app.** Both apps already test screens on a normal computer with Robolectric, without an emulator. Reuse that. `./gradlew testDebugUnitTest` is the starting point.

**Time one job first.** Run one job once with one model, and tell Emilio how long it took before you start more.

## 3. The checker that runs the app

Today the checker reads the code and decides. In the last trial it never failed a step, and no run got a job fully right.

The new checker works in this order:

1. **Write the checks from the request alone.** Three to six short lines, before it sees any code. For job 10: "Dragging a handle makes the box wider", "The text stays the same size", "Long text wraps", "Photos still resize as before".
2. **Use the app.** The trial opens the screen and lists what is on it in words. The checker replies with one action at a time: tap, type, drag, scroll, go back, close and reopen, or switch between folded and open. Allow at most 25 actions.
3. **Give a result for each check:** works, broken or couldn't check, with what the screen showed. "Broken" with no evidence doesn't count.
4. **Run the app's existing tests.** The trial does this, not the model.
5. **Send broken checks back to the builder,** at most twice. Then run every check again.

"Couldn't check" must show in the report. It never counts as working.

**The single model gets the same app tools.** Otherwise a win for the team could just mean it had better tools.

### Testing the checker on its own

For every job, prepare:

- one right version
- the starting version, where nothing was done
- two versions with one planted mistake each: one misses part of the request, and one breaks something that used to work

Run each model twice on the same versions: once only reading the code, once running the app.

- A catch counts only if it names the mistake that is really there. The current test counts any complaint.
- Report mistakes caught, false alarms on right versions, "couldn't check", and tokens used.
- **Suggested bar:** use the app-running checker if it catches at least 20 points more mistakes and gives a false alarm on no more than 1 in 10 right versions. Emilio can change this bar.

## 4. The order

1. **Let round 1A finish.** It is a warm-up. Drop a model only if it is clearly behind (more than about 17 points on the build jobs).
2. **Set up the 12 jobs,** the look-up tools and the app-running checker. Prove the jobs.
3. **Round 1 on the new jobs:** plan, build and check, each alone. This picks the best model for each step.
4. **Round 2:** each model alone, then as a team of itself.
5. **Round 3:** the best planner, builder and checker together, against the best result of round 2. Run it even if the teams lose round 2.

**Rules for a fair result**

- Same requests, tools and token budget for both sides. Report time and model swaps too, because the phone has to load one model at a time.
- Three repeats per job for any result that picks a winner. One repeat is fine for finding problems.
- Only use models that passed on the real Fold 8, in the same file they passed with. SmolSwarm-9B has no Fold 8 result yet.
- Main number: jobs fully right. Second: average checks passed. Also show results for each kind of job.
- Work out the likely range from the new runs. If it includes zero, call it a tie.
- On a tie, the app starts with one model, because that is simpler and needs no swapping.
- If nobody gets a job fully right, say so plainly. Then the next step is easier jobs or better tools, not picking a winner.

**Not tested yet:** screenshots. Emilio often sends one, and the trial has no pictures. Add that later as its own test.

## 5. Before long runs

Tell Emilio how many runs there are and about how long they take, and wait for his yes. Write results in `docs/` and update `docs/HANDOFF.md`.
