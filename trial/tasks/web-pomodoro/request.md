Make a new offline web app called "Focus Timer" split into `index.html`, `style.css`, and `app.js`.

- Number inputs `<input id="work-min">` (default `25`, range `1..120`) and `<input id="break-min">` (default `5`, range `1..60`).
- Mode indicator `id="mode"` showing `"Work"` or `"Break"` (starts on `"Work"`).
- Countdown display `id="clock"` formatted as `mm:ss` (starts at `25:00`).
- Completed work cycles counter `id="cycles"` showing just the integer count (starts at `0`).
- Buttons:
  - `id="start-pause"`: toggles between `"Start"` and `"Pause"`.
  - `id="reset"`: stops the timer, resets mode to `"Work"` and clock to current `work-min`. Does not erase completed cycles.
  - `id="skip"`: switches immediately between `"Work"` and `"Break"` (stopped, showing the new mode's full duration). Skipping `"Work"` does **not** increment `cycles`.
- When running, each second counts down by 1. When `"Work"` reaches `00:00`, `cycles` increments by 1, mode switches to `"Break"`, and the clock resets to `break-min` (still running). When `"Break"` reaches `00:00`, mode switches back to `"Work"` at `work-min` (still running).
- Changing `work-min` or `break-min` while stopped updates the clock immediately if that mode is active. Clamp invalid/empty/out-of-range values when saving (minimum 1).
- Save `workMin`, `breakMin`, and `cycles` in `localStorage` under key `"pomodoro"` so reloading keeps them.
