package com.emilioeh.semachorus

import com.emilioeh.semachorus.ai.*
import com.emilioeh.semachorus.talk.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Whole conversations with the real models, through the app's own path. Emilio, December 30, 2026: "This just feels
 * like I'm talking to an old school chat bot". Single messages all passed before that, so these are for reading, by
 * a person, as the one who wrote them.
 */
class TalksCheck {
    private val now = 1_798_628_400_000L
    private val sample = SampleWorld.make(now).let { it.copy(settings = it.settings.copy(online = true)) }
    private val out = File(System.getenv("OUT") ?: "talks-check.txt")
    private fun log(s: String) { println(s); out.appendText(s + "\n") }
    @Test fun drafts() {
        val model = System.getenv("DRAFTS"); assumeTrue(model != null); out.delete(); val t = ComputerTalker(model!!, System.getenv("ENGINE")); val can = Able(true, true, true)
        val heat = System.getenv("HEAT")?.toFloat() ?: 1f
        for (chat in listOf(listOf("Hey sema, what can you do?", "I think along, look things up and make small apps. It's early days, so some of them need a second try.", "Oh you can only build small? That's disappointing"),
            listOf("What's the deal?"), listOf("are you chatgpt", "Nope, Sema. I live on your phone.", "So you're worse"), listOf("I scroll too much at night"),
            listOf("I wanted to make a whole app for tracking my synth patches", "The whole studio, huh. What do you lose the most?", "Like I tweak a sound for an hour and then never find it again"),
            listOf("today sucked", "Ugh. What happened?", "My boss tore into me in front of everyone"), listOf("yo", "Yo. You're up early.", "nm just eating cereal"))) {
            var w = World(welcomed = true); for ((i, c) in chat.withIndex()) w = w.copy(nextId = w.nextId + 1, chat = w.chat + Msg(w.nextId, i % 2 == 0, c, now))
            val m = w.chat.last(); val p = Conversation.prompt(m, w, now, can); log("\n${m.text}")
            runBlocking { val all = List(5) { n -> Conversation.tidy(Conversation.hear(t.say(p, 120, heat, 100 + n * 31)).text) }.filter { it.isNotBlank() }.distinct()
                val l = t.choose(Conversation.pick(m, w, all), "ABCDEFG".take(all.size)); all.forEachIndexed { i, a -> log("  %.2f %s".format(l[i], a)) } }
        }
    }
    @Test fun talks() {
        val model = System.getenv("MODEL"); assumeTrue(model != null); out.delete()
        val b = ComputerTalker(model!!, System.getenv("ENGINE")); val a = System.getenv("CODER")?.let { ComputerTalker(it, System.getenv("ENGINE")) }
        val notes = mutableListOf<String>(); var had = 0; fun reads() = (b.read + (a?.read ?: 0)).let { n -> (n - had).also { had = n } }
        val can = Able(code = true, github = true, online = true)
        val brain = GemmaBrain(b, SampleBrain(), { true }, { now }, { notes += it }, { can }, look = if (System.getenv("WEB") != null) Looks() else Looker { throw java.io.IOException("no web here") }, duo = a?.let { TestDuo(it) })
        val only = System.getenv("ONLY")?.split(',')
        val all = Json.parseToJsonElement(javaClass.getResource("/talks.json")!!.readText()).jsonArray.map { it.jsonObject }
        runBlocking { for (c in all) { val id = c.getValue("id").jsonPrimitive.content; if (only != null && id !in only || System.getenv("PART")?.let { val (n, of) = it.split("of").map(String::toInt); all.indexOf(c) % of != n - 1 } == true) continue
            var w = if (c.getValue("world").jsonPrimitive.content == "sample") sample else World(welcomed = true, settings = sample.settings)
            log("\n## $id")
            for (line in c.getValue("they").jsonArray) { val msg = Msg(w.nextId, true, line.jsonPrimitive.content, now)
                w = w.copy(nextId = w.nextId + 1, chat = w.chat + msg)
                val s = System.nanoTime(); var first = 0L; notes.clear(); reads()
                val r = brain.reply(msg, w); val took = (System.nanoTime() - s) / 1e9
                val shown = r.text + when (val d = r.does) { Does.Nothing, Does.Listen -> ""; else -> " {$d${r.idea?.let { i -> ": $i" } ?: ""}}" }
                log("THEY  ${msg.text}\nSEMA  ${shown.replace("\n", " / ")}   (%.1f s, %d read)".format(took, reads()))
                notes.filter { !it.startsWith("[Look") }.forEach { log("        ${it.replace("\n", " / ")}") }
                // As the app would go on: what was settled gets asked or started, and that is where this talk ends.
                w = w.copy(nextId = w.nextId + 1, aboutYou = if (r.does is Does.Remember) w.aboutYou + Note(w.nextId, "You", (r.does as Does.Remember).what) else w.aboutYou, chat = w.chat + Msg(w.nextId, false, r.text.ifBlank { "On it. First question: when do you use it most?" }, now, searched = r.searched))
            } } }
    }
}
