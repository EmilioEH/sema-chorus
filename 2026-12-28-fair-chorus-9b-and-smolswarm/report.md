# Team against one agent

## qwen3.5-9b

One agent did better than the team, by 10 points out of 100.

| | One agent | Team |
|---|---|---|
| Checks passed | 53% | 43% |
| Jobs fully right | 0% | 0% |
| Tokens written | 10,116 | 13,171 |
| Tokens read | 10,141 | 18,151 |
| Model calls | 8 | 16 |

Team minus one agent: -10 points, likely between -14 and -5. 7 tasks, 14 pairs of runs, 0 runs thrown out. The team won 0 tasks and lost 6.

| Task | Size | One agent | Team |
|---|---|---|---|
| kt-board-undo | medium | 53% 27% | 40% 27% |
| kt-duration-text | small | 45% 82% | 55% 45% |
| kt-note-search | medium | 31% 31% | 15% 8% |
| web-grocery-groups | medium | 60% 50% | 50% 40% |
| web-recipe-scale | medium | 17% 58% | 58% 17% |
| web-tally-undo | small | 78% 33% | 56% 33% |
| web-tip-split | small | 88% 88% | 75% 88% |

How runs ended: chorus: budget used up (1); chorus: budget used up, went back to the last version that ran (1); chorus: finished (12); solo: budget used up (3); solo: budget used up, went back to the last version that ran (2); solo: finished (9)

## smolswarm-9b

One agent did better than the team, by 12 points out of 100.

| | One agent | Team |
|---|---|---|
| Checks passed | 55% | 43% |
| Jobs fully right | 0% | 0% |
| Tokens written | 8,424 | 8,127 |
| Tokens read | 10,097 | 20,938 |
| Model calls | 9 | 16 |

Team minus one agent: -12 points, likely between -20 and -2. 7 tasks, 14 pairs of runs, 0 runs thrown out. The team won 1 tasks and lost 6.

| Task | Size | One agent | Team |
|---|---|---|---|
| kt-board-undo | medium | 7% 80% | 33% 33% |
| kt-duration-text | small | 45% 82% | 64% 55% |
| kt-note-search | medium | 62% 38% | 38% 38% |
| web-grocery-groups | medium | 60% 60% | 80% 10% |
| web-recipe-scale | medium | 42% 50% | 17% 25% |
| web-tally-undo | small | 89% 11% | 11% 33% |
| web-tip-split | small | 50% 88% | 88% 75% |

How runs ended: chorus: budget used up (1); chorus: finished (13); solo: budget used up (2); solo: finished (11); solo: stopped: no changes four times in a row (1)
