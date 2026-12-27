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
}
