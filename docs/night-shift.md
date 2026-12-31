# The night shift: how small models change a real app

Emilio asks for one change to Cudo in a sentence. A series of small models and plain code works on it alone until it holds.
This page says how it works, what it scored, and how it moves into the Sema Chorus app. Code: `trial/night/`.

## Who does what

| Step | Who | Why |
|---|---|---|
| Find code, show whole functions, fix imports, refuse broken edits | code (`repo.py`, `kt.py`) | always the same answer |
| Draw a map of the app: do everything once in the app as it is, and note which of its lines run at each touch (JaCoCo) | code (`atlas.py`, `android/NightTrace.kt`) | always the same answer |
| Which touch, or which part of the screen, does he mean? | Qwen3.5 9B, one question (`atlas.pick`) | judgment |
| Write the whole change in one go, up to five versions | Spark X2.6 4B, with the code of that place in front of it, no tools (`draft.py`) | judgment |
| Put it in, build it, do only that touch in both versions of the app (half a minute), and say what is odd | code (`draft.py`, `tour.run(only=...)`) | always the same answer |
| Look up how this app was changed before | code (`examples.py`), over the app's own git history | facts |
| When no version holds: read, plan, edit step by step | Spark X2.6 4B, thinking on (`coder.py`) | judgment |
| Compile, old tests | code | always the same answer |
| Use the app: press every button, drag everything, write in every box, unfold, close and open again, in the app before and after the change | code (`tour.py`, `android/NightHandsTest.kt`) | always the same answer |
| Say what went differently in plain words ("it does NOT stay like that") | code (`tour.py`) | a small model gets this wrong from raw screens |
| Is each of his sentences there now? Is anything lost? | Qwen3.5 9B, no thinking, one small question at a time, most of three answers (`tester.py`) | judgment |
| Send complaints back, start over fresh, keep the best try | code (`series.py`) | always the same answer |

The checker never sees the code or the hidden tests, and the coder never sees the hidden tests.

## What we learned

- The first tries failed because nothing told the model that a button was missing. All old tests passed either way. The tour fixes that.
- Letting a small model drive the app costs hours and it gets lost. Code does it in 3 to 5 minutes and misses nothing it was told to press.
- A small model judges well when the question is small and the facts are already worded. "It gets wider (150 -> 190), letters stay 22" works, "w: 150 -> 190" doesn't.
- Say what is there, not what isn't. "It draws only one box, around b1 and b2" is judged right every time, "no box around b1, no box around b2" isn't. The verdict is "it works" or "it fails": with yes and no, Qwen described a good change rightly and then said no.
- When the answers about his sentences and the answers about the differences don't fit together, the ones that said no are asked again, up to seven times.
- A model that has written its plan still likes to reread. Code compiles after its edits (20 seconds) and says which function lacks the new parameter, and that Check comes next.
- Spark's effort setting sits at the top of its prompt. Changing it halfway makes it reread everything, so it stays the same within one conversation.
- Passing the hidden tests isn't the same as right. One map pill passed 5 of 5 and filled the whole screen. So the tour also measures: does something new lie over his board, and do the new words fit in their place ("he only reads "Ma"")?
- Spark often knows the fix and then reads once more. After a few looks the only thing it can answer with is an edit. When code can name the lines, one look is enough, code reminds it of the lines it forgot, and checks again by itself.
- It also goes in circles: too wide, too narrow, too wide. Code refuses an edit that brings back what the last check complained about.
- For wishes about Cudo's own helper a stand-in answers at once with made-up names. Then the tour can see when the helper is asked and where its answer goes.
- Free GitHub computers read about 100 times slower than the Fold's AI chip did with Qwen. 100 minutes there are roughly 10 on the phone (an estimate). Spark on the Fold: about 2,000 read and 23 to 26 written a second.
- On the phone the model file has to be Q4_0. The same file is also the fastest on a computer.

- **The map changed everything.** Without it Spark spent most of its hours looking for the place, and often picked a wrong one. With it the 28 lines that size a text box are the first thing it reads, out of 30,000. Six tries without the map (GitHub, Dec 30): one finished, five were still at it after three and a half hours. With the map and whole versions: two versions of the text box, both 4 of 4, written in the first 10 minutes (one run on a faster computer, a tuning job).
- What a touch runs that few other touches run is the place. Rare counts more than long. Drawing is a case of its own: the lines that begin to draw at that touch.
- A 4B model that has to mend its own math goes in circles for half an hour. The same model writes a right version from scratch in three minutes. So fresh versions beat long repairs, as long as code can try each one fast.
- Two versions, written apart, that do the very same in the app are a strong sign. The checker only has to look at one of them.
- Models like to repeat the lines that come after the ones they replace. Code sees that and leaves them out.
- The checker needs normal things said out loud. It called a right text box wrong because words wrap in a narrow box, until the tour said that this is how text works.

- **How a small model has to answer matters a lot** (December 31, the map pill, planned by a fresh Claude). As edits in JSON with line numbers, Spark 4B writing: 0 of 5, stuck in step 1 of 4 for 38 minutes. As "write this one place of the file anew", in one plain block of code and without thinking first: all four steps built on the first answer, 6 minutes. **But the model had changed too:** since 4:47 AM a mistake in `series.py` gave every step of a planned job to Qwen 9B, whatever the job said. So this is Qwen's result. **With the mistake fixed, Spark first and Qwen after three failed goes** (one run): 5 of 5 too, in 18 minutes instead of 14. Spark got step 1, the biggest, wrong three times with names that don't exist, and Qwen wrote it. Steps 2 to 4 were right at Spark's first go. So for a planned job Qwen alone is enough and simpler: one model in memory, no turns.
- Every answer from a clean page. With its own wrong answer in front of it, a small model writes the same thing again. When only a few lines don't build, it gets just those lines.
- Code compares the step with the new code: names in quotes, calls, icons and sizes that the step names have to be in it, and what the step says not to use may not be in it. What is missing becomes a small step on top of the code so far.
- Code shows how the app already writes the things a step names (Row, Icon, the setting). That stops invented functions.
- The bigger model is good at reasons. Told "144 wide, it should be 110 at most" it named the very line, in a file of 170.
- Tests written before the work have to be tried on a right version first. Three of the planner's seven tests said no to a right pill, because of our own test code.

- **Sema can plan for itself, with the same rules a bigger planner gets** (December 31). Qwen 9B sees the code of the place, says first what happens there today, and then writes one to six steps. Often one is enough.
- Asked to correct a plan, Qwen forgets a step that was fine. So code names the one bad step, and only that one is written again.
- Code puts the steps in an order that builds: what is made comes before what uses it.
- "Wrap these 100 lines in an if" is too much for a 4B model. Code turns it into new lines in front, which end with `return`.
- A line that the plan has written out goes in by code. No model needed.
- The app is tried after every step, and the work stops when the wish is there. A step too many breaks more than it helps.
- What can be tapped needs words that say what the tap does. A folded map that called itself "Fold map" worked, and was still wrong.

## Scores

**Frozen on December 31, 9:50 AM (Texas), with the code of commit aaab4d8.** Run `unseen-1` is the one try at the three locked changes. Whatever comes out is the score.

Self-planned (Qwen plans, Spark writes, tuning jobs, one run each unless it says more): group box 3 of 3 (from a plan made one run earlier), text box 4 of 4 in 20 minutes on its first plan. Map pill: folds and is remembered, but 2 of 5. Blank name, four files: not right yet.

Planned map pill (a tuning job, and the skill was written after seeing it fail, so not a fair score): first full try 0 of 5; after the change above, with Qwen 9B writing (not Spark, see above), five clean starts, all 5 of 5: 14 minutes on one computer, 19, 26, 36 and 65 minutes on GitHub's slower ones.

The checker on versions we know (tuning jobs, Dec 30, so not a fair score): text box 8 of 8 and the real map pill 4 of 4 with the last wording, group box 9 of 9 and broken map pills 7 of 7 one wording earlier, blank name 0 of 3 (no helper on the test phone).

Hidden tests that no model sees. Tuning jobs are the ones we improve on, so only the unseen jobs are a fair score.
Kept unseen until the end: `cudo-frame-fill`, `cudo-font-search`, `cudo-double-line`.

See the notes on the `results` branch under `night/`.

## Moving it into the app

The phone thinks, GitHub builds. The phone can't compile an Android app.

1. A workflow in the app's own repository takes a branch, compiles it, runs its tests and the tour against the branch's starting point, and leaves the result as one JSON file.
2. In Sema Chorus the coder's tools (`Grep`, `Read`, `Edit`, `Check`, `Finish`, `Past`) work on the copy of the code on the phone. `Check` pushes the branch and waits for that file.
3. The series keeps its place on disk after every step, so it can go on after a pause, a call or a hot phone.
4. Spark (2.4 GB) and Qwen 9B (5.4 GB) take turns in memory. The checker is needed once per finished try.
5. He gets one message when a change holds, with the build to install, and nothing is merged without his word.

## A bigger model on GitHub's computers: on hold

Emilio asked on December 31 if GitHub's free computers could run a bigger open model that does the building, and then had second thoughts, so nothing was measured. What was found by reading, for whoever picks it up:

- Best candidate: **Qwen4-35B-A3B** (December 2026, Apache 2.0, 3 billion of its 35 are used at a time). The file `ISTA-DASLab/Qwen4-35B-A3B-GSQ-RCO-GGUF`, IQ2_S, is 13.4 GB, plus a word table of 21.8 GB that is read from the disk. Our engine (b13729) knows it. It needs about 12 GB of the 16 GB, so Cudo can't be built beside it.
- Second: gpt-oss-20b, 11.6 GB.
- `trial/night/big.py` asks a model the text box question and says if it loads, how fast it is and if the edits fit. `trial/night/big.yml.off` is the job for it, switched off.
