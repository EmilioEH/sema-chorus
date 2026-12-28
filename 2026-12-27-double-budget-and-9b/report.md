# Team against one agent

## qwen3.5-4b, 2 times the budget

No clear difference. The gap was 10 points, which this small trial cannot tell apart from luck.

| | One agent | Team |
|---|---|---|
| Checks passed | 39% | 29% |
| Jobs fully right | 0% | 0% |
| Tokens written | 15,602 | 12,737 |
| Tokens read | 15,366 | 19,443 |
| Model calls | 10 | 16 |
| Guess of the time on the phone | 13 min | 11 min |

Team minus one agent: -10 points, likely between -27 and +3. 7 tasks, 14 pairs of runs, 0 runs thrown out. The team won 2 tasks and lost 4.

| Task | Size | One agent | Team |
|---|---|---|---|
| kt-board-undo | medium | 47% 67% | 0% 0% |
| kt-duration-text | small | 0% 55% | 0% 64% |
| kt-note-search | medium | 0% 23% | 15% 31% |
| web-grocery-groups | medium | 60% 0% | 20% 0% |
| web-recipe-scale | medium | 25% 33% | 25% 33% |
| web-tally-undo | small | 56% 11% | 0% 56% |
| web-tip-split | small | 88% 88% | 75% 88% |

How runs ended: chorus: finished (12); chorus: finished, went back to the last version that ran (2); solo: budget used up (3); solo: budget used up, went back to the last version that ran (1); solo: finished (10)

## qwen3.5-9b

No clear difference. The gap was 10 points, which this small trial cannot tell apart from luck.

| | One agent | Team |
|---|---|---|
| Checks passed | 49% | 39% |
| Jobs fully right | 0% | 0% |
| Tokens written | 7,203 | 12,488 |
| Tokens read | 8,112 | 19,506 |
| Model calls | 5 | 17 |

Team minus one agent: -10 points, likely between -23 and +3. 7 tasks, 14 pairs of runs, 0 runs thrown out. The team won 1 tasks and lost 5.

| Task | Size | One agent | Team |
|---|---|---|---|
| kt-board-undo | medium | 47% 67% | 67% 20% |
| kt-duration-text | small | 73% 82% | 27% 45% |
| kt-note-search | medium | 31% 23% | 0% 38% |
| web-grocery-groups | medium | 30% 50% | 70% 10% |
| web-recipe-scale | medium | 17% 8% | 17% 50% |
| web-tally-undo | small | 89% 11% | 44% 11% |
| web-tip-split | small | 75% 88% | 75% 75% |

How runs ended: chorus: budget used up, went back to the last version that ran (1); chorus: finished (12); chorus: finished, went back to the last version that ran (1); solo: budget used up (2); solo: finished (12)
