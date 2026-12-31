package com.emilioeh.semachorus

import com.emilioeh.semachorus.ai.*
import com.emilioeh.semachorus.talk.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Is the search any good? Emilio, December 31, 2026: "Sema chorus seems to just type in keywords and really miss the
 * intent and breadth", and "This web search seems like a critical part of llm tools for our use case."
 *
 * searches.json holds questions the way they come up in a chat. What each one is after, and what a good answer has to
 * cover, was written down before anybody saw an answer. This asks them all, for real, and writes down what came back.
 * A person reads that and gives the points: a small model that grades itself is always happy. The ones marked "late"
 * are only read at the very end, so that the search isn't made to fit the test.
 */
class SearchCheck {
    private val out = File(System.getenv("OUT") ?: "search-check.txt")
    private fun log(s: String) { println(s); out.appendText(s + "\n") }

    /** Counts what the phone would have to do. It keeps what it has read, so the same beginning is only read once. */
    private class Counted(private val inner: Talker) : Talker by inner {
        var asked = 0; var read = 0; var wrote = 0; private var last = ""
        private fun sees(p: String) { asked++; read += (p.length - p.commonPrefixWith(last).length) / 4; last = p }
        override suspend fun choose(prompt: String, letters: String) = inner.choose(prompt, letters).also { sees(prompt) }
        override suspend fun say(prompt: String, most: Int, heat: Float, seed: Int) = inner.say(prompt, most, heat, seed).also { sees(prompt); wrote += it.length / 4 }
        override suspend fun tell(prompt: String, most: Int, heat: Float, seed: Int, heard: (String) -> Unit) = say(prompt, most, heat, seed).also(heard)
        fun reset() { asked = 0; read = 0; wrote = 0 }
    }
    /** The real web, and everything it answered goes into the log, so that the same question can be asked again without a web. */
    private class Kept(private val web: Looker) : Looker {
        val all = mutableListOf<JsonElement>(); var ms = 0L; val sent = mutableListOf<String>()
        override suspend fun find(words: String) = find(words, null)
        override suspend fun find(words: String, aim: String?, more: List<String>): List<Found> { sent += (listOf(words) + more).joinToString(" + ") + (aim?.let { "   FOR: $it" } ?: ""); val from = System.nanoTime(); return try { web.find(words, aim, more).also { f -> all += buildJsonObject { put("words", (listOf(words) + more).joinToString(" ")); putJsonArray("found") { f.forEach { addJsonObject { put("t", it.title); put("a", it.address); put("x", it.text.take(8000)) } } } } } } finally { ms += (System.nanoTime() - from) / 1_000_000 } }
        fun packed(): String { val o = java.io.ByteArrayOutputStream(); java.util.zip.GZIPOutputStream(o).use { it.write(JsonArray(all).toString().toByteArray()) }; return java.util.Base64.getEncoder().encodeToString(o.toByteArray()) }
    }
    /** What the web answered some other time, to the search that is most like this one. */
    private class Saved(file: File) : Looker {
        private val all = Json.parseToJsonElement(file.readText()).jsonArray.map { it.jsonObject.let { o -> o.getValue("words").jsonPrimitive.content to o.getValue("found").jsonArray.map { f -> f.jsonObject.let { Found(it.getValue("t").jsonPrimitive.content, it.getValue("a").jsonPrimitive.content, it.getValue("x").jsonPrimitive.content) } } } }
        private fun words(s: String) = Regex("[a-z\\d]{3,}").findAll(s.lowercase()).map { it.value.take(6) }.toSet()
        override suspend fun find(words: String) = find(words, null)
        override suspend fun find(words: String, aim: String?, more: List<String>): List<Found> { val w = words((listOf(words) + more).joinToString(" ")); val (q, f, n) = all.map { (q, f) -> Triple(q, f, words(q).let { x -> x.count { it in w }.toFloat() / (x + w).size }) }.maxByOrNull { it.third }!!
            if (n < .25f) throw java.io.IOException("nothing saved like “$words”"); println("[saved: “$words” -> “$q”]"); return f }
    }

    @Test fun searches() {
        val model = System.getenv("MODEL"); assumeTrue("no model here", model != null && System.getenv("SEARCHES") != null); out.delete()
        val late = System.getenv("SEARCHES") == "late"; val only = System.getenv("ONLY")?.split(',')?.filter { it.isNotBlank() }.orEmpty()
        val talker = Counted(ComputerTalker(model!!, System.getenv("ENGINE"))); val notes = mutableListOf<String>(); val now = System.currentTimeMillis()
        val web = Kept(System.getenv("PAGES")?.let { Saved(File(it)) } ?: Looks())
        val brain = GemmaBrain(talker, SampleBrain(), { true }, { now }, { notes += it }, { Able(code = true, github = true, online = true) }, look = web, clocks = true, fahrenheit = true)
        val cases = Json.parseToJsonElement(javaClass.getResource("/searches.json")!!.readText()).jsonArray.map { it.jsonObject }.filter { it.getValue("late").jsonPrimitive.boolean == late }
        fun JsonObject.word(key: String) = getValue(key).jsonPrimitive.content
        fun JsonObject.words(key: String) = getValue(key).jsonArray.map { it.jsonPrimitive.content }
        runBlocking { for ((i, c) in cases.withIndex()) { val id = c.word("id")
            if (only.isNotEmpty() && id !in only || System.getenv("PART")?.let { val (n, of) = it.split("of").map(String::toInt); i % of != n - 1 } == true) continue
            var w = World(welcomed = true).let { it.copy(settings = it.settings.copy(online = true)) }
            c.words("before").forEachIndexed { n, t -> w = w.copy(nextId = w.nextId + 1, chat = w.chat + Msg(w.nextId, n % 2 == 0, t, now)) }
            val msg = Msg(w.nextId, true, c.word("ask"), now); w = w.copy(nextId = w.nextId + 1, chat = w.chat + msg); notes.clear(); talker.reset(); web.sent.clear(); web.ms = 0
            val from = System.nanoTime(); val r = brain.reply(msg, w); val took = (System.nanoTime() - from) / 1e9
            log("\n## $id\nASK    ${msg.text}\nANSWER ${r.text.replace("\n", " / ")}")
            log("COST   ${"%.0f".format(took)} s here, search ${web.ms} ms, asked ${talker.asked} times, read ${talker.read}, wrote ${talker.wrote}\nFROM   ${r.from}")
            web.sent.forEach { log("SENT   $it") }; r.pages.forEach { log("PAGE   ${it.address}") }; r.study?.points?.forEach { log("NOTE   ${it.text}  (${Lookup.site(it.page.address)})") }
            notes.filter { !it.startsWith("[Look") }.forEach { log("       ${it.replace("\n", " / ")}") }
        } }
        if (web.all.isNotEmpty() && System.getenv("PAGES") == null) web.packed().chunked(3000).forEach { log("KEPT $it") }
    }
}
