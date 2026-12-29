Make a new offline web app called "Flashcards" split into `index.html`, `style.css`, and `app.js`.

- Form inputs: `<input id="front">` (question), `<input id="back">` (answer), and button `<button id="add">Add</button>`. Ignore adds when front or back is blank after trimming.
- Filter selector `<select id="filter">` with values `all` ("All") and `review` ("Needs review").
- Status counts: `id="total-count"` (total cards in deck) and `id="review-count"` (cards not marked known).
- Active card stage:
  - When no cards match the filter, show `"No cards"` inside `id="card-text"` and hide or disable card actions cleanly.
  - Otherwise show the active card's front inside `id="card-text"`. Clicking `id="flip"` toggles between front and back (`data-side="front"` or `data-side="back"` on `#card-text`).
  - `id="know"` marks the active card as known (`known: true`), moves to the next matching card (resetting to front side).
  - `id="again"` marks the active card as needing review (`known: false`), moves to the next matching card (resetting to front side).
  - `id="delete"` removes the active card immediately (no confirm popup) and shows the next matching card (or `"No cards"`).
- Card list `<ul id="deck">` showing each card's front in a `<li>` (only cards matching the active filter). Clicking a `<li>` selects it on the stage (front side).
- Save deck in `localStorage` under key `"flashcards"` (array of `{ front, back, known }`) so reloading preserves cards and known states.
