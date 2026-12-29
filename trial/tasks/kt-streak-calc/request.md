In `Streaks.kt` (package `habits`), keep `isWeekend(day: Int): Boolean` working (day 0 is Monday, so days `5` and `6` mod 7 are Saturday and Sunday).

Add these two functions using integer day numbers (`0, 1, 2, ...`):

1. `fun currentStreak(completedDays: Set<Int>, today: Int, pauseWeekends: Boolean = false): Int`
   - Counts consecutive completed days ending at `today`, ignoring any days greater than `today`.
   - When `today` is not completed yet, return `0` **unless** `pauseWeekends` is true and `today` is a weekend day (in which case walk back past the weekend without breaking or adding to the count).
   - When `pauseWeekends` is true, missed Saturday/Sunday days neither break the streak nor add to the streak count; *completed* weekend days **do** add `1` to the streak.
   - Ignore negative days. Return `0` for empty input or `today < 0`.

2. `fun longestStreak(completedDays: List<Int>, pauseWeekends: Boolean = false): Int`
   - Accepts unsorted lists with possible duplicates (ignore negative days).
   - Finds the longest streak anywhere in the history using the same weekend rules as `currentStreak`.
   - Return `0` for empty input.
