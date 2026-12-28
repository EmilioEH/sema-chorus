In `Split.kt` (package `budget`), keep `formatCents` working and add three helpers for splitting shared trip expenses in integer cents:

1. `fun equalSplit(totalCents: Int, people: List<String>): Map<String, Int>`
   - Splits `totalCents` evenly among `people` (preserving list order).
   - Remainder pennies go one each to the first `totalCents % people.size` people, so the sum always equals `totalCents`.
   - If `people` is empty or `totalCents < 0`, return an empty map. If `people` has duplicates, throw `IllegalArgumentException`.

2. `fun weightedSplit(totalCents: Int, weights: Map<String, Int>): Map<String, Int>`
   - Splits `totalCents` proportionally by positive integer weights.
   - Floor each person's share (`totalCents.toLong() * w / sumW`), then distribute leftover pennies one each to the people with the **largest fractional remainder** (breaking ties by map iteration order).
   - If `weights` is empty, `totalCents < 0`, or any weight is `<= 0`, return an empty map.

3. `fun netBalances(expenses: List<Expense>, people: List<String>): Map<String, Int>`
   - Using `data class Expense(val payer: String, val totalCents: Int, val among: List<String>)`.
   - Each expense credits `payer` with `+totalCents` and debits each participant in `among` using `equalSplit(totalCents, among)`.
   - Skip expenses with `totalCents <= 0`, empty `among`, or names missing from `people`. Return a map containing every person in `people` (default `0`).
