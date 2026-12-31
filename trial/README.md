# Team against one agent

One question: **with the same small model and the same limits, does a team write better code than one agent?**

## How it works

Ten small jobs like real ones: six web apps and four Kotlin changes. All of them were written for this trial.

For example, "Add undo to my tally counter". Hidden tests then press the buttons in a real browser and count how many things work.

| | One agent | The team |
|---|---|---|
| Who does the work | one agent plans, writes and checks | architect, builder, tester, judge, reviewer |
| Model | the same | the same |
| Tokens it may write and read | the same | the same |
| Can run the project and see errors | yes | yes |
| Checks its own work at the end | yes, up to three times | a reviewer with fresh eyes, one round of fixes |
| Sees the scoring tests | never | never |

The team follows the design: the architect writes two plans when a job is big and a judge picks one. Each step owns its files, and the builder may take at most three more. When the same error comes back, two ideas for a fix are written and the judge picks one. A referee decides when a step is done. One model plays every part, one after the other.

## What the numbers mean

- **Checks passed:** the share of hidden tests that work. This is the main number.
- **Jobs fully right:** every hidden test works.
- The gap between the two arms is measured per job, on the same job and the same repeat. The report gives a likely range. If that range includes zero, the trial can't say who is better.

## What it can't tell

- Ten jobs is few. Only a big difference will show.
- When a team gets stuck, the real app would ask a person. Here nobody answers, so the team goes on with the next step.
- The team here was told what to do by prompts that nobody tuned. Better prompts could change the result.

## Running it

Change `runs/current.json` on `main`. It can hold one run, or several parts with their own model and budget. GitHub Actions runs the jobs and puts the report on the `results` branch.

To test the rig without a model:

```
python3 -m unittest tests.test_harness
```

## Many fresh tries at one job

`runs/many-tries.json` asks another question: if one agent starts from scratch again and again, how often is one try fully right, and can the right one be found? One group works as before (`solo`). The other may also run tests written from the request (`solo_tests`). Copy the file over `runs/current.json` on a branch and start the Trial workflow by hand on that branch. Results of the first run: [docs/many-tries-results.md](../docs/many-tries-results.md).

- The tests an agent may run are in `real_tasks/<job>/run_tests/`. `tests/check_run_tests.py` proves them: they must fail on the old code, pass on the real change and on a second right answer (`other_way.json`), and catch the broken copies.
- `live_branch` in the run file sends every try's log to that branch while it works.
