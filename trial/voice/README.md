# Which model should be Sema's voice?

**Done on December 29, 2026: Gemma 4 E4B (Unsloth's file) goes into the next test build,** because it was wrong least. Emilio liked how Qwen3.5 9B sounds, on the first four messages. Scores and names: [results.md](results.md).

**Then: who checks what Sema says?** B decides best when a lookup is needed, and it is right more often than A even when both get the same facts: [lookup-results.md](lookup-results.md).

Five open models that should fit on the Fold 8 answer the same 30 messages, with the same instructions and the same saved facts. Emilio picked from the best three without knowing which was which.

| File | What it is |
|---|---|
| `prompt.txt` | The instructions, written from `docs/how-sema-talks.md` (on `claude/gemma-talk` until PR 7 is merged), how the app works, and the saved facts of the app's sample projects |
| `messages.json` | 30 new messages: 10 opinions, 5 on project status, 5 casual, 5 on things it can't know, 3 rough days, 2 after a joke |
| `models.json` | The files, in shuffled order |
| `answers.json` | Every answer, three for each message |
| `run.py` | Asks everything, three times with different seeds |
| `models-other-files.json` | Two of the models again, in a file by another publisher that keeps more of the original |
| `check_engine.py` | Checks that the engine runs a model right, after one model wrote words like "don'm". Engine settings made no difference, and the same model in 8 bits didn't do it, so it comes from the small files |
| `get-model.sh` | Downloads a model and checks its size and checksum |

**Settings, the same for all:** llama.cpp `b13729`, 4 threads, 8K context, each model's own chat template with thinking off, `top_k` 64, `top_p` 0.95, no penalties, at most 170 tokens, and the app's own heat for each kind of talk (0.1 to 0.7, in `run.py`). Seeds 1, 2 and 3.

**Different from the app on purpose:** the app writes status facts, jokes and some opinions itself, checks Gemma's answers and tries again. None of that happens here, because this compares the models.

It runs on GitHub's computers (`.github/workflows/voice-models.yml`). They are not the phone, so the speeds only compare the models with each other.

## How the answers get judged

Every answer is read by hand. First count: does it say something untrue about the projects, or make something up? A model that does that more often than today's is out. Small differences count as ties, because there are only 30 different messages.
