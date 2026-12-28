# Sema Chorus

**Sema** (Greek for *signal*) is a free AI model that runs on a phone. **Sema Chorus** is what happens when one signal isn't enough: a small team of agents, each with its own part, working on the same app.

The plan is an Android app for the Galaxy Z Fold 8 that builds and changes small apps, with the AI running on the phone.

## Where it stands

Before the app gets built, two things are being tested:

1. **[The trial](trial/)**: does a team really do better than one agent? Both get the same coding jobs, the same model and the same limits.
   - Baseline runs (`2026-12-27-full-4b` and `2026-12-27-double-budget-and-9b`): Solo scored 34% / 39% (4B 1×/2×) and **49% (9B)**; the unpatched Team trailed by ~10–11 points.
   - **PR #1 (merged):** Fixed 5 Chorus harness fairness bugs found in the 59-run audit (`25/25` unit tests passing).
   - **Rematch finished:** `2026-12-28-fair-chorus-9b-and-smolswarm` (fixed Team vs Solo). One agent still beat the team on both models: **53% against 43%** of checks passed on `qwen3.5-9b`, and **55% against 43%** on `smolswarm-9b`. No run got a job fully right.
2. **The phone speed & answer test**: how fast can the phone read and write, and can an ordinary app use its AI chip accurately?
   - **[Fold 8 Test Results (4B & 9B)](docs/fold8-test-results.md)**:
     - **Accuracy:** Hexagon AI chip with shared memory OFF (`GGML_HEXAGON_HOSTBUF=0`) scored **11/11** (3/3 word-for-word CPU match) on **both** 4B (~3,135 tok/s read, ~22 tok/s write) and **9B** (~2,031 tok/s read, ~12.4 tok/s write).
     - **9B Speed / RAM / Parallelism:** **6.5 GB** RAM, **2.1 s** for 400-line reads (~1,972 tok/s at 4K, ~1,490 tok/s at 16K), **20.5 tok/s** with 2 parallel agents (1.75×), **27.3 tok/s** with 4 parallel agents (**2.3×**).
3. **[Icon & Brand Assets](assets/icon/)**: Chosen bigger adaptive icon, monochrome & notification icons, SVGs, previews, and source scripts are checked in and ready for Phase A. Palette: Deep Forest `#1D221C`, Ochre `#E9A131`, Brick `#E05432`, Sage `#6B9074`, Lilac `#A593BF`, Cream `#FDECDA`.
4. **[UI/UX Research & Mocks](docs/ui-research/)**: Competitive screen study, minimalist UI references, locked-in design decisions, interactive HTML mocks, and 23 exported PNG screens (+ [downloadable zip](docs/ui-research/mocks/sema-chorus-mock-screens.zip)). See also the **[Architecture Design v2](docs/sema-chorus-design-v2.md)**.

Results are kept on the [`results`](../../tree/results) branch.
