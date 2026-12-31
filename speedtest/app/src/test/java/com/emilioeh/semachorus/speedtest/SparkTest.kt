package com.emilioeh.semachorus.speedtest

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SparkTest {
    private val questions = JSONObject(File("../spark/question.json").readText()).getJSONArray("questions").let { q -> (0 until q.length()).map { q.getJSONObject(it) } }

    @Test fun tellsWhichAnswersCanBeUsed() {
        val q = JSONObject().put("old", JSONArray().put("Row {\n    A(\"}\") // {\n")).put("must", JSONArray().put("onFold(true)"))
        fun code(s: String) = "Here:\n```kotlin\n$s\n```"
        assertNull(whyUnusable(code("Row {\n    B { onFold( true ) }"), q))
        assertNull(whyUnusable("```kotlin\nRow {\n    onFold(true)", q)) // the last fence is missing
        assertEquals("the brackets don't fit", whyUnusable(code("Row {\n    onFold(true)\n}"), q))
        assertEquals("it left out onFold(true)", whyUnusable(code("Row {"), q))
        assertEquals("0 pieces of code instead of 1", whyUnusable("I can't.", q))
        val reason = JSONObject().put("json", true)
        assertNull(whyUnusable("""{"why":"too wide","place":1,"change":"Take out the width."}""", reason))
        assertEquals("the answer isn't in the right form", whyUnusable("""{"why":"too""", reason))
    }

    @Test fun asksAllQuestionsOfTheChange() {
        assertEquals(listOf("step 1", "step 2", "step 3", "step 4", "find the reason", "mend it"), questions.map { it.getString("name") })
        for (q in questions) for (m in listOf("qwen", "spark")) {
            val body = JSONObject(bodyFor(q, m))
            assertFalse(body.getBoolean("cache_prompt")); assertFalse(body.getBoolean("stream"))
            assertTrue(body.getJSONArray("messages").length() > 0)
            if (!q.optBoolean("json")) { assertTrue(q.getJSONArray("old").length() > 0); assertFalse(body.has("thinking_budget_tokens")) }
        }
    }

    @Test fun readsTheReplyAndItsTimes() {
        val r = readReply("""{"choices":[{"message":{"role":"assistant","reasoning_content":"hmm","content":"{}"}}],"timings":{"prompt_n":4942,"prompt_per_second":2000.5,"predicted_n":1822,"predicted_per_second":21.4}}""")
        assertEquals(Reply("{}", 3, 4942, 2000.5, 1822, 21.4), r)
        assertEquals("", readReply("""{"choices":[{"message":{"content":null}}]}""").said)
    }

    @Test fun talksToAServer() {
        val server = java.net.ServerSocket(0)
        val asked = StringBuilder()
        Thread {
            server.accept().use { s ->
                val input = s.getInputStream().bufferedReader()
                var length = 0
                while (true) { val l = input.readLine(); if (l.isNullOrEmpty()) break; if (l.startsWith("Content-Length:", true)) length = l.substringAfter(":").trim().toInt() }
                repeat(length) { asked.append(input.read().toChar()) }
                val out = """{"choices":[{"message":{"content":"ok"}}]}"""
                s.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${out.length}\r\nConnection: close\r\n\r\n$out".toByteArray())
            }
        }.start()
        assertEquals("ok", readReply(ask("""{"a":1}""", 5, port = server.localPort)).said)
        assertEquals("""{"a":1}""", asked.toString())
        server.close()
    }

    @Test fun saysItInPlainWords() {
        fun a(model: String, name: String, seconds: Double, wrote: Int, problem: String? = null, rest: Int = 0) = Worked(model, name, seconds, Reply("x", 0, 1500, 1900.0, wrote, 12.0), problem, rest, 1, 2, 33.0, 0.8f)
        val r = SparkResults(answers = listOf(a("Qwen", "step 1", 50.0, 600), a("Qwen", "step 2", 70.0, 600, "the brackets don't fit", 95)), asked = mapOf("Qwen" to 6),
            turns = listOf(Turn("Qwen wakes up", 9.3)), lowestFreeMb = mapOf("Qwen" to 3072), batteryStart = 30.0, batteryEnd = 34.0, warmest = 2)
        val lines = sparkLines(r).toMap()
        assertEquals("1 of 2 answers can be used. It got through 2 of 6 questions. Thinking took 2 min 0 s, and the phone needed 1 min 35 s more to cool down.", lines["One whole change with Qwen"])
        assertEquals("It writes 12 words or signs a second.", lines["Qwen's speed"])
        assertEquals("At its warmest, the phone was warm. The battery went from 30 to 34 °C.", lines["Heat"])
        val share = sparkShare(r, "phone", "b1")
        assertTrue("LOAD Qwen wakes up: 9.3 s" in share); assertTrue("PROBLEM: the brackets don't fit" in share); assertTrue("ANSWER Qwen step 2" in share); assertFalse("ANSWER Qwen step 1" in share)
        assertEquals("Qwen wakes up: no room", sparkLines(SparkResults(problems = mapOf("Qwen wakes up" to "no room"))).toMap()["What went wrong"])
        assertEquals("It never got that far.", sparkLines(SparkResults(ended = "You stopped it.")).toMap()["One whole change to Cudo"])
    }

    @Test fun stopsWhenItIsTooHot() {
        assertTrue(tooHot(TOO_HOT_PHONE, 30.0)); assertTrue(tooHot(0, 43.5)); assertFalse(tooHot(VERY_HOT_PHONE, 42.0)); assertFalse(tooHot(0, null))
    }

    @Test fun saysHowBigTheDownloadIs() = assertEquals("5.4 GB", gb(MODELS.first { it.id == "9b-q4_0" }.bytes))

    @Test fun coolsDownProperly() {
        assertTrue(mayGoOn(2, false)); assertFalse(mayGoOn(3, false)); assertFalse(mayGoOn(2, true)); assertTrue(mayGoOn(1, true))
    }

    @Test fun theServerGetsTheSettingsOfTheTests() {
        val s = serverStep("/m", "x", Chip.AI, "HTP0")
        assertEquals("0", s.env["GGML_HEXAGON_HOSTBUF"])
        assertTrue(s.args.windowed(2).any { it == listOf("--reasoning-format", "deepseek") })
        assertFalse("-ngl" in serverStep("/m", "x", Chip.PROCESSOR, "none").args)
    }
}
