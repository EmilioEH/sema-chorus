# How good is Sema's web search?

**December 31, 2026.** Emilio on build 159: it "seems to just type in keywords and really miss the intent and breadth".

36 questions, the way they come up in a chat, were asked on the live web: `app/src/test/resources/searches.json`. What a good answer to each has to cover was written down before anybody saw one. 12 of them ("late") were only read once the new search was done. Claude read every answer and gave the points. The model doesn't grade itself. Each version was asked once, so a point or two is luck.

| | Search in build 167 | New search |
|---|---|---|
| 24 questions used while building it: things covered | 38 of 68 | 56.5 of 68 |
| 12 questions read at the end: things covered | 18 of 36 | 24.5 of 36 |
| Wrong facts, all 36 | 3 | 3 |
| Questions to the model per answer, on average | about 25 | about 12 |
| Text it writes per answer, on average | about 420 tokens | about 260 tokens |

The last small fixes came after this score: a price says which country it is for, lines like "the page doesn't say" are gone, and "the car or the train?" isn't looked up. They were tried on saved pages and in unit tests, not scored again.

## What helped

- **One goal, several sides.** Sema writes what you are after in a sentence, and up to three questions that a good answer settles. All of it goes into one search. A search takes half a second, so it's the writing that costs.
- **One answer from all pages** in place of notes from every page.
- **A name or a number has to stand on one page alone.** With ten pages side by side, a toy synth got the colors and ages of another one.
- The third search of a big question used to get lost, because the plan was cut at its last whole sentence.

## What didn't help

- **A last round for "what would they run into next?"** It added nothing to the score, and it brought in a watch's battery life as if it were a phone's.
- "Is this question settled?" nearly always gets a yes, so a second search is rare. It catches pages that miss a part, not a plan that forgot one.

## What still fails

- **Who pays whom.** "What do people usually pay for that", about interviewing people for his app, gets what consultants charge. Five wordings of the plan didn't change it.
- An invented product isn't found, and that's said, but the answer may go on about a similar one (Lumora Fold 3, Samsung's Fold 3).
- It doesn't know that something is left out when its own plan forgot it.
- Speed on the Fold isn't measured.

Run it again: `SearchCheck.kt`. The workflow for it is `.github/workflows/search.yml` on `claude/search-lab`.
