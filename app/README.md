# The app

The complete Sema Chorus interface as a native Android app. **The AI is faked.** Replies, projects and builds are sample data, and every screen says so. It asks for no permissions, not even internet.

Emilio asked for this on December 28, 2026: build the full UI now and fake the AI replies while the models are still being tested.

## How it fits together

| Part | What it does |
|---|---|
| `World.kt` | Everything the app knows, as one value that can be saved and restored |
| `Director.kt` | Runs the work: what comes next, when to stop, what waits for Emilio |
| `ai/Brain.kt` | The only door to an AI: `reply`, `firstQuestion`, `plan` and `work` |
| `ai/SampleBrain.kt`, `ai/SampleWorld.kt` | The fake AI and the sample projects |
| `ChorusModel.kt` | Where you are and what you typed. It outlives folding and closing the app |
| `ui/` | The screens. They never talk to a `Brain`. `Home.kt` has the three pages and the floating bar, `Pearl.kt` draws Sema |

**To connect real models,** write another class that implements `Brain` and hand it to `ChorusModel`. The Director already runs one thing at a time, because a 9B coder and a talking model can't stay loaded together on the Fold 8. Your message waits for the running step, or stops it if you tap "Answer now". A stopped step starts over.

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

The app installs as `com.emilioeh.semachorus.preview`. Each build has a new signing key, so uninstall the old one before you install a newer one.

The font is Inter, under the Open Font License (`INTER-LICENSE.txt`).
