In `Durations.kt` of my timer app, please improve how times are written and read.

1. `fun formatDuration(totalSeconds: Int): String` now always gives `m:ss`. Change it so that from one hour up it gives `h:mm:ss`, like `1:05:09`. Below an hour it stays `m:ss`, like `5:09` and `0:07`. Negative times get a minus in front, like `-0:07`.
2. Add `fun parseDuration(text: String): Int?` that turns what I type into seconds:
   - clock style: `5:09`, `1:05:09`. Minutes and seconds after a colon must have two digits and be below 60. The first number can be anything, so `90:00` is ninety minutes.
   - letters: `1h 5m 9s`, `90m`, `2h`, `45s`, with or without spaces, big or small letters, in the order hours, minutes, seconds, each at most once.
   - a plain number means minutes: `25` is 25 minutes.
   - spaces at the ends do not matter. Anything else gives `null`, also an empty text and negative numbers.
3. Add `fun speakDuration(totalSeconds: Int): String` for the voice: `1 hour 5 minutes`, `1 minute 1 second`, `45 seconds`. Leave out parts that are zero, use the singular for 1, and say `0 seconds` for zero.

Keep `addMinute` working.
