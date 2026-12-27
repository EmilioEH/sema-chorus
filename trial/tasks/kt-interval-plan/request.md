My interval timer only knows a fixed list of phases. I want to write a plan as text and have the timer follow it. Keep the package `intervals` and use these files.

**`Phase.kt`** is already there. Do not change it.

**`PlanParser.kt`**: `fun parsePlan(text: String): PlanResult`, with

```kotlin
sealed interface PlanResult
data class Plan(val phases: List<Phase>) : PlanResult
data class PlanError(val line: Int, val message: String) : PlanResult
```

One thing per line:
- `warm up 5m`, `work 40s`, `rest 1m30s`: a name and then a time. The time is `40s`, `5m` or `1m30s`. The name is everything before it. The kind of phase is `REST` if the name has the word `rest` in it, `WORK` if it has the word `work`, and `OTHER` if not (big or small letters do not matter, whole words only).
- `repeat 3` starts a block and `end` closes it. The lines between are done 3 times. Blocks can be inside other blocks.
- Empty lines and lines that start with `//` are skipped. Spaces at the start of a line do not matter.

Mistakes give a `PlanError` with the line number (starting at 1) of the first mistake and exactly one of these messages: `no time`, `time is zero`, `bad repeat` (the number is missing, not a number, or not 1 to 99), `end without repeat`, `repeat without end` (give the line of the repeat that was never closed; if there are several, the last one), `empty plan` (line 1, when there are no phases at all).

**`PlanClock.kt`**: `class PlanClock(private val phases: List<Phase>)` with
- `val totalSeconds: Int`
- `fun at(second: Int): Moment`, where `data class Moment(val index: Int, val phase: Phase?, val left: Int, val next: Phase?, val done: Boolean)`. `index` is the number of the phase starting at 0, `left` is how many seconds of this phase are left, `next` is the phase after it or null. Second 0 is the start of the first phase. At the exact second where a phase ends, the next one has begun. From the end of the plan on, `done` is true, `index` is the number of phases, `phase` and `next` are null and `left` is 0. A second below 0 counts as 0.
- `fun skipTo(second: Int, by: Int): Int` gives the second to jump to for the buttons. `by = 1` goes to the start of the next phase (or the end of the plan). `by = -1` goes to the start of this phase, but if less than 3 seconds of it have passed, to the start of the one before (never below 0).

**`PlanSummary.kt`**: `fun summary(phases: List<Phase>): String` gives one line like `12 phases, 14:30 in total, 8:00 work, 4:00 rest`. Times are `m:ss`, or `h:mm:ss` from an hour. Leave out the work or rest part when there is none, and write `1 phase` for one.
