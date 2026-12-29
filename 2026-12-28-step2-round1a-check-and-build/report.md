# Team against one agent

## Round 1 — Build from same good plan

| Model | Runs | Checks passed | Jobs fully right | Tokens written | Tokens read | Guess min |
|---|---|---|---|---|---|---|
| ornith-1.5-9b | 13 | 33% | 8% | 7,503 | 8,605 | 10 min |
| qwen3.5-9b-q4_0 | 13 | 54% | 8% | 5,103 | 6,882 | 7 min |
| smolswarm-9b | 13 | 56% | 8% | 2,831 | 6,051 | 4 min |

## Round 1 — Check suite (12 clean + 12 broken)

| Model | Role | Bugs caught | Missed bugs | Clean approved | False alarms | Balanced accuracy |
|---|---|---|---|---|---|---|
| ornith-1.5-9b | reviewer | 10/12 | 2 | 1/12 | 11 | 46% |
| ornith-1.5-9b | referee | 12/12 | 0 | 1/12 | 11 | 54% |
| qwen3.5-9b-q4_0 | reviewer | 8/12 | 4 | 1/12 | 11 | 38% |
| qwen3.5-9b-q4_0 | referee | 5/12 | 7 | 8/12 | 4 | 54% |
| smolswarm-9b | reviewer | 2/12 | 10 | 9/12 | 3 | 46% |
| smolswarm-9b | referee | 6/12 | 6 | 8/12 | 4 | 58% |
