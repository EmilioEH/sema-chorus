# Fold 8 Test Results

**Device:** Samsung Galaxy Z Fold 8 (`samsung SM-F971U1`, Android 17, 12 GB RAM, 256 GB storage, Snapdragon 8 Elite Gen 5 / Adreno 840 / Hexagon NPU)  
**Test app:** Sema Test `0.1.17` (`speedtest/`, commit `a285018`)  
**Engine:** `llama.cpp b13729`  
**Questions:** `questions 1`  
**Date:** 2026-12-27

---

## Qwen3.5 4B (`Q4_0`, AI-chip build)

| Chip / Setting | Score | Matches Processor | Max Read (tok/s) | Password (time, read / write) | 6-Question Long Text (time, read / write) | Kotlin Code (time, read / write) |
|---|---|---|---|---|---|---|
| Processor (CPU) | **11 / 11** | baseline | 119 | 16.5 s (119.37 / 18.10) | 24.0 s (80.57 / 14.26) | 6.4 s (77.08 / 15.68) |
| AI chip, default | 10 / 11 | 2 / 3 | 3,807 | 6.5 s (3332.40 / 22.18) | 5/6, 8.9 s (3807.53 / 22.50)* | 6.2 s (646.89 / 22.84) |
| **AI chip, shared memory off (`GGML_HEXAGON_HOSTBUF=0`)** | **11 / 11** | **3 / 3** | **3,135** | **5.7 s (2787.72 / 22.04)** | **6/6, 6.6 s (3135.18 / 22.26)** | **6.5 s (653.54 / 22.87)** |
| AI chip, with the repair | 10 / 11 | 2 / 3 | 3,803 | 5.5 s (3499.15 / 22.48) | 5/6, 9.3 s (3803.47 / 22.50)* | 6.5 s (629.14 / 22.85) |
| Graphics chip (OpenCL) | **11 / 11** | **3 / 3** | 474 | 38.4 s (396.87 / 16.39) | 6/6, 12.2 s (474.36 / 19.14) | 24.2 s (308.69 / 20.05) |

\* Both the default AI chip setting and "with the repair" got verbose on the 6-question prompt and ran out of output room mid-sentence on question 6 (`"6. The next number in the sequence 2, 4, 8,"`). With shared memory off, it matched the CPU word for word and finished in 6.6 s.

---

## Qwen3.5 9B (`Q4_0`, AI-chip build)

Every single chip and setting scored **11 / 11** and matched the CPU **3 / 3 word for word**.

| Chip / Setting | Score | Matches Processor | Max Read (tok/s) | Password (time, read / write) | 6-Question Long Text (time, read / write) | Kotlin Code (time, read / write) |
|---|---|---|---|---|---|---|
| Processor (CPU) | **11 / 11** | baseline | 52 | 36.6 s (52.19 / 8.25) | 49.7 s (44.57 / 8.20) | 19.6 s (41.06 / 8.76) |
| AI chip, default | **11 / 11** | **3 / 3** | 2,453 | 10.3 s (2453.32 / 12.50) | 10.9 s (2422.00 / 12.45) | 11.8 s (411.39 / 11.78) |
| **AI chip, shared memory off (`GGML_HEXAGON_HOSTBUF=0`)** | **11 / 11** | **3 / 3** | **2,031** | **10.5 s (2030.71 / 12.37)** | **12.8 s (2007.39 / 12.44)** | **12.6 s (422.77 / 12.16)** |
| AI chip, with the repair | **11 / 11** | **3 / 3** | 2,320 | 11.0 s (2320.05 / 12.18) | 12.1 s (2252.73 / 12.50) | 12.3 s (425.25 / 12.65) |
| Graphics chip (OpenCL) | **11 / 11** | **3 / 3** | 268 | 24.4 s (268.02 / 11.02) | 46.4 s (245.86 / 10.36) | 41.4 s (181.34 / 11.30) |

---

## Qwen3.5 9B Speed, Memory, Parallelism & Heat Test (`Q4_0`, AI-chip build)

### Reading & Writing Speed

| Chip | Read 512 (tok/s) | Read 4096 (tok/s) | Read 16384 (tok/s) | 400 lines read | Write 0 (tok/s) | Write 4096 (tok/s) | 100 lines write |
|---|---|---|---|---|---|---|---|
| **AI chip (Hexagon)** | **2,117.1** | **1,972.1** | **1,489.5** | **2.1 s** | **12.6** | **12.0** | **83 s** |
| Graphics chip (OpenCL) | 294.4 | 179.8 | — | 23 s | 11.5 | 8.3 | 2 min |
| Processor (CPU) | 57.2 | 33.7 | — | 2 min | 9.1 | 6.4 | 3 min |

### Parallel Agents on AI Chip (`AI TOGETHER`)

| Simultaneous Agents | Combined Write Speed (tok/s) | Speedup vs 1 Agent |
|---|---|---|
| 1 | 11.7 | 1.00× |
| **2** | **20.5** | **1.75×** |
| **4** | **27.3** | **2.33×** *(better scaling than 4B's 1.9×)* |

### Memory, Heat & Sanity Check

- **Peak memory used:** AI chip **6.5 GB**, Graphics chip **6.3 GB**, Processor **4.9 GB** (fits comfortably inside Fold 8's 12 GB RAM).
- **Heat:** Reached Android's severe thermal status ("very hot") during back-to-back all-chip stress; battery temperature stayed safe (**31 °C → 36 °C**).
- **Password sanity check:** Right (`PERSIMMON.`) on all 3 chips.

---

## Hardware Decisions Locked In

1. **Default Fold 8 backend:** **Hexagon AI chip with shared memory OFF (`GGML_HEXAGON_HOSTBUF=0`)**. It is the only fast setting with **100% accuracy parity (11/11, 3/3 word-for-word CPU match)** across *both* 4B and 9B, while delivering ~2,000–3,100 tok/s prefill and the fastest decode on the phone (~22.4 tok/s on 4B, ~12.4 tok/s on 9B).
2. **`Qwen3.5-9B` is confirmed viable as the primary Fold 8 model:** Uses **6.5 GB** peak RAM, reads 400 lines in **2.1 s** (`1,489.5 tok/s` even at 16K context), and writes at `12.0–12.6 tok/s` (~10–17 minutes per full coding task based on `2026-12-27-double-budget-and-9b` token averages: Solo 7,203 written / 8,112 read ≈ 9.8 min; Team 12,488 written / 19,506 read ≈ 17.0 min).
3. **Parallelism is a major advantage for Chorus:** Running **2 parallel slots (`20.5 tok/s`, 1.75×)** makes dual-Architect and dual-Fix-Idea steps nearly as fast in wall-clock time as a single call; **4 slots hits `27.3 tok/s` (2.33×)**. Default to **2 parallel slots** (strong speedup with lower RAM/heat), with an optional 4-slot mode when plugged in and cool.
4. **Thermal guardrails required:** Pause cleanly between agent turns whenever Android reports `THERMAL_STATUS_SEVERE` until it cools back to `MODERATE` (the same guardrail proven in `speedtest`).
5. **Hard RAM ceiling on 12 GB Fold 8 (`10.8 GB` usable):** `~5.5 GB` GGUF (`~6.6 GB` runtime RAM on AI chip). Models at `7.0 GB+` (`Gemma 4 12B`, `Bonsai 2.5 27B Q2_0`) OOM-kill on AI chip and graphics chip.
6. **Coder + Talking model must take turns in RAM** when using a 9B coder (`Ornith 1.5 9B` or `Qwen3.5 9B`); `Ornith 1.5 9B + LFM3 1.7B` OOM-killed the app. Both `LFM3 1.7B` (1.2 GB / 54 tok/s on CPU) and `Gemma 4 E2B` (1.5–1.6 GB / 27–34 tok/s on CPU) are fast and cool on their own.

---

## Step 1 Model & Pair Tests (2026-12-28)

**Device:** Samsung Galaxy Z Fold 8 (`samsung SM-F971U1`, Android 17, 12 GB RAM / **10.8 GB** usable)  
**Test app:** Sema Test `0.1.18` (PR #2, branch `antigravity/model-tests`)  
**Engine:** `llama.cpp b13729` (verified to include Hexagon PRs #30627 and #33347), `GGML_HEXAGON_HOSTBUF=0` on AI-chip steps  
**Questions:** `questions 1`

### Summary Across All 7 Models

| Model | Role | File Size | AI Chip RAM (Lowest Free) | AI Chip Score | AI Read 4K / 16K (tok/s) | AI Write 0 / 4K (tok/s) | Parallel 4× | Battery Heat | Step 1 Verdict |
|---|---|---|---|---|---|---|---|---|---|
| `Qwen3.5 4B (Q4_0)` *(Dec 27)* | Coder | 2.58 GB | — | **11 / 11** (3/3 match) | 3,135 / — | 22.0–22.9 | 1.9× | — | **PASS** (baseline) |
| `Qwen3.5 9B (Q4_0)` *(Dec 27)* | Coder | 5.38 GB | 6.5 GB | **11 / 11** (3/3 match) | 1,972 / 1,490 | 12.6 / 12.0 | 2.3× (`27.3`) | 31 → 36 °C (very hot) | **PASS** (baseline) |
| **`Ornith 1.5 9B (Q4_0)`** | Coder | 5.48 GB | 6.6 GB (0.4 GB free) | **11 / 11** (0/3 exact*) | **2,261 / 1,711** | **12.5 / 11.9** | 2.0× (`22.3`) | 28 → 33 °C (hot) | **PASS** |
| `Gemma 4 12B (Q4_0)` | Coder | 6.98 GB | killed on load | — | — | — | — | 30 °C (start) | **FAIL** (OOM) |
| `Bonsai 2.5 27B (Q2_0)` | Coder | 7.67 GB | 7.0 GB (0.4 GB free) | 0 / 11 (3/3 crashed) | crashed | crashed | crashed | 33 → 32 °C (hot) | **FAIL** (OOM) |
| **`LFM3 1.7B (QAD-Q4_0)`** | Talking | 1.05 GB | 2.3 GB (2.9 GB free) | 11 / 11** (1/3 exact) | 7,544 / 5,261 | 57.3 / 50.0 | 2.5× (`143.7`) | 26 → 29 °C (warm) | **PASS** (hardware) |
| **`Gemma 4 E2B (Q4_0)`** | Talking | 3.35 GB | 4.4–4.5 GB (1.2–2.1 GB free) | 6 / 11*** (2/3 exact) | 8,509–10,106 / 7,164–7,803 | 36.7–38.6 / 34.4–35.5 | 2.3× (`83.2–85.1`) | 30→31 / 33→35 °C (warm) | **PASS** (hardware) |

\* Ornith 1.5 9B passed all 11/11 checks on both the AI chip and processor; `0/3` exact match was only minor wording and `<think>` text differences.  
\*\* LFM3 1.7B passed the automated substring check (`11/11`), though reading the raw answers caught two small 1.7B mistakes: `"Day 3 (since day 2 had 10 screws)"` on both chips, and `"64"` on the AI chip for Q6; Kotlin was clean on the AI chip with a `.toDouble` (missing `()`) typo on CPU.  
\*\*\* Gemma 4 E2B matched the processor `2/3` word for word and passed both password (`1/1`) and Kotlin (`4/4`) on every chip; on the 6-question prompt, both chips hit the 90-word cap repeating/analyzing Q2 before reaching answers 2–6.

### Detailed Measured Numbers (New Step 1 Models)

#### Bonsai 2.5 27B (`Q2_0`, 7.67 GB) — FAIL (OOM)
- **AI chip (`HOSTBUF=0`):** 0/11 — all 3 answer runs crashed (`common_fit_params: failed to fit params to free device memory: n_gpu_layers already set by user to 99, abort`); peak RAM **7.0 GB** (lowest free **0.4 GB** of 10.8 GB). Benchmark reads/writes and parallel run also failed (`ggml_backend_load_best: failed to enumerate /: Permission denied` / crash).
- **Graphics chip:** Password check crashed (`common_fit_params` + OOM); peak RAM **6.6 GB** (lowest free **0.4 GB**). Benchmarks failed.
- **Processor (CPU):** 4/11 — Kotlin **4/4** in `78.5 s` (`2.08` read / `1.31` write); `PROCESSOR WRITE 0: 1.2 tok/s` (14 minutes for 100 lines); password timed out at `298.1 s` and 6-question timed out at `241.0 s`. Peak RAM **1.0 GB** (lowest free **5.7 GB**, mmap streaming).
- **Heat:** Hot; battery `33 → 32 °C`.

#### Gemma 4 12B (`Q4_0`, 6.98 GB) — FAIL (OOM)
- Starting with **5.4 GB free** (battery `30 °C`), Android closed the app while loading before any step completed (`"The last test was cut off because the app was closed."`).

#### Ornith 1.5 9B (`Q4_0`, 5.48 GB) — PASS
- **Answers (`HOSTBUF=0`):** AI chip **11/11** (`0/3` exact CPU string match due only to minor wording/`<think>` differences), Processor **11/11**, Graphics password **Right** (`PERSIMMON.`).
  - Password: AI `8.5 s` (`2,279.62 / 12.37`), CPU `47.7 s` (`40.28 / 8.06`)
  - 6 questions: AI `10.5 s` (`2,330.04 / 12.34`), CPU `54.7 s` (`39.63 / 8.27`)
  - Kotlin code: AI `12.3 s` (`397.56 / 12.44`), CPU `31.0 s` (`36.35 / 8.30`)
- **Speeds (tok/s):**
  - AI chip: Read 512 **`2,366.1`**, Read 4K **`2,261.2`** (`1.8 s`), Read 16K **`1,710.9`** (`9.6 s`), Write 0 **`12.5`**, Write 4K **`11.9`** (`84 s`)
  - Graphics chip: Read 512 `283.2`, Read 4K `202.9` (`20 s`), Write 0 `11.0` (`2 min`)
  - Processor: Read 512 `36.6`, Write 0 `7.3` (`2 min`)
- **Parallel agents on AI chip (`AI TOGETHER`):** 1 = `11.0`, 2 = `18.6`, 4 = `22.3 tok/s` (**2.0×**)
- **Memory:** AI chip **6.6 GB** (lowest free **0.4 GB**), Graphics **6.5 GB** (lowest free **0.5 GB**), Processor **4.8 GB** (lowest free **2.3 GB**).
- **Heat:** Hot; battery `28 → 33 °C`.

#### LFM3 1.7B (`QAD-Q4_0`, 1.05 GB) — PASS (hardware; talking accuracy tested in Step 3)
- **Answers (`HOSTBUF=0`):** AI chip **11/11** auto-check (`1/3` exact CPU match), Processor **11/11** auto-check, Graphics password **Right**. *(Manual raw-output check: wrote `"Day 3 (since day 2 had 10 screws)"` on both chips and `"64"` on AI chip Q6; clean Kotlin on AI chip, `.toDouble` typo on CPU.)*
- **Speeds (tok/s):**
  - AI chip: Read 512 **`8,676.9`**, Read 4K **`7,543.6`** (`0.5 s`), Read 16K **`5,261.0`** (`3.1 s`), Write 0 **`57.3`**, Write 4K **`50.0`** (`20 s`)
  - Graphics chip: Read 512 `1,578.0`, Read 4K `1,420.6` (`2.9 s`), Write 0 `46.6` (`21 s`)
  - Processor: Read 512 `398.8`, Write 0 **`54.1`** (`18 s` — matches AI chip decode!)
- **Parallel agents on AI chip (`AI TOGETHER`):** 1 = `56.6`, 2 = `98.8`, 4 = `143.7 tok/s` (**2.5×**)
- **Memory:** AI chip **2.3 GB** (lowest free **2.9 GB**), Graphics **1.6 GB** (lowest free **4.0 GB**), Processor **1.2 GB** (lowest free **4.0 GB**).
- **Heat:** Warm; battery `26 → 29 °C`.

#### Gemma 4 E2B (`Q4_0`, 3.35 GB — 2 runs) — PASS (hardware; talking accuracy tested in Step 3)
- **Answers (`HOSTBUF=0`):** Both runs scored **6/11** on AI chip & CPU (**2/3** word-for-word CPU match), Graphics password **Right**. Both chips passed password (`1/1`) and Kotlin (`4/4`) and hit the 90-word limit repeating/analyzing Q2 before answers 2–6.
- **Speeds (tok/s, Run 1 / Run 2):**
  - AI chip: Read 512 `9,015.0 / 7,384.5`, Read 4K **`10,105.6 / 8,508.5`** (`0.4–0.5 s`), Read 16K **`7,802.7 / 7,163.7`** (`2.1–2.3 s`), Write 0 `38.6 / 36.7`, Write 4K `35.5 / 34.4` (`28–29 s`)
  - Graphics chip: Read 512 `2,297.1 / 2,339.2`, Read 4K `2,025.7 / 2,006.0` (`2.0 s`), Write 0 `34.6 / 34.5` (`29 s`)
  - Processor: Read 512 `687.9 / 636.7`, Write 0 `33.8 / 26.7` (`30–37 s`)
- **Parallel agents on AI chip (`AI TOGETHER`):** Run 1: `37.3 / 60.0 / 85.1` (**2.3×**); Run 2: `36.5 / 58.3 / 83.2` (**2.3×**)
- **Memory:** AI chip **4.5 GB** (`2.1 GB` free) / **4.4 GB** (`1.2 GB` free), Graphics **4.4 GB** (`2.5 / 3.0 GB` free), Processor **1.5 GB** (`4.9 GB` free) / **1.6 GB** (`4.8 GB` free).
- **Heat:** Warm; battery `30 → 31 °C` (Run 1), `33 → 35 °C` (Run 2).

### Pair Co-Residency Test
- **`Ornith 1.5 9B (Q4_0) + LFM3 1.7B (QAD-Q4_0)` — FAIL (OOM):** Android closed the app before finishing (`"The last test was cut off because the app was closed."`, battery `35 °C`, `5.6 GB` free after restart). Since a 9B coder alone uses `6.5–6.6 GB` (leaving only `0.4 GB` free out of `10.8 GB` usable), keeping a 9B coder and even the smallest talking model loaded together is not viable on a 12 GB Fold 8.
- **Not tested:** `Ornith 1.5 9B + Gemma 4 E2B` (bigger than `LFM3`, so expected to OOM as well) and `Qwen3.5 4B + LFM3 1.7B`.


