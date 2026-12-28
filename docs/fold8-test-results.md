# Fold 8 Test Results (4B & 9B)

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

