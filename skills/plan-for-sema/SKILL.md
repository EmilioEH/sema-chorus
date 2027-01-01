---
name: plan-for-sema
description: Plan a change to one of Emilio's Android apps so that Sema can build it. Use when someone says "plan this for Sema" or wants to save usage by letting Sema do the building.
---

# Plan for Sema

Sema is a pair of small AI models that run on a phone. They cost nothing to use, but they get lost easily. You do the short part: find the place, split the work, say how to tell that it worked. Sema does the long part: write it, build it, try it, fix it, as often as it takes.

**You write one file, `job.json`. You don't write the change.** If you catch yourself writing out the finished code, make the change yourself instead, that's cheaper.

## Save usage

1. Read the wish. Read the map of the app if there is one (`/mnt/project-files/maps/`, one page for each version: every touch and the lines that run at it). It replaces searching.
2. Open only the 2 to 4 places you need, by line number. Don't read whole files, and don't build the app.
3. Write `job.json`. Stop.

## What Sema can do (measured on Cudo, December 31, 2026)

- Write one small change of 1 to 30 lines well, when it sees the right place and is told the names to use.
- Follow line numbers. Fix a build error when it names the line.
- It can't find a place by searching, keep more than about 200 lines of code in mind, or notice by itself that something is missing. Left alone with a bigger wish it nearly always fails.
- With a plan like the ones below, a change in 4 steps over two files (fold the small map into a pill, and remember it) came out right in 5 of 5 clean starts, 14 minutes on one computer and 19 to 65 on slower ones. We worked on Sema with this very change, so expect less from a new one.
- A change in one place it can now often plan for itself. Hand over the ones with several pieces.

## job.json

```json
{
  "wish": "his words, unchanged",
  "repo": "EmilioEH/cudo", "commit": "the version your line numbers are from",
  "steps": [
    {
      "goal": "one sentence: what is different after this step",
      "file": "app/src/main/java/.../Item.kt",
      "lines": "467-494",
      "change": "2 to 5 sentences: what to change there and how, with the real names from the code",
      "also": ["names of functions or classes it must see to write this, at most 3"]
    }
  ],
  "tests": [ { "name": "in plain words", "do": [ ], "then": [ ] } ]
}
```

**Steps**
- 1 to 5 steps, in an order in which the app still builds after each one. What others use comes first.
- One step is about one thing in one file. `lines` may name up to four places in that file, for example where a setting gets its key, is read and is used: `"120-148, 610-624, 987"`. A single line is just its number. At most 80 lines all together. Name only lines that change. What Sema just has to see goes in `also`.
- Best is one place for each step. Steps with three places, and steps that take a lot of old code out, failed most often so far (December 31: "zoom percent" and "menu side", both not finished).
- When something goes away, say its kind and its name, in a sentence of its own: "Take out the constant PREF_X, the onFlip parameter of TopPill, the onFlip argument where TopPill is called, and the DropdownMenuItem "Move menu"." Code does such sentences by itself, no model needed.
- Small things that you know word for word, say word for word, in backticks and in a sentence of their own. Code writes these by itself, so they can't go wrong:
  - "Under PREF_A add `private const val PREF_B = "b"`."
  - "Add a top-level `internal const val STOP = "Stop"`."
  - "Give MyRail a new last parameter `onStop: (() -> Unit)? = null` and pass it to MyStyle as `onStop = onStop`."
  - "Make left a plain `val left = settings.left`."
  - "In the minus button, call `nudge(-1f)` instead of `nudge(-prop.step)`." The old code has to stand in the file only once.
  - "In the when branch Start.Tap, first call `latestTap(x, y)` and then `editor.tap(x, y)` as now."
  - "In the function line of BoardCanvas, add a last parameter `onTap: () -> Unit = {}`." and "In the call of BoardCanvas, add the argument `onTap = { close() }`."
  - "Next to val density, add `val latest by rememberUpdatedState(onTap)`."
- A new function is best as a step of its own: "Right after the three BackHandler lines, add a local function fun boardTapped(x: Float, y: Float). It returns at once when ..., then ...". `lines` are then the lines that it comes after. Sema writes only the new function, and nothing around it can break.
- Say where in words that code can find: "Under X", "Where X is made", "Where MyRail is called", "In MapPill, ...".
- With several places, begin the sentence with the place: "In MapPill, ...". One sentence for one place.
- Name things exactly: the function, the setting's key, the icon, the color. If the app has done the same kind of thing before, point there with `also` and say "do it like X".
- When something is taken out, say what stands there afterwards, not only what goes: "the branch is only `font = fontSize`", not "take the scaling out".
- Say what must stay. Say it when a size must not be fixed or must not fill the screen.
- Imports are added by themselves. Never mention them.

**Tests.** You write them before the work starts. Code runs them in the real app. They run when the last step is in, and again after every repair. After each step before that, code only checks that the app builds. Sema sees what fails, in your words, and can't change them. 3 to 7 tests, and each one must fail today or guard something that could break.

`do` is what someone does, from a fresh start on the small cover screen with a board open:
`{"do":"tap","target":"b1"}` · `double_tap` · `long_press` · `{"do":"drag","target":"t1","from":"bottom right","dx":40,"dy":0}` (without `from`: the whole thing) · `{"do":"type","target":"Name","text":"Trip"}` · `scroll` (`"direction":"down"`) · `back` · `reopen` (closes the app, opens it and opens the same board again) · `fold` · `unfold` (the big screen)

`target` is a label on the screen, in whole words: "Zoom" finds "Zoom 100%, tap for 100%", "Fold" does not find "Unfold". A button is looked for by its spoken description and by its text, a full match wins over a part, and a button wins over plain text. Or it's a thing on the test board: `f1` a frame, `b1` and `b2` boxes, `s1` a sticky, `t1` a text, `p1` a photo. The map's line "On the board" says if `b1` and `b2` are a group. A button that doesn't exist yet: use the label that you gave it in the step.

`then` is what has to be true at the end:

| Line | True when |
|---|---|
| `{"see":"Lock"}` | it's on the screen, not covered and not cut off. Can add `max_w`, `max_h`, `min_w`, `min_h` (the small screen is 416 by 657, the big one 711 by 942), `clear_of: ["Undo"]`, `enabled`, `selected` |
| `{"gone":"Delete"}` | it isn't there |
| `{"saved":"t1.fontSize","is":22}` | the app saved that. Or `"now":"more"`, `"less"`, `"the same"`: compared with right before the last touch. Works for `x y w h fontSize text title` and for a setting's key. A yes/no setting is `true` or `false`, without quotes |
| `{"box_around":["b1","b2"]}` | one box is drawn around both together. `no_box_around` is the opposite |
| `{"like_before":true}` | the same steps save the same, draw the same, and the same old buttons and words are there as in today's app. New buttons, and old ones that moved or shrank for them, are fine |

**Tests that only ask if something exists are not enough.** A new thing can be there and still be far too big, cover something else or do nothing. So for anything new on the screen:
1. how big it may be (`max_w`, `max_h`) and what it must not cover (`clear_of`),
2. that it does its job, and that there is a way back,
3. on the small and on the big screen,
4. if he said remember or stay: the same after `reopen`,
5. one `like_before` for the closest thing that must not change. When your step touches a piece of code with a branch for each kind (`if`, `when`), test one other kind too, pulled bigger and pushed smaller. Small models like to add an `else` there.

## Two real cases

- **Worked:** "The handles on a text box should make it wider, not make the text bigger." One place, 6 lines, no new names. See [example/job.json](example/job.json). Without any plan, Sema got this right twice out of two, in about 10 minutes.
- **Didn't work:** the same wish, when Sema wrote its own math for the new size. It worked the size out from the size it already had, so the box grew again at every small move of the finger: 81,930 wide. Its first check, a short pull, looked fine. Two lessons. When the code already has the right value, name it in the step. And test the far end too, not only the easy case.
- **Goes wrong most often:** changes made of several pieces. Sema writes each piece well, but they don't fit together: one uses a name that the other never made. So decide the names and who keeps the state, and say them again in every step that uses them.

## Before you hand it over

- Is every line number from the commit you name?
- Could someone who sees only one step, and nothing else, write it?
- Would the tests catch an app that builds and does nothing?
