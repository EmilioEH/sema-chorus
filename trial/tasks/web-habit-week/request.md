Make a new small web app called "Habit Week". Use several files: `index.html`, `style.css`, `dates.js` (work with dates), `store.js` (saving) and `app.js` (the screen). Load them as plain scripts, in that order.

**Habits**
- A text box `id="new-habit"` and a button `id="add-habit"` add a habit. Ignore empty names and names I already have (big or small letters do not matter).
- Each habit is a row `<div class="habit" data-habit="Read">` with its name in `<span class="name">`, seven day buttons, a streak and a button `class="remove"` that deletes the habit.

**The week**
- Weeks start on Monday. The seven day buttons have the class `day` and `data-date="2026-03-02"` (year-month-day in the phone's own time zone, not UTC).
- Tapping a day marks it done (class `done`) or not done again. Days after today are disabled.
- The day button for today has the class `today`.
- `id="week-label"` shows the week, like `Mar 2 - Mar 8`.
- Buttons `id="prev-week"` and `id="next-week"` move one week. `next-week` is disabled when the current week is showing.

**Streak**
- `<span class="streak">` shows how many days in a row the habit was done, counting back from today. If today is not done yet, count back from yesterday, so the streak is not lost in the morning. Show just the number.
- The streak counts across weeks, and is the same whichever week is showing.

**Progress**
- `id="progress"` shows how many of the days so far in the week on screen are done, over all habits, like `3 of 6`. Only days up to today count. With no habits it shows `0 of 0`.

**Saving and backup**
- Everything is saved in `localStorage` under the key `habit-week` and is there after a reload.
- A button `id="export"` puts a backup of everything as text into a text box `id="backup"`. A button `id="import"` reads the text in that box and replaces everything with it. If the text is not a real backup, change nothing and show `That backup can't be read` in `id="message"`.
