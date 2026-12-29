package com.emilioeh.semachorus.speedtest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanTest {
    private val chips = mapOf(Chip.AI to "HTP0:0", Chip.GRAPHICS to "GPUOpenCL", Chip.PROCESSOR to "none")
    private val plan = quickPlan("/m.gguf", "/p.txt", chips)

    @Test fun readsTheBenchOutput() {
        val step = plan.first { it.id == "read-AI" }
        val line = """{"build_commit": "x", "n_prompt": 4096, "n_gen": 0, "n_depth": 0, "avg_ns": 3302252, "avg_ts": 2058.910000, "samples_ts": [ 19380.7 ]}"""
        assertEquals(listOf(Reading(Chip.AI, Step.Kind.READ, 4096, 2058.91)), parseBench("noise\n$line\n", step))
        val write = plan.first { it.id == "write-CPU".replace("CPU", "PROCESSOR") }
        assertEquals(4096, parseBench("""{"n_prompt": 0, "n_gen": 64, "n_depth": 4096, "avg_ts": 9.5}""", write).single().size)
    }

    @Test fun readsTheTogetherOutput() {
        val out = """0.01 I {"pp": 512, "tg": 64, "pl": 2, "speed_pp": 100.5, "speed_tg": 33.25, "speed": 80.1}"""
        assertEquals(listOf(Together(2, 33.25)), parseTogether(out))
    }

    @Test fun findsTheChips() {
        assertEquals(mapOf(Chip.PROCESSOR to "none"), parseDevices("Available devices:\n  (none)"))
        assertEquals(chips, parseDevices("Available devices:\n  HTP0:0: Hexagon (2048 MiB, 2048 MiB free)\n  GPUOpenCL: QUALCOMM Adreno(TM) 840 (0 MiB)\n"))
        assertEquals("HTP0", parseDevices("  HTP0: Hexagon (2048 MiB)")[Chip.AI])
    }

    @Test fun skipsChipsThatAreNotThere() {
        val few = quickPlan("/m", "/p", mapOf(Chip.PROCESSOR to "none"))
        assertEquals(setOf(Chip.PROCESSOR), few.map { it.chip }.toSet())
        assertEquals(10, plan.size)
    }

    @Test fun checksTheAnswer() {
        assertTrue(answerIsRight(" Persimmon.\n"))
        assertFalse(answerIsRight(" !!!!"))
        assertTrue(factPrompt().contains(SECRET))
    }

    @Test fun everyStepHasALimit() {
        assertTrue(plan.all { it.limitSeconds in 30..600 })
        assertEquals(plan.size, plan.map { it.id }.toSet().size)
        assertEquals(30, heatStep("/m", Chip.AI, "HTP0").args.count { it == "-pg" })
    }

    private val full = Results("Qwen", Chip.entries.toSet(),
        listOf(Reading(Chip.AI, Step.Kind.READ, 4096, 2000.0), Reading(Chip.PROCESSOR, Step.Kind.READ, 4096, 60.0),
            Reading(Chip.AI, Step.Kind.WRITE, 4096, 20.0), Reading(Chip.PROCESSOR, Step.Kind.WRITE, 4096, 9.0)),
        mapOf(Chip.AI to " PERSIMMON.", Chip.PROCESSOR to ""), listOf(Together(1, 20.0), Together(4, 12.0)), memoryMb = mapOf(Chip.AI to 3072),
        heat = List(10) { 100.0 } + List(10) { 70.0 }, batteryStart = 30.0, batteryEnd = 38.0, warmest = 2)

    @Test fun saysItInPlainWords() {
        val lines = plainLines(full).toMap()
        assertEquals("It works from a normal app, and its answer was right.", lines["AI chip"])
        assertEquals("AI chip: 2.0 seconds\nProcessor: 68 seconds", lines["Reading 400 lines of code"])
        assertEquals("AI chip: 50 seconds\nProcessor: 2 minutes", lines["Writing 100 lines of code"])
        assertTrue(lines["4 agents at once"]!!.startsWith("Slower."))
        assertEquals("AI chip: 3.0 GB", lines["Memory used"])
        assertEquals("It got 30% slower by the end.", lines["Steady work"])
        assertEquals("At its warmest the phone was warm, and the battery went from 30 to 38 °C.", lines["Heat"])
    }

    @Test fun saysWhenTheChipIsOutOfReach() {
        assertEquals("This app can't reach it on this phone.", plainLines(Results("Qwen", setOf(Chip.PROCESSOR))).toMap()["AI chip"])
        assertTrue(plainLines(full.copy(answers = mapOf(Chip.AI to "!!!"))).toMap()["AI chip"]!!.contains("wrong"))
    }

    @Test fun sharesTheNumbers() {
        val text = shareText(full.copy(problems = mapOf("AI chip: reading" to "crashed")), "Phone", "b1")
        assertTrue(text.contains("AI READ 4096: 2000.0"))
        assertTrue(text.contains("AI ANSWER:  PERSIMMON.") && text.contains("PROCESSOR ANSWER: (nothing)"))
        assertTrue(text.contains("AI chip: reading: crashed"))
    }

    @Test fun explainsAFailure() {
        assertEquals("crashed. ggml: ASSERT(x) failed", whyFailed(Ended("", "hello\nggml: ASSERT(x) failed\nbye", null, false)))
        assertEquals("took too long and was stopped", whyFailed(Ended("", "", null, true)))
    }

    @Test fun definesAllTenModels() {
        assertEquals(10, MODELS.size)
        assertEquals(10, MODELS.map { it.id }.toSet().size)
        assertEquals(10, MODELS.map { it.file }.toSet().size)
        assertTrue(MODELS.all { it.sha256.matches(Regex("[0-9a-f]{64}")) && it.bytes > 0 })
        assertEquals(setOf("bonsai-27b-q2_0", "ornith-9b-q4_0", "gemma4-12b-q4_0", "9b-q4_0", "4b-q4_0"),
            MODELS.filter { it.role == Role.CODER }.map { it.id }.toSet())
        assertEquals(setOf("lfm3-1.7b-q4_0", "gemma4-e2b-q4_0", "gemma4-e4b-q4_0", "bonsai2-9b-q2_0"),
            MODELS.filter { it.role == Role.TALKER }.map { it.id }.toSet())
        assertEquals(setOf("embeddinggemma-2-q8_0"),
            MODELS.filter { it.role == Role.EMBEDDER }.map { it.id }.toSet())
        assertEquals(ChatFormat.GEMMA4, MODELS.first { it.id == "gemma4-12b-q4_0" }.chat)
        assertEquals(ChatFormat.GEMMA4, MODELS.first { it.id == "gemma4-e2b-q4_0" }.chat)
        assertEquals(ChatFormat.GEMMA4, MODELS.first { it.id == "gemma4-e4b-q4_0" }.chat)
        assertEquals(ChatFormat.QWEN, MODELS.first { it.id == "bonsai2-9b-q2_0" }.chat)
        assertEquals(ChatFormat.LFM3, MODELS.first { it.id == "lfm3-1.7b-q4_0" }.chat)
    }

    @Test fun buildsIsolatedModelSpeedPlanAndTalkerHoldStep() {
        val bigSteps = modelSpeedPlan("/bonsai.gguf", 7_673_194_848L, "/p.txt", chips)
        assertTrue(bigSteps.any { it.id == "read-AI" && "-p" in it.args && "512,4096" in it.args })
        assertTrue(bigSteps.any { it.id == "read-AI-16k" && "16384" in it.args })
        val togetherBig = bigSteps.first { it.id == "together" }
        assertEquals("4096", togetherBig.args[togetherBig.args.indexOf("-c") + 1])
        assertTrue(bigSteps.filter { it.chip == Chip.AI }.all { it.env == AI_SETTINGS })

        val smallSteps = modelSpeedPlan("/ornith.gguf", 5_482_832_768L, "/p.txt", chips)
        val togetherSmall = smallSteps.first { it.id == "together" }
        assertEquals("8192", togetherSmall.args[togetherSmall.args.indexOf("-c") + 1])

        val holdAi = talkerHoldStep("/talker.gguf", Chip.AI, "HTP0:0")
        assertTrue(listOf("-lm", "none", "-no-cnv", "-i", "--in-prefix").all { it in holdAi.args })
        assertEquals(AI_SETTINGS, holdAi.env)
        assertTrue("-ngl" in holdAi.args)

        val holdCpu = talkerHoldStep("/talker.gguf", Chip.PROCESSOR, "none")
        assertEquals(emptyMap<String, String>(), holdCpu.env)
        assertFalse("-ngl" in holdCpu.args)

        val embCpu = embedderHoldStep("/emb.gguf", Chip.PROCESSOR, "none", 8091)
        assertEquals(Tool.SERVER, embCpu.tool)
        assertTrue(listOf("--embeddings", "--host", "127.0.0.1", "8091", "-np", "1", "--no-webui", "--no-mmproj").all { it in embCpu.args })
        assertFalse("-ngl" in embCpu.args)
        assertEquals(emptyMap<String, String>(), embCpu.env)

        val embAi = embedderHoldStep("/emb.gguf", Chip.AI, "HTP0:0", 8092)
        assertEquals(Tool.SERVER, embAi.tool)
        assertTrue("-ngl" in embAi.args && "8092" in embAi.args)
        assertEquals(AI_SETTINGS, embAi.env)

        val basePair = pairCoderSteps("/c.gguf", "/p.txt", "HTP0:0", "base", includeAnswer = false)
        assertEquals(2, basePair.size)
        val withAnsPair = pairCoderSteps("/c.gguf", "/p.txt", "HTP0:0", "ai-pair", includeAnswer = true)
        assertEquals(3, withAnsPair.size)
    }

    @Test fun formatsModelTestAndPairReports() {
        val q = Question("password", "Password", 12, factPrompt(), listOf(listOf("persimmon")))
        val aiSet = modelAnswerSettings().first { it.chip == Chip.AI }
        val cpuSet = modelAnswerSettings().first { it.chip == Chip.PROCESSOR }
        val mr = ModelTestResults(
            model = "Bonsai 2.5 27B (Q2_0)",
            role = Role.CODER,
            totalRamMb = 12288,
            found = Chip.entries.toSet(),
            answers = listOf(Answer(aiSet, q, " PERSIMMON.", 5.0, null, 200.0, 10.0), Answer(cpuSet, q, " PERSIMMON.", 20.0, null, 30.0, 5.0)),
            readings = listOf(Reading(Chip.AI, Step.Kind.READ, 4096, 1000.0), Reading(Chip.AI, Step.Kind.WRITE, 4096, 10.0)),
            together = listOf(Together(1, 10.0), Together(4, 18.0)),
            memoryMb = mapOf(Chip.AI to 8192),
            lowestFreeMb = mapOf(Chip.AI to 3072),
            batteryStart = 31.0,
            batteryEnd = 35.0,
            warmest = 2,
        )
        val mLines = modelTestLines(mr).toMap()
        assertTrue(mLines.getValue("AI chip answers").startsWith("All 1 right. 1 of 1 match"))
        assertTrue(mLines.getValue("Memory used").contains("8.0 GB") && mLines.getValue("Memory used").contains("lowest free 3.0 GB"))
        assertEquals("Finished — all 1 right on the AI chip", modelTestEnding(mr, false).first)
        val mShare = modelTestShare(mr, "SM-F971U1", "b13729", 1)
        assertTrue(mShare.contains("Sema Model Test") && mShare.contains("AI READ 4096: 1000.0") && mShare.contains("PERSIMMON"))

        val pr = PairResults(
            coder = "Qwen3.5 9B",
            talker = "LFM3 1.7B",
            totalRamMb = 12288,
            baselineReadings = listOf(Reading(Chip.AI, Step.Kind.READ, 4096, 2000.0), Reading(Chip.AI, Step.Kind.WRITE, 4096, 12.0)),
            baselineRamMb = 6656,
            baselineFreeMb = 4096,
            cases = listOf(
                PairCase("Talker in RAM (processor) + Coder on AI chip", Chip.PROCESSOR, true, 4.2, 1400, true, 8192, 2048,
                    listOf(Reading(Chip.AI, Step.Kind.READ, 4096, 1800.0), Reading(Chip.AI, Step.Kind.WRITE, 4096, 12.0)), "PERSIMMON."),
                PairCase("Both on AI chip", Chip.AI, true, 3.1, 1500, false, problem = "killed"),
            ),
            batteryStart = 31.0,
            batteryEnd = 34.0,
            warmest = 1,
        )
        val pLines = pairLines(pr).toMap()
        assertTrue(pLines.getValue("Talker in RAM (processor) + Coder on AI chip").contains("10% slower"))
        assertTrue(pLines.getValue("Talker in RAM (processor) + Coder on AI chip").contains("same speed"))
        assertTrue(pLines.getValue("Talker in RAM (processor) + Coder on AI chip").contains("Password check: right."))
        assertTrue(pLines.getValue("Both on AI chip").contains("Does NOT fit"))
        assertEquals("Finished — pair fit in memory", pairEnding(pr, false).first)
        assertTrue(pairShare(pr, "SM-F971U1", "b13729").contains("PAIR PROCESSOR: loaded=true"))

        val emb = PairResults(
            coder = "Gemma 4 E2B",
            talker = "EmbeddingGemma 2",
            totalRamMb = 11059,
            baselineReadings = listOf(Reading(Chip.AI, Step.Kind.READ, 4096, 9000.0), Reading(Chip.AI, Step.Kind.WRITE, 4096, 35.0)),
            baselineRamMb = 4500,
            baselineFreeMb = 2100,
            cases = listOf(
                PairCase("EmbeddingGemma 2 on processor + Gemma 4 E2B on AI chip", Chip.PROCESSOR, true, 3.0, 500, true, 5100, 1800,
                    listOf(Reading(Chip.AI, Step.Kind.READ, 4096, 8500.0), Reading(Chip.AI, Step.Kind.WRITE, 4096, 34.0)),
                    "PERSIMMON.", embedDims = 768, embedMsBefore = 120.4, embedMsAfter = 135.2),
            ),
            primaryRoleLabel = "Talking",
            secondaryRoleLabel = "Embedding",
        )
        val eLines = pairLines(emb).toMap()
        assertTrue(eLines.containsKey("Talking alone (Gemma 4 E2B)"))
        assertTrue(eLines.getValue("EmbeddingGemma 2 on processor + Gemma 4 E2B on AI chip").contains("Embedding check: 768-dim vector (120 ms before, 135 ms after)."))
        val eShare = pairShare(emb, "SM-F971U1", "b13729")
        assertTrue(eShare.contains("Talking: Gemma 4 E2B, Embedding: EmbeddingGemma 2"))
        assertTrue(eShare.contains("embed_dims=768, embed_ms_before=120, embed_ms_after=135"))
    }
}
