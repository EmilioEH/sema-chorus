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
    private val question = JSONObject(File("../spark/question.json").readText())
    private val files = question.getJSONObject("files")
    private fun said(file: String, old: String, new: String) = JSONObject().put("sees", "x").put("look", JSONArray())
        .put("edits", JSONArray().put(JSONObject().put("file", file).put("old_string", old).put("new_string", new))).toString()

    @Test fun tellsWhichAnswersCanBeUsed() {
        val item = "app/src/main/java/com/emilioeh/cudo/model/Item.kt"
        assertNull(whyUnusable(said(item, "            font = fontSize * scale", "            font = fontSize"), files))
        assertNull(whyUnusable(said("model/Item.kt", "nw = w * scale\nnh = h * scale", "nw = w"), files))
        assertEquals("edit 1 changes lines that aren't there", whyUnusable(said(item, "font = 12 * bananas", "x"), files))
        assertEquals("edit 1 is for a file it wasn't shown", whyUnusable(said("Other.kt", "a", "b"), files))
        assertEquals("the answer has no edits", whyUnusable("""{"sees":"x","look":[],"edits":[]}""", files))
        assertEquals("the answer isn't in the right form", whyUnusable("""{"sees":"x""", files))
    }

    @Test fun asksWithOtherDiceAndNothingElseChanged() {
        val body = JSONObject(withSeed(question.getJSONObject("write"), 3))
        assertEquals(3, body.getInt("seed"))
        assertFalse(body.getBoolean("cache_prompt"))
        assertEquals(question.getJSONObject("write").getJSONArray("messages").toString(), body.getJSONArray("messages").toString())
        assertEquals(1500, body.getInt("thinking_budget_tokens"))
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
        val reply = Reply("{}", 10, 4942, 2000.0, 1800, 20.0)
        val r = SparkResults(found = setOf(Chip.AI), readings = listOf(Reading(Chip.AI, Step.Kind.WRITE, LONG_PROMPT, 21.0)),
            changes = listOf(Change(Chip.AI, 1, 90.0, reply, null, 33.0, 1), Change(Chip.AI, 2, 100.0, reply, "the answer has no edits", 34.0, 2)),
            turns = listOf(Turn("Spark wakes up", 12.3)), lowestFreeMb = 3072, batteryStart = 30.0, batteryEnd = 34.0, warmest = 2)
        val lines = sparkLines(r).toMap()
        assertEquals("1 of 2 answers can be used. One took 90 seconds.", lines["Writing a real change to Cudo"])
        assertEquals("At its warmest, the phone was warm. The battery went from 30 to 34 °C.", lines["Heat"])
        assertTrue("LOAD Spark wakes up: 12.3 s" in sparkShare(r, "phone", "b1"))
        assertEquals("It never got that far.", sparkLines(SparkResults(ended = "You stopped it.")).toMap()["Writing a real change to Cudo"])
    }

    @Test fun stopsWhenItIsTooHot() {
        assertTrue(tooHot(TOO_HOT_PHONE, 30.0)); assertTrue(tooHot(0, 43.5)); assertFalse(tooHot(VERY_HOT_PHONE, 42.0)); assertFalse(tooHot(0, null))
    }

    @Test fun knowsTheRightPlace() {
        val right = question.getJSONArray("right_ways")
        assertTrue(pointedRight("""{"ways":[${right.getInt(0)}]}""", right))
        assertFalse(pointedRight("""{"ways":[]}""", right)); assertFalse(pointedRight("nonsense", right))
    }

    @Test fun theServerGetsTheSettingsOfTheTests() {
        val s = serverStep("/m", "x", Chip.AI, "HTP0")
        assertEquals("0", s.env["GGML_HEXAGON_HOSTBUF"])
        assertTrue(s.args.windowed(2).any { it == listOf("--reasoning-format", "deepseek") })
        assertFalse("-ngl" in serverStep("/m", "x", Chip.PROCESSOR, "none").args)
        assertEquals(4, sparkBench("/m", mapOf(Chip.AI to "HTP0", Chip.PROCESSOR to "none")).size)
        assertEquals(2, sparkBench("/m", mapOf(Chip.PROCESSOR to "none")).size)
    }
}
