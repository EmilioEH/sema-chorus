# Team against one agent

## qwen3.5-4b

No clear difference. The gap was 11 points, which this small trial cannot tell apart from luck.

| | One agent | Team |
|---|---|---|
| Checks passed | 34% | 23% |
| Jobs fully right | 0% | 0% |
| Tokens written | 12,699 | 14,582 |
| Tokens read | 14,763 | 23,011 |
| Model calls | 9 | 19 |
| Guess of the time on the phone | 11 min | 12 min |

Team minus one agent: -11 points, likely between -22 and +1. 10 tasks, 29 pairs of runs, 0 runs thrown out. The team won 2 tasks and lost 6.

| Task | Size | One agent | Team |
|---|---|---|---|
| kt-board-undo | medium | 47% 0% 80% | 0% 0% 0% |
| kt-duration-text | small | 0% 55% 45% | 0% 0% 55% |
| kt-interval-plan | large | 29% 24% 35% | 0% 0% 0% |
| kt-note-search | medium | 0% 46% 38% | 23% 23% 0% |
| web-grocery-groups | medium | 0% 60% 10% | 20% 10% 40% |
| web-habit-week | large | 25% 0% | 17% 8% 0% |
| web-recipe-scale | medium | 25% 8% 8% | 25% 33% 25% |
| web-step-beat | large | 10% 30% 20% | 60% 50% 10% |
| web-tally-undo | small | 56% 33% 44% | 0% 56% 33% |
| web-tip-split | small | 88% 88% 88% | 75% 88% 25% |

How runs ended: chorus: budget used up, went back to the last version that ran (2); chorus: finished (28); solo: budget used up (5); solo: budget used up, went back to the last version that ran (1); solo: finished (23)
