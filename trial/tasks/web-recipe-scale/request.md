Make a new small web app called "Recipe Scaler". Use `index.html`, `style.css` and `app.js`.

I paste the ingredients of a recipe, say how many people it is for, and it changes the amounts for the number I want.

- A big text box `id="ingredients"`, one ingredient per line.
- A number box `id="from"` (how many the recipe serves, starts at 4) and a number box `id="to"` (how many I want, starts at 4).
- The result is a list `id="result"` with one `<li>` per line that is not empty. It updates on its own as I type.
- The amount is the number at the start of a line. Read whole numbers (`2 eggs`), decimals (`1.5 cups milk`), fractions (`1/2 tsp salt`), mixed numbers (`1 1/2 cups flour`) and ranges (`2-3 carrots`). The rest of the line stays exactly the same.
- Lines with no number at the start (`salt to taste`) stay the same.
- Write amounts the way cooks do: whole numbers and the fractions 1/4, 1/3, 1/2, 2/3 and 3/4, like `1 1/2`. Pick the closest one to the real amount. An amount above zero must never become 0: the smallest is `1/4`.
- Amounts of 10 or more are rounded to a whole number.
- For a range, change both ends: `2-3 carrots` for double is `4-6 carrots`. If both ends come out the same, show it once.
- A button `id="copy"` copies the result as text, one line per ingredient, and shows `Copied` in `id="status"`.
- Remember what I typed in all three boxes when I reopen the page.
- If either number is empty or below 1, show the ingredients without changes.
