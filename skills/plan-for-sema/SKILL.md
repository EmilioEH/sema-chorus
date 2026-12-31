---
name: plan-for-sema
description: Plan a change to one of Emilio's Android apps so that Sema can build it. Use when someone says "plan this for Sema" or wants to save usage by letting Sema do the building.
---

# Plan for Sema

Sema is a pair of small AI models that run on a phone. They cost nothing to use, but they get lost easily. You do the short part: find the place, split the work, say how to tell that it worked. Sema does the long part: write it, build it, try it, fix it, as often as it takes.

**You write one file, `job.json`. You don't write the change.** If you catch yourself writing out the finished code, make the change yourself instead, that's cheaper.

## Save usage

1. Read the wish. Read the map of the app if there is one (`trial/night/maps/`, one page: every touch and the lines that run at it). It replaces searching.
2. Open only the 2 to 4 places you need, by line number. Don't read whole files, and don't build the app.
3. Write `job.json`. Stop.

## What Sema can do (measured on Cudo, December 31, 2026)

- Write one small change of 1 to 30 lines well, when it sees the right place and is told the names to use.
- Follow line numbers. Fix a build error when it names the line.
- It can't find a place by searching, keep more than about 200 lines of code in mind, or notice by itself that something is missing. Left alone with a wish that needed four pieces in two files, one model got it wrong in 30 of 30 tries.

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
- One step is one place in one file. `lines` may name two places in it: `"120-148, 610-624"`. At most 80 lines.
- Name things exactly: the function, the setting's key, the icon, the color. If the app has done the same kind of thing before, point there with `also` and say "do it like X".
- Say what must stay. Say it when a size must not be fixed or must not fill the screen.
- Imports are added by themselves. Never mention them.

**Tests.** You write them before the work starts. Code runs them in the real app. Sema sees what fails, in your words, and can't change them. 3 to 7 tests, and each one must fail today or guard something that could break.

`do` is what someone does, from a fresh start on the small cover screen with a board open:
`{"do":"tap","target":"b1"}` · `double_tap` · `long_press` · `{"do":"drag","target":"t1","from":"bottom right","dx":40,"dy":0}` (without `from`: the whole thing) · `{"do":"type","target":"Name","text":"Trip"}` · `scroll` (`"direction":"down"`) · `back` · `reopen` (closes and opens the app) · `fold` · `unfold` (the big screen)

`target` is a label on the screen or a thing on the test board: `f1` a frame, `b1` and `b2` boxes, `s1` a sticky, `t1` a text, `p1` a photo. The map's line "On the board" says if `b1` and `b2` are a group. A button that doesn't exist yet: use the label that you gave it in the step.

`then` is what has to be true at the end:

| Line | True when |
|---|---|
| `{"see":"Lock"}` | it's on the screen, not covered and not cut off. Can add `max_w`, `max_h`, `min_w`, `min_h` (the small screen is 416 by 657, the big one 711 by 942), `clear_of: ["Undo"]`, `enabled`, `selected` |
| `{"gone":"Delete"}` | it isn't there |
| `{"saved":"t1.fontSize","is":22}` | the app saved that. Or `"now":"more"`, `"less"`, `"the same"`: compared with right before the last touch. Works for `x y w h fontSize text title` and for a setting's key |
| `{"box_around":["b1","b2"]}` | one box is drawn around both together. `no_box_around` is the opposite |
| `{"like_before":true}` | everything goes exactly as in today's app |

**Tests that only ask if something exists are not enough.** A model once made something small that filled the whole screen, and every "is it there" test was happy. So for anything new on the screen:
1. how big it may be (`max_w`, `max_h`) and what it must not cover (`clear_of`),
2. that it does its job, and that there is a way back,
3. on the small and on the big screen,
4. if he said remember or stay: the same after `reopen`,
5. one `like_before` for the closest thing that must not change.

## Two real cases

- **Worked:** "The handles on a text box should make it wider, not make the text bigger." One place, 6 lines, no new names. See [example/job.json](example/job.json). Without any plan, Sema got this right twice out of two, in about 10 minutes.
- **Didn't work:** the same wish, when Sema wrote its own math for the new size. It worked the size out from the size it already had, so the box grew again at every small move of the finger: 81,930 wide. Its first check, a short pull, looked fine. Two lessons. When the code already has the right value, name it in the step. And test the far end too, not only the easy case.
- **Goes wrong most often:** changes made of several pieces. Sema writes each piece well, but they don't fit together: one uses a name that the other never made. So decide the names and who keeps the state, and say them again in every step that uses them.

## Before you hand it over

- Is every line number from the commit you name?
- Could someone who sees only one step, and nothing else, write it?
- Would the tests catch an app that builds and does nothing?
