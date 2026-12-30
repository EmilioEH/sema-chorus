# Team against one agent

Nobody got a job fully right yet — the next step is easier jobs or better tools, not picking a winner.

## qwen3.5-9b-q4_0

There are no complete pairs yet, so there is nothing to compare.

| | One agent | Team |
|---|---|---|
| Checks passed | 0% | 0% |
| Jobs fully right | 0% | 0% |
| Tokens written | 0 | 0 |
| Tokens read | 0 | 0 |
| Model calls | 0 | 0 |
| Guess of the time on the phone | 0 min | 0 min |
| Avg sec | 8,693 | 0 |
| Swaps | 0.0 | 0.0 |

Team minus one agent: +0 points, likely between +0 and +0. 0 tasks, 0 pairs of runs, 0 runs thrown out. The team won 0 tasks and lost 0.

| Task | Size | One agent | Team |
|---|---|---|---|
| cudo-map-pill | medium | 20% 20% 20% 20% 20% 20% 20% 20% 20% 20% 20% 0% 20% 20% 20% | - |

How runs ended: solo: budget used up (2); solo: budget used up, went back to the last version that ran (2); solo: finished (6); solo: stopped: no changes four times in a row (1); solo: stopped: no changes four times in a row, went back to the last version that ran (1); solo: time used up (1); solo: time used up, went back to the last version that ran (2)

## Real jobs by kind

| Kind | Runs | Checks passed | Jobs fully right | Included in average |
|---|---|---|---|---|
| Change a screen | 30 | 19% | 0% | Yes |
# Many fresh tries at one job

| | As before | With tests it can run |
|---|---|---|
| Tries that count | 15 | 15 |
| Everything right (hidden tests) | 0 | 0 |
| Best score | 1 of 5 | 1 of 5 |
| Scores | 0 of 5: 1, 1 of 5: 14 | 1 of 5: 15 |
| The tests it can run all pass | 0 | 0 |
| Hit a cap (writing, reading or time) | 7 | 15 |
| Said it was finished | 6 | 0 |
| Tokens written, middle try | 12,352 | 6,988 |
| Tokens read, middle try | 57,802 | 150,191 |
| Minutes on GitHub's computer, middle try | 157 | 202 |
| Guess for the model's part on the Fold, minutes | 18 | 11 |

## Do the tests it can run agree with the hidden tests?

| | Hidden tests: right | Hidden tests: wrong |
|---|---|---|
| Its tests say right | 0 | 0 |
| Its tests say wrong | 0 | 30 |

They agree on 30 of 30 tries.

## Can the right try be found?

- **As before:** no try was fully right, so there was nothing to find.
- **With tests it can run:** no try was fully right, so there was nothing to find.

What the model said about its own finished work: said no, was wrong: 27; said yes, was wrong: 3.

## Hidden tests that failed most

- tappingPillRestoresMapAndCapturesInnerShot: 30 of 30
- tappingFoldShrinksMapToPillAndCapturesCoverShot: 30 of 30
- foldedStatePersistsAcrossReopen: 30 of 30
- mapHasFoldControl: 30 of 30
- fitBoardStillWorks: 1 of 30

## Every try

| Group | Try | Hidden | Its tests | Model says | Written | Minutes | How it ended |
|---|---|---|---|---|---|---|---|
| As before | 1 | 1 of 5 | 2 of 8 | no, 85% sure | 5,665 | 72 | finished |
| As before | 2 | 1 of 5 | 2 of 8 | no, 60% sure | 9,460 | 154 | finished |
| As before | 3 | 1 of 5 | 2 of 8 | no, 60% sure | 20,000 | 182 | budget used up, went back to the last version that ran |
| As before | 4 | 1 of 5 | 2 of 8 | yes, 95% sure | 6,899 | 179 | finished |
| As before | 5 | 1 of 5 | 2 of 8 | no, 60% sure | 15,918 | 154 | stopped: no changes four times in a row, went back to the last version that ran |
| As before | 6 | 0 of 5 | 0 of 8 | no, 85% sure | 20,000 | 169 | budget used up, went back to the last version that ran |
| As before | 7 | 1 of 5 | 2 of 8 | no, 0% sure | 18,022 | 222 | time used up, went back to the last version that ran |
| As before | 8 | 1 of 5 | 2 of 8 | no, 85% sure | 12,352 | 218 | time used up |
| As before | 9 | 1 of 5 | 2 of 8 | yes, 95% sure | 2,064 | 23 | finished |
| As before | 10 | 1 of 5 | 0 of 8 | yes, 95% sure | 1,747 | 33 | finished |
| As before | 11 | 1 of 5 | 2 of 8 | no, 85% sure | 5,139 | 66 | finished |
| As before | 12 | 1 of 5 | 2 of 8 | no, 100% sure | 14,398 | 217 | time used up, went back to the last version that ran |
| As before | 13 | 1 of 5 | 2 of 8 | no, 10% sure | 15,998 | 134 | stopped: no changes four times in a row |
| As before | 14 | 1 of 5 | 2 of 8 | no, 100% sure | 7,705 | 193 | budget used up |
| As before | 15 | 1 of 5 | 2 of 8 | no, 10% sure | 20,000 | 157 | budget used up |
| With tests it can run | 1 | 1 of 5 | 2 of 8 | no, 100% sure | 5,857 | 105 | budget used up |
| With tests it can run | 2 | 1 of 5 | 2 of 8 | no, 100% sure | 3,834 | 202 | budget used up |
| With tests it can run | 3 | 1 of 5 | 2 of 8 | no, 85% sure | 9,000 | 219 | time used up, went back to the best version |
| With tests it can run | 4 | 1 of 5 | 2 of 8 | no, 100% sure | 15,469 | 214 | time used up |
| With tests it can run | 5 | 1 of 5 | 2 of 8 | no, 100% sure | 6,988 | 204 | budget used up |
| With tests it can run | 6 | 1 of 5 | 2 of 8 | no, 100% sure | 9,536 | 121 | budget used up, went back to the best version |
| With tests it can run | 7 | 1 of 5 | 2 of 8 | no, 100% sure | 3,323 | 178 | budget used up |
| With tests it can run | 8 | 1 of 5 | 2 of 8 | no, 100% sure | 4,007 | 91 | budget used up |
| With tests it can run | 9 | 1 of 5 | 2 of 8 | no, 20% sure | 13,366 | 229 | time used up, went back to the best version |
| With tests it can run | 10 | 1 of 5 | 2 of 8 | no, 100% sure | 3,640 | 205 | budget used up |
| With tests it can run | 11 | 1 of 5 | 2 of 8 | no, 90% sure | 14,169 | 227 | time used up, went back to the best version |
| With tests it can run | 12 | 1 of 5 | 2 of 8 | no, 100% sure | 3,545 | 178 | budget used up |
| With tests it can run | 13 | 1 of 5 | 2 of 8 | no, 100% sure | 2,443 | 165 | budget used up |
| With tests it can run | 14 | 1 of 5 | 2 of 8 | no, 90% sure | 20,000 | 129 | budget used up, went back to the best version |
| With tests it can run | 15 | 1 of 5 | 2 of 8 | no, 85% sure | 10,576 | 220 | time used up, went back to the best version |
