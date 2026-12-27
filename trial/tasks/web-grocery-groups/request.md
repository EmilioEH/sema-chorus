This is my grocery list. Right now it is one long list. Please make these changes:

1. **Groups.** Next to the text box add a dropdown `id="group"` with these choices in this order: Produce, Dairy, Meat, Pantry, Other. "Other" is picked at the start. Each new item goes into the chosen group, and the dropdown keeps my last choice.
2. **Show the list in groups.** Each group that has items to show is a `<section>` with `data-group="Produce"` (and so on), with an `<h2>` that says the group name and how many items in it are still to buy, like `Produce (2)`. Groups are in the same order as the dropdown. A group with nothing to show does not appear at all.
3. **Hide bought items.** A checkbox `id="hide-done"`. When it is on, items I ticked off are not shown. Remember this setting too.
4. **Clear bought items.** A button `id="clear-done"` that removes every ticked item from the list.
5. **No doubles.** If I add something that is already in the same group (big or small letters and spaces at the ends do not matter), do not add it twice. If that item was ticked, untick it instead.

My old saved list must still load: old items have no group, so they go in "Other". Keep the same `localStorage` key `groceries` for the items, and keep each item as an `<li>` with its checkbox and its text in a `<span>`.
