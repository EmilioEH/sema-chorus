# Can many fresh tries get one real change right?

December 30, 2026. Test by Claude, in `trial/`.

**Short answer:** no. Thirty tries at one real Cudo change, each from the untouched code, and none was right. More tries of the same kind don't look like the way. A guided overnight run still does, see [What this means for Sema](#what-this-means-for-sema).

## The test

- **The change:** "Can the little map fold into a small pill? Remember if I folded it" (`cudo-map-pill`, a change that was really made to Cudo).
- **The model:** Qwen3.5 9B (`Q4_0`), one agent, on GitHub's free computers.
- **15 tries as before.** The model reads the code, changes it, and sees if it compiles and if the old tests pass.
- **15 tries with tests it can run.** The same, and after each change it also hears how eight tests written from the request do. For example: "I tapped every button on and around the little map and it never folded away."
- **Limits per try:** 20,000 tokens written, 150,000 read, three and a half hours.
- **The score:** five hidden tests the model never sees.

The eight tests were proved first. The old Cudo passes 2 of 8 (the two that check nothing was lost). The real change and a second right answer pass 8 of 8. Two broken versions pass 7 of 8.

## What came out

| | As before | With tests it can run |
|---|---|---|
| Tries that count | 15 | 15 |
| Everything right | **0** | **0** |
| Best score | 1 of 5 | 1 of 5 |
| Ended at a limit | 7 | 15 |
| Said "finished" by itself | 6 | 0 |
| Words written, middle try (tokens) | 12,352 | 6,988 |
| Words read, middle try (tokens) | 57,802 | 150,191 |
| Minutes on GitHub's computer, middle try | 157 | 202 |
| Guess for the thinking on the Fold, minutes | 18 | 11 |

The untouched Cudo also scores 1 of 5. So in effect no try got anywhere: 29 kept the one thing that already worked (the Fit button), and one broke it.

Full report: `results` branch, `2026-12-30-many-tries/`.

### 1. Did any try get everything right?

No. The best score was 1 of 5 in both groups, the same as changing nothing.

### 2. Did the runnable tests agree with the hidden tests?

Yes, on every try: both said wrong. That is only half of the proof, because no try was right. The other half comes from the check beforehand, where they passed both right answers.

### 3. Would the model have picked the right try?

There was none to pick. Asked afterwards, without seeing any test result, it called its own work wrong 27 times and right 3 times, and those 3 were wrong too ("yes, 95% sure"). In several tries nothing was left changed, so "wrong" was easy to say there. In others it named the real problem in plain words: "it does not provide a way for the user to manually toggle or 'fold' the map."

### 4. Time and words

A try took from 23 minutes to 3 hours 49 minutes on GitHub's computers, about 3 hours for the middle one. The table has the words.

The Fold numbers are a guess from its measured speeds (reads about 2,100 tokens a second, writes about 12). They leave out building the Android app, which the phone can't do.

### 5. The mistakes that came back

From the changes each try wrote, sorted by hand, with counts from the logs.

1. **It misses what "fold" means (7 of the 15 as before).** It gave the map rounder corners, made it smaller for good, or folded it by itself when the phone is open or a menu is hidden. None of these gave the map a button that folds it.
2. **It rereads and never decides (5 of the 15 with tests never changed a line).** One of these asked for code 77 times in almost three and a half hours. Tests to run made this worse: the middle try without them made changes in 16 of its turns, the middle try with them in 5.
3. **It has the right idea and can't land it (the rest).** It writes a "Fold map" button, but one bracket is missing, or it uses an icon that doesn't exist in Cudo (`ToolIcons.Fold`, `FoldMap`, `FoldCover`). The app doesn't compile, the whole change is undone, and it often sends the same change again.
4. **It forgets the second sentence.** Only 3 of the 30 ever wrote code to remember the choice.

Telling it what is wrong did help it aim: with the tests, most of the ones that changed something wrote a button to fold or open the map. It didn't help it finish.

## What this test can't say

- It is one change and one model. An easier change, or a better model, could come out differently.
- 22 of the 30 tries ended at a limit. More room might help some. It probably would not help the ones that kept rereading the same code.
- Zero of 15 still leaves room for a small chance per try: up to about 18% can't be ruled out for either group (95% limit). For both groups together, up to about 10%.

## What this means for Sema

**Don't build "the same try, again and again, all night".** It needs a right try now and then, and here there was none to find.

**Keep going with the guided night shift** ([how it works](https://github.com/EmilioEH/sema-chorus/blob/claude/night-shift/docs/night-shift.md), branch `claude/night-shift`). It goes after what went wrong here:

| What went wrong here | What should help |
|---|---|
| Misreads the request | Say after every change, in plain words, what the app does now and what is missing |
| Reads for hours and never decides | Make it write a plan after a few looks |
| One bad line throws away a big change | Small changes, kept as soon as they compile |
| Says "done" too early | A second model that judges the running app |

It has already got two other Cudo changes fully right (the group outline, 3 of 3 hidden tests, and the text box, 4 of 4 by its own notes). **It has not solved this one yet.**

An overnight run needs four things:

1. **Tests or a check that knows what "right" means.** The eight tests here were written by Claude, not by the small model. On the phone nobody writes them, so the night shift uses the app before and after the change and tells the differences.
2. **A place that builds Android.** The phone can't. GitHub does it, one build and test round takes minutes.
3. **A stop rule.** When nothing holds by morning, Sema says so and shows what is missing.
4. **Time.** On the Fold the thinking part of one try is a matter of minutes, so a night has room for many guided tries. The speed is measured, the heat over a whole night is not.
