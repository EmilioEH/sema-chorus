# The bridge between the phone and the bench: files on one branch

How the app and the bench talk to each other. The app's side is `work/Bench.kt` and `ai/BenchBrain.kt`, with tests that play the bench.

Branch: `chorus/bench-<number>`, in the bench's repository. One branch is one job. Only the two sides below write to it, each only its own files, always whole files, never changed later except `status.json`.

| File | Who writes | What |
|---|---|---|
| `job.json` | phone, first commit | `{"version":1,"app":"EmilioEH/cudo","commit":"<sha or empty for the newest>","wish":"<his words>","answers":["..."],"models":["Spark-X2.6-4B-Q4_0.gguf","Qwen3.5-9B-Q4_0.gguf"]}` |
| `status.json` | bench | `{"state":"building"/"asking"/"done"/"failed"/"left","says":"Trying version 2 of 5","at":"<UTC time>"}`. `says` is shown to Emilio, so plain words. Rewritten at least every 5 minutes, so the phone can tell a dead bench from a slow one |
| `ask/0001.json`, `ask/0002.json` … | bench | `{"model":"<file name of the model>","body":{ the body for /v1/chat/completions, as model.py builds it }}` |
| `answer/0001.json` … | phone | `{"answer":{ llama-server's whole reply },"seconds":12.3,"chip":true}` or `{"error":"too long"/"no such model"/"<words>"}` |
| `stop.json` | phone | `{}`. He called it off. The bench ends |
| `result/result.json` | bench | `{"right":true,"says":["The text box keeps the width you drag it to"],"checked":["All of Cudo's own tests pass"],"open":["..."],"files":[{"path":"...","text":"<whole new file>"}],"base":"<commit it stands on>","app":"<https link to the build, or empty>"}` |
| `result/before.png`, `result/after.png` | bench | up to 4 of each: `before.png`, `before-2.png` and so on |

Rules
- Numbers have four digits and go up by one. The bench may put several asks at once; the phone answers the lowest open one first, but prefers one for the model that is already loaded.
- The phone looks every 5 seconds while something is open and every 20 seconds while the bench builds.
- An answer that is already there stays. The phone checks before it writes, and the bench takes the first one.
- Both write through GitHub's contents call. When GitHub says 409 (the other side wrote in the same moment), try again after a second.
- The phone writes the finished change to the app's own repository itself, as a branch and a pull request, after his yes. The bench never writes there.
- When the phone hasn't answered for 30 minutes, the bench writes `status.json` with "left" and stops, so no computer waits for a sleeping phone. The phone then starts a new branch with the same job, up to three times. "failed" is for when the bench can't go on at all.
- The phone's answers carry `[skip ci]` in their commit message, so GitHub starts nothing for them. The bench's own commits need the same.
- The bench's repository is private, belongs to Emilio, is called `sema-bench`, and has `apps.json` in its main version: the apps it can build, like `["EmilioEH/cudo"]`. For any other app, Sema works as before.
- `app` is only shown when it starts with `https://github.com/`.

## A plan from another AI

Another AI (Claude, Antigravity) may do the planning, with the skill "Plan for Sema". It puts its `job.json` into the main version of `sema-bench` as `plans/<a short name>.json`. The app looks there when it opens and puts each new plan into the Inbox. **Nothing starts before Emilio presses Start.** Then the plan goes into the job's own `job.json` as it came, in the field `plan`, and what he added is in `answers`. The bench skips pointing at the place, works through `plan.steps`, and goes by `plan.tests`. A changed plan file counts as a new plan.
