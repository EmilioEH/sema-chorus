# Results: who checks what Sema says?

December 30, 2026. This follows the [voice test](results.md). There, Emilio liked how A sounds (Qwen3.5 9B), and B (Gemma 4 E4B) was wrong least.

His idea: "A write the answer, B determine if it needs to be checked, if yes then check with app search or tool usage, if no then A's answer goes straight through."

## In short

- **B is the best at deciding.** After reading A's answer it never skipped a needed lookup, and it stopped 7 of A's 8 untrue answers.
- **Looking something up beats grading.** Asked "is this answer true?", both models missed at least half of the untrue answers and flagged many good ones.
- **A stays wrong more often, even with the right fact in hand.** On 60 answers about the app's own projects A was wrong in 9, B in 1.
- **Recommendation: let B do all of it:** read the message, decide, look it up, write. The phone then never has to swap models in a chat. A stays the coder.

## 1. Who decides that an answer needs a lookup?

131 messages: 75 need a lookup (the app's own records, notes, web, docs or GitHub) and 56 don't. 30 are from the voice test, 44 from Antigravity's [tool test](../tool_picking/dataset.json), 57 from the app's own checks. A miss can become a wrong answer. A needless lookup is only a wait.

| Who decides | Sees | Misses | Needless lookups |
|---|---|---|---|
| **B** | A's finished answer | **0 of 125 answers** | 34 of 96 answers |
| **B** | only the message | **1 of 75** | 17 of 56 |
| Plain rules in code | only the message | 4 of 75 | 9 of 56 |
| A | only the message | 12 of 75 | 7 of 56 |
| A | its own finished answer | 43 of 125 answers | 12 of 96 answers |

- B's one miss was "dark mode any good". The rules missed that one too, and three coding questions.
- The rules are simple: a question gets a lookup, unless it asks for an opinion or an idea. They were written by someone who had already seen the messages, so expect them to do a bit worse on new ones.

**Can the message alone show it?** For 3 of A's 8 untrue answers, yes: they answer a question about the work. The other 5 were added unasked, 3 to opinions and 2 to small talk. Only a decision after reading can stop those. B stopped 4 of the 5. The one it let through was about the squirrel.

## 2. Does the looked-up fact help?

Search, notes, docs and GitHub aren't built yet. Prepared facts stood in for them, and some are invented ([lookup.json](lookup.json)).

**Round 1, with the instructions of the voice test.** They still told A that it is offline and can't look things up.

| A writes | Untrue on the app's own projects (of 60) | Used the outside fact (of 20) |
|---|---|---|
| as it was | 20 | |
| with the fact first | 20 | 13 |
| and repairs its answer with the fact afterwards | 16 | 19 |

A often ignored the fact, because its instructions said it couldn't have one. It also told the user to press Start on things that have no Start, and said that it had already picked the large icons.

**Round 2, with instructions that know about lookups.** They were changed after reading round 1 on the same messages, so this shows what is possible, not what to expect.

| | A | B |
|---|---|---|
| Untrue on the app's own projects, of 60 | 9 | **1** |
| The same, with one badly worded fact counted too | 18 | 10 |
| Untrue on the five unknowable messages of the voice test, of 15 | 0 | 0 |
| Untrue with an outside fact, of 20 | 4 | **1** |
| Untrue in opinions, small talk, rough days and jokes, of 60 | 4 | **0** |
| B without a lookup, with all saved facts in its instructions, of the 45 new ones | 17 (A) | **0** |

- **The badly worded fact:** "How long things take is not saved anywhere" was read as a fault in the app, by both. A lookup has to hand over plain facts, not notes about what is missing.
- **B is plainer.** Its answers run about 25 words, A's about 48. In small talk it repeated an example from its instructions four times, and once after "im so stressed about money". It also got an 18 percent tip on $64 wrong.
- **Hiding the work from A during small talk** stopped the unasked additions there. Said the wrong way ("None"), it made A claim that nothing had ever been built (9 of 60).

## 3. Grading instead of looking up

The checker got the facts, the message and A's answer. It didn't know which ones are untrue.

| Checker | How | Caught, of A's 8 untrue | Flagged by mistake, of 82 | Caught, of 44 untrue answers by other models |
|---|---|---|---|---|
| B | one letter | 1 | 5 | 19 |
| B | claim by claim | 4 | 30 | 32 |
| A | one letter | 3 | 17 | 23 |
| A | claim by claim | 4 | 36 | 30 |

A then wrote the flagged ones again. Of the four untrue ones that B caught, one still said to press Start, two gave up the opinion, and one said it didn't know if there is a plan. The good ones got worse: "I'd sort by aisle" became "I can't tell you which sort order works best for you."

## 4. The wait on the Fold 8

From [fold8-test-results.md](../../docs/fold8-test-results.md), on the AI chip.

| Step | Time | How sure |
|---|---|---|
| A reads its instructions and writes 48 to 55 words | about 6 s | worked out from measured speeds |
| Load A | about 9 s | worked out: a test that starts fresh took 10.5 s, and reading and writing explain 1.6 s of it. Another 9B model came to 7 s. Load time was never measured by itself |
| Load B | about 4 to 7 s | a guess from the file size. B has never run on the Fold 8 |
| B decides | under 1 s | a guess |
| Look into the app's own records | no wait | |
| Web search | unknown | not built |

| Version | Simple answer | Checked answer |
|---|---|---|
| A writes, B decides, then A repairs | about 11 to 14 s, and A has to load again for the next message | about 26 to 30 s, plus the lookup |
| Rules in code decide, A writes once | about 6 s | about 6 s, plus the lookup |
| **B does it all** | **not measured, probably 2 to 4 s** | **the same, plus the lookup** |

A and B can't stay loaded together: A takes 6.5 GB, and another 9B model beside a much smaller talker was closed by Android.

## 5. What the app already prevents

Of A's 8 untrue answers, the app's own code would stop 5. It writes status answers itself (3), and it doesn't show the model any saved work in small talk (2). The 3 opinions stay.

**Two mistakes in the app's own path,** seen in the [check of December 29](https://github.com/EmilioEH/sema-chorus/actions/runs/52610998024) at `1f2892e`:

- "Didn't get the job. Third one this month" is taken for a job in the app. The old Gemma answered "Nothing is running right now. 4 things need you" three times out of three, B something similar.
- "What are you building right now?" got "I'm working on the Habit App" from B, three times out of three. Nothing was running.

## How far to trust this

- One person's reading (Claude's), knowing the names. Every answer is in [lookup-answers.json](lookup-answers.json), and the ones counted as untrue are marked. In round 1 only the answers behind the numbers above were scored.
- The labels of the first test are in [untrue.json](untrue.json). The checks and decisions are in [check-results.json](check-results.json).
- Few messages, and many are alike. B against A is a clear gap. Differences of two or three are ties.
- Code: [check.py](check.py), [lookup.py](lookup.py).
