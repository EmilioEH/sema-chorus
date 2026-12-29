Make a new small offline web app called "Unit Convert" in `index.html` (or split into `index.html`, `style.css`, `app.js`).

- Category selector `<select id="category">` with options: `length` ("Length"), `weight` ("Weight"), `temp` ("Temperature"). Default: `length`.
- Input number box `<input id="value">` (type `number`).
- Unit dropdowns `<select id="from">` and `<select id="to">` populated for the chosen category:
  - `length`: `m`, `ft`, `in`, `cm` (default `m` → `ft`)
  - `weight`: `kg`, `lb`, `g`, `oz` (default `kg` → `lb`)
  - `temp`: `C`, `F` (default `C` → `F`)
- Button `<button id="swap">` that swaps `from` and `to` and updates the result immediately.
- Output element `id="result"` showing the converted value rounded to at most **2 decimal places** with trailing zeros trimmed (e.g., `32.81`, `212`, `0`, `2.5`).
- Live update on input/change (no calculate button).
- If the input is empty or not a valid number, show `—` (em dash) in `id="result"`. Never show `NaN`.
- Negative temperatures are allowed (e.g., `-40` C → `-40` F). Negative length/weight should show `—`.
