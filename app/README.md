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
| `ui/` | The screens. They never talk to a `Brain` |

**To connect real models,** write another class that implements `Brain` and hand it to `ChorusModel`. The Director already runs one thing at a time, because a 9B coder and a talking model can't stay loaded together on the Fold 8. Your message waits for the running step, or stops it if you tap "Answer now". A stopped step starts over.

## Decided by Emilio

The locked decisions in [docs/ui-research](../docs/ui-research/README.md), and on December 28: the chat slides up from the bar, opens beside the work when unfolded, and pulls up for the whole history. Quiet dividers. Plan and Tasks are one tab.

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

## Building and testing

Every push runs `.github/workflows/app.yml`:

- builds the app and runs the tests of the whole flow,
- draws every screen at the Fold 8's sizes, onto the `app-shots` branch,
- walks through the app on an emulator with the Fold 8's two screen sizes, folding on the way, onto the `app-walk` branch.

The app installs as `com.emilioeh.semachorus.preview`. Each build has a new signing key, so uninstall the old one before you install a newer one.

The font is Inter, under the Open Font License (`INTER-LICENSE.txt`).
