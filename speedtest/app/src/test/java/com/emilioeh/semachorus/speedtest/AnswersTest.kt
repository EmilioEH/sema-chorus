package com.emilioeh.semachorus.speedtest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AnswersTest {
    private val json = File("../answers/answers.json").takeIf { it.exists() }?.readText() ?: File("answers/answers.json").readText()
    private val test = parseAnswerTest(json)
    private val chips = mapOf(Chip.AI to "HTP0", Chip.GRAPHICS to "GPUOpenCL", Chip.PROCESSOR to "none")
    private val good = mapOf("password" to " PERSIMMON.", "six" to "1. PERSIMMON\n2. 136\n3. Day 2\n4. 391\n5. Tokyo\n6. 32",
        "code" to "fun totalWithTip(prices: List<Double>, tipPercent: Int): Double {\n return prices.sum() * (1 + tipPercent / 100.0)\n}")

    @Test fun readsTheRealFile() {
        assertTrue(test.questions.all { "{NOTES}" !in it.prompt })
        assertTrue(test.questions.first { it.id == "six" }.prompt.contains("On day 20 we swept the floor, sorted 136 screws"))
        assertEquals(factPrompt(), test.questions.first { it.id == "password" }.prompt)
    }

    @Test fun refusesAnythingElse() {
        fun bad(a: String, b: String) = assertThrows(Exception::class.java) { assertTrue(a in json); parseAnswerTest(json.replace(a, b)) }
        bad("GGML_HEXAGON_HOSTBUF", "LD_PRELOAD")
        bad("\"chip\": \"GRAPHICS\"", "\"chip\": \"GRAPHICS\", \"args\": [\"-m\", \"x\"]")
        bad("\"id\": \"six\"", "\"id\": \"../six\"")
    }

    @Test fun plansEveryChipThatIsThere() {
        val plan = answerPlan(test, "/m", { it.id }, chips)
        assertEquals(test.settings.size * test.questions.size, plan.size)
        assertEquals(setOf(mapOf("GGML_HEXAGON_HOSTBUF" to "0"), mapOf("GGML_SEMA_NO_PREFETCH" to "1"), emptyMap()), plan.filter { it.first.chip == Chip.AI }.map { it.third.env }.toSet())
        assertTrue(answerPlan(test, "/m", { it.id }, mapOf(Chip.PROCESSOR to "none")).all { it.first.chip == Chip.PROCESSOR })
    }

    @Test fun readsTheEnginesSpeeds() {
        val log = "0.1 I prompt eval time =   21025.81 ms /   515 tokens (   40.83 ms per token,    24.49 tokens per second)\n" +
            "0.2 I        eval time =  190737.31 ms /  1475 tokens (  129.40 ms per token,     7.73 tokens per second)\n"
        assertEquals(24.49 to 7.73, engineSpeeds(log))
        assertEquals(null to null, engineSpeeds("nothing"))
    }

    @Test fun saysWhichSettingWorked() {
        val all = test.settings.flatMap { s -> test.questions.map { q -> Answer(s, q, if (s.id == "ai-old") "1. 2. 3. 4." else good.getValue(q.id), 2.0, null) } }
        assertEquals("The AI chip got everything right", answerEnding(all, false).first)
        assertTrue(answerEnding(all, false).second.contains("shared memory off"))
        val lines = answerLines(all, chips.keys).toMap()
        assertTrue(lines.getValue("AI chip, shared memory off").startsWith("All 11 right. 3 of 3 answers match"))
        assertTrue(lines.getValue("AI chip, as in the first test").contains("of 11 right. 0 of 3"))
        val share = answerShare(all, chips.keys, "Phone")
        assertTrue(share.contains("4. 391") && share.contains("1. 2. 3. 4."))
        assertTrue(answerEnding(all, false).second.contains("shared memory off and with the repair"))
        assertEquals("Finished", answerEnding(all.filter { it.setting.id !in listOf("ai-hostbuf", "ai-repaired") }, false).first)
        assertEquals("The test didn't work", answerEnding(all.map { it.copy(text = "", problem = "crashed") }, false).first)
    }

    @Test fun formatsPromptsForEachChatFamily() {
        val raw = test.questions.first { it.id == "password" }.prompt
        for (fmt in ChatFormat.entries) assertEquals(raw, formatPromptForChat(raw, fmt))

        val codePrompt = test.questions.first { it.id == "code" }.prompt
        assertEquals(codePrompt, formatPromptForChat(codePrompt, ChatFormat.QWEN))

        val gemma = formatPromptForChat(codePrompt, ChatFormat.GEMMA4)
        assertTrue(gemma.startsWith("<|turn>user\n") && gemma.endsWith("<turn|>\n<|turn>model\n<|channel>thought\n<channel|>"))
        assertTrue(!gemma.contains("<|im_start|>"))

        val lfm = formatPromptForChat(codePrompt, ChatFormat.LFM3)
        assertTrue(lfm.startsWith("<|im_start|>user\n") && lfm.endsWith("<|im_start|>assistant\n<think></think>"))

        val plan = modelAnswerPlan(test.questions, "/m.gguf", { it.id }, chips)
        assertEquals(6, plan.size)
        assertEquals(setOf(Chip.AI, Chip.PROCESSOR), plan.map { it.first.chip }.toSet())
        assertTrue(plan.all { it.third.limitSeconds == 240 })
        assertTrue(plan.filter { it.first.chip == Chip.AI }.all { it.third.env == AI_SETTINGS })
    }
}
