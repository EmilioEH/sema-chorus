package com.emilioeh.semachorus

import com.emilioeh.semachorus.ai.*
import com.emilioeh.semachorus.talk.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * The 30 messages of the blind voice test (trial/voice), three times each, but through the app's own path: with the
 * facts the app writes, the checks and the second tries. Compare it with trial/voice/answers.json, where the models
 * answered on their own. "fresh" is 30 more that nothing was tuned on. A computer can't count what is untrue, so this only writes the replies down for reading.
 */
class NinetyCheck {
    private val now = 1_798_594_800_000L // December 29, 2026, 7:40 in the evening
    private val sample = SampleWorld.make(now).let { it.copy(settings = it.settings.copy(online = true)) }
    private val out = File("ninety-check.txt")
    private fun log(s: String) { println(s); out.appendText(s + "\n") }

    @Test fun ninety() {
        val model = System.getenv("GEMMA"); val part = System.getenv("PART").orEmpty()
        assumeTrue("no model here", model != null && (part.startsWith("ninety") || part.startsWith("fresh") || part.startsWith("duo")))
        out.delete()
        val talker = ComputerTalker(model!!, System.getenv("ENGINE"))
        val notes = mutableListOf<String>()
        // "A writes, B checks", on the same messages. A is the model that writes the code.
        val duo = if (part.startsWith("duo")) TestDuo(ComputerTalker(System.getenv("CODER")!!, System.getenv("ENGINE"), WRITER.context), talker) else null
        val brain = GemmaBrain(talker, SampleBrain(), { true }, { now }, { notes += it }, look = if (duo != null) Looks() else null, duo = duo, clocks = duo != null)
        val messages = Json.parseToJsonElement(javaClass.getResource(if ("fresh" in part) "/voice-messages-fresh.json" else "/voice-messages.json")!!.readText()).jsonArray.map { it.jsonObject }
        // One computer for each try.
        val tries = part.substringAfter('-', "").toIntOrNull()?.let { listOf(it) } ?: listOf(1, 2, 3)
        runBlocking {
            for (n in tries) for (m in messages) {
                fun text(key: String) = m.getValue(key).jsonPrimitive.content
                val before = m["before"]?.jsonArray.orEmpty().map { (who, words) -> who.jsonPrimitive.content to words.jsonPrimitive.content }
                var world = sample
                for ((who, words) in before) world = world.copy(nextId = world.nextId + 1, chat = world.chat + Msg(world.nextId, who == "user", words, now, light = who != "user"))
                val msg = Msg(world.nextId, true, text("text"), now, waiting = true)
                world = world.copy(nextId = world.nextId + 1, chat = world.chat + msg)
                talker.again = (n - 1) * 101; notes.clear()
                val r = brain.reply(msg, world)
                log("ANSWER ${text("id")}.$n | ${text("text")} | ${r.text.replace("\n", " / ")}${if (r.does == Does.Nothing) "" else " [does: ${r.does}]"} | ${notes.joinToString(" ").replace("\n", " / ")}${r.took?.let { " | $it" }.orEmpty()}")
            }
        }
    }
}
private operator fun JsonElement.component1() = jsonArray[0]
private operator fun JsonElement.component2() = jsonArray[1]

/** Two voices for a test. [fits] says whether both can stay loaded. */
class TestDuo(private val a: Talker, private val b: Talker, var fits: Boolean = false, override var on: Boolean = true) : Duo {
    var fell: String? = null
    override suspend fun together() = fits
    override suspend fun fellApart(why: String) { fell = why; fits = false }
    override fun writer(together: Boolean) = a
    override fun checker(together: Boolean) = b
}
