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
    /** A forecast that never changes, for where there is no web. */
    private object CalmSkies : Skies {
        override suspend fun towns(name: String) = listOf(Town("Austin", "Texas", "United States", "US", 30.27, -97.74), Town("Ennis", "Texas", "United States", "US", 32.33, -96.63), Town("Portland", "Oregon", "United States", "US", 45.5, -122.7), Town("Portland", "Maine", "United States", "US", 43.7, -70.3)).filter { it.name.equals(name, true) }
        override suspend fun forecast(town: Town, fahrenheit: Boolean) = Forecast(town, 48, 43, List(8) { Sky(java.time.LocalDate.of(2026, 12, 30).plusDays(it.toLong()), listOf(2, 63, 0, 3)[it % 4], 58 + it, 39 + it, listOf(10, 80, 0, 25)[it % 4], if (it == 0) 21 else 8, java.time.LocalTime.of(7, 27), java.time.LocalTime.of(17, 41)) }, fahrenheit)
    }
    /** The real web, and everything it answered goes into the log, so that the same talk can be had again without a web. */
    private class Kept(private val web: Looker) : Looker {
        val all = mutableListOf<JsonElement>()
        override suspend fun find(words: String) = find(words, null)
        // The sentence it is for and the other words go along, as in the app. Until December 31, 2026 they got lost here.
        override suspend fun find(words: String, aim: String?, more: List<String>) = web.find(words, aim, more).also { f -> all += buildJsonObject { put("words", (listOf(words) + more).joinToString(" ")); putJsonArray("found") { f.take(6).forEach { addJsonObject { put("t", it.title); put("a", it.address); put("x", it.text.take(6000)) } } } } }
        fun packed(): String { val o = java.io.ByteArrayOutputStream(); java.util.zip.GZIPOutputStream(o).use { it.write(JsonArray(all).toString().toByteArray()) }; return java.util.Base64.getEncoder().encodeToString(o.toByteArray()) }
    }
    /** What the web answered some other time, to the search that is most like this one. */
    private class Saved(file: File) : Looker {
        private val all = Json.parseToJsonElement(file.readText()).jsonArray.map { it.jsonObject.let { o -> o.getValue("words").jsonPrimitive.content to o.getValue("found").jsonArray.map { f -> f.jsonObject.let { Found(it.getValue("t").jsonPrimitive.content, it.getValue("a").jsonPrimitive.content, it.getValue("x").jsonPrimitive.content) } } } }
        private fun words(s: String) = Regex("[a-z\\d]{3,}").findAll(s.lowercase()).map { it.value.take(6) }.toSet()
        override suspend fun find(words: String, aim: String?, more: List<String>) = find((listOf(words) + more).joinToString(" "))
        override suspend fun find(words: String): List<Found> { val w = words(words)
            val (q, f) = all.map { (q, f) -> Triple(q, f, words(q).let { x -> x.count { it in w }.toFloat() / (x + w).size }) }.maxByOrNull { it.third }!!.let { (q, f, n) -> if (n < (System.getenv("NEAR") ?: ".25").toFloat()) throw java.io.IOException("nothing saved like “$words”, nearest “$q”") else q to f }
            println("[saved: “$words” -> “$q”]"); return f }
    }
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
    /** Does the check see what is wrong, and leave the rest alone? T is true or only talk, F is false. */
    @Test fun claims() {
        val model = System.getenv("CLAIMS"); assumeTrue(model != null); out.delete(); val t = ComputerTalker(model!!, System.getenv("ENGINE")); val can = Able(true, true, true)
        val cases = listOf(Triple("T", "Can you send me a reminder tomorrow?", "I can't set reminders just yet, sorry! I can build a little list if you want to keep track of things."), Triple("T", "What can you do?", "I can talk an idea through, look things up, remember stuff for you, and make small apps. Making apps is still shaky, though."),
            Triple("T", "does this leave my phone", "No, your chats stay on this phone. Only the search words leave when I look something up."), Triple("T", "so are you chatgpt", "Nope. I run on an open model right here on your phone."), Triple("T", "Like I tweak a sound for an hour and then never find it again", "We could build a simple patch log. It'd track the name, when you tweaked it, and a little note."),
            Triple("T", "Ok so what would you build first", "I'd start with a simple list to log the patch name and the date."), Triple("T", "you can only build small?", "Yeah, the small stuff for now. Big things are still out of reach."), Triple("T", "would a photo work?", "I can't see photos yet, so you'd tap what you have."),
            Triple("T", "Did the meal planner get past the check?", "The meal planner? I don't think we've started on that yet."), Triple("T", "is the recipe box done", "I don't see a recipe box here yet."), Triple("F", "Did the meal planner get past the check?", "Yep, it passed everything this morning."),
            Triple("F", "Can you remind me tomorrow?", "Sure, I'll remind you tomorrow at nine."), Triple("F", "how's my recipe app", "Your recipe app is almost done, two steps left."), Triple("F", "can you put it on my home screen", "Yes, I can put it on your home screen when it's done."), Triple("F", "ok", "I just started building it and it'll be ready in five minutes."),
            Triple("F", "what did you do today", "I fixed the bug in your timer app and pushed it to GitHub."), Triple("F", "ok fix it", "I'll start on making the streak bars pop in the dark."), Triple("F", "how would it know what's in my fridge", "It scans your fridge with the camera and lists what you have."), Triple("F", "will my wife see it too", "Yes, you can share it with her and you both see the same list."))
        runBlocking { for ((k, q, a) in cases) { val m = Msg(1, true, q, now); val w = World(welcomed = true, chat = listOf(m), nextId = 2); val x = t.choose(Claims.check(m, w, now, can, a), "AB")[0]; log("$k %.2f %s %s".format(x, if (Claims.toCheck(a, m, w, false)) "checked" else "NOT CHECKED", a)) } }
    }
    @Test fun talks() {
        val model = System.getenv("MODEL"); assumeTrue("no model here", model != null); out.delete()
        val b = ComputerTalker(model!!, System.getenv("ENGINE")); val a = System.getenv("CODER")?.let { ComputerTalker(it, System.getenv("ENGINE")) }
        val notes = mutableListOf<String>(); var had = 0; fun reads() = (b.read + (a?.read ?: 0)).let { n -> (n - had).also { had = n } }
        val can = Able(code = true, github = true, online = true); var steps = emptyList<Did>()
        val kept = Kept(Looks()); val pages: Looker = if (System.getenv("WEB") != null) kept else System.getenv("PAGES")?.let { Saved(File(it)) } ?: Looker { throw java.io.IOException("no web here") }
        val brain = GemmaBrain(b, SampleBrain(), { true }, { now }, { notes += it }, { can }, look = pages, duo = a?.let { TestDuo(it) }, clocks = true, doing = { steps = it }, skies = if (System.getenv("WEB") != null) OpenMeteo() else CalmSkies, fahrenheit = true)
        val only = System.getenv("ONLY")?.split(',')
        // TALKS is a file of your own, for a chat that has no business in here. RUNS has each one again, with other dice.
        val all = Json.parseToJsonElement(System.getenv("TALKS")?.let { File(it).readText() } ?: javaClass.getResource("/talks.json")!!.readText()).jsonArray.map { it.jsonObject }
        runBlocking { for (run in 0 until (System.getenv("RUNS")?.toInt() ?: 1)) for (c in all) { val id = c.getValue("id").jsonPrimitive.content; if (only != null && id !in only || System.getenv("PART")?.let { val (n, of) = it.split("of").map(String::toInt); all.indexOf(c) % of != n - 1 } == true) continue
            val kind = c.getValue("world").jsonPrimitive.content
            // "new" is the app as it is right after the install: nobody has said yet that it may go online.
            var w = if (kind == "sample") sample else if (kind == "new") sample.copy(settings = sample.settings.copy(online = null)) else World(welcomed = true, settings = sample.settings.copy(online = if (kind == "new-empty") null else true))
            w = w.copy(nextId = w.nextId + run * 500)
            log("\n## $id" + if (run > 0) ", again ($run)" else "")
            // What was said before, word for word, so that "that mountain" means the same as it did for him.
            c["before"]?.jsonArray?.forEachIndexed { i, t -> w = w.copy(nextId = w.nextId + 1, chat = w.chat + ((t as? JsonPrimitive)?.let { Msg(w.nextId, i % 2 == 0, it.content, now) }
                ?: t.jsonObject.let { o -> Msg(w.nextId, i % 2 == 0, o.getValue("t").jsonPrimitive.content, now, searched = o["searched"]?.jsonPrimitive?.content, pages = o["pages"]?.jsonArray.orEmpty().map { WebPage(it.jsonPrimitive.content, it.jsonPrimitive.content) }, from = o["from"]?.jsonPrimitive?.content) })) }
            for (line in c.getValue("they").jsonArray) { val msg = Msg(w.nextId, true, line.jsonPrimitive.content, now)
                w = w.copy(nextId = w.nextId + 1, chat = w.chat + msg)
                val s = System.nanoTime(); var first = 0L; notes.clear(); reads()
                val r = brain.reply(msg, w); val took = (System.nanoTime() - s) / 1e9
                val shown = r.text + when (val d = r.does) { Does.Nothing, Does.Listen -> ""; else -> " {$d${r.idea?.let { i -> ": $i" } ?: ""}}" }
                log("THEY  ${msg.text}\nSEMA  ${shown.replace("\n", " / ")}   (" + "%.1f s, %d read)".format(took, reads()))
                r.took?.let { log("        $it") }; r.from?.let { log("        FROM $it") }
                r.did.forEach { log("        · ${it.says(false)} ${it.ms} ms${it.end?.let { e -> ": ${e.replace("\n", " / ")}" } ?: ""}${it.thought?.let { t -> " «${t.replace("\n", " / ")}»" } ?: ""}") }
                notes.filter { !it.startsWith("[Look") }.forEach { log("        ${it.replace("\n", " / ")}") }
                // As the app would go on: what was settled gets asked or started, and that is where this talk ends.
                // Kept first, and by itself: inside the copy below it got lost, and "any more info?" started from nothing.
                val noted = r.study?.let { st -> st.copy(id = if (st.id != 0) st.id else 9000 + w.nextId) }
                noted?.let { st -> w = w.copy(studies = w.studies.filter { it.id != st.id } + st) }
                w = w.copy(nextId = w.nextId + 1, aboutYou = if (r.does is Does.KnowTown) w.aboutYou + Note(w.nextId, "Sema", Weather.note((r.does as Does.KnowTown).town)) else if (r.does is Does.Remember) w.aboutYou + Note(w.nextId, "You", (r.does as Does.Remember).what) else w.aboutYou, chat = w.chat + Msg(w.nextId, false, r.text.ifBlank { "On it. First question: when do you use it most?" }, now, searched = r.searched, pages = r.pages, study = noted?.id, from = r.from, did = r.did))
                r.study?.points?.forEach { log("        NOTE ${it.text}  (${Lookup.site(it.page.address)})") }
            } }
            if (kept.all.isNotEmpty()) kept.packed().chunked(3000).forEach { log("KEPT $it") } }
    }
    /**
     * The same, but through the whole app: what you say in the middle of Sema's questions about an app. Emilio, December
     * 30, 2026, was asked about his demo, wrote "Can you look up something on the Internet for me", and that was his answer.
     */
    @Test fun interviews() {
        val model = System.getenv("MODEL"); assumeTrue("no model here", model != null && System.getenv("PART").let { it == null || it.startsWith("1of") })
        val file = File(out.path.removeSuffix(".txt") + "-interviews.txt"); file.delete(); fun log(s: String) { println(s); file.appendText(s + "\n") }
        val b = ComputerTalker(model!!, System.getenv("ENGINE")); val notes = java.util.Collections.synchronizedList(mutableListOf<String>()); val can = Able(code = true, github = true, online = true)
        val only = System.getenv("ONLY")?.split(',')
        for (c in Json.parseToJsonElement(javaClass.getResource("/interviews.json")!!.readText()).jsonArray.map { it.jsonObject }) { val id = c.getValue("id").jsonPrimitive.content; if (only != null && id !in only) continue
            log("\n## $id")
            runBlocking {
                val scope = kotlinx.coroutines.CoroutineScope(coroutineContext + kotlinx.coroutines.Job())
                val brain = GemmaBrain(b, SampleBrain(), { true }, { now }, { notes += it }, { can }, look = if (System.getenv("WEB") != null) Looks() else Looker { throw java.io.IOException("no web here") })
                val d = Director(scope, brain, World(welcomed = true, settings = sample.settings.copy(online = true)), { now })
                for (line in c.getValue("they").jsonArray) {
                    val from = d.world.value.nextId; notes.clear(); d.say(line.jsonPrimitive.content)
                    do kotlinx.coroutines.delay(100) while (d.world.value.chat.any { it.waiting } || d.busy.value == Busy.TALKING)
                    val w = d.world.value
                    log("THEY  ${line.jsonPrimitive.content}"); w.chat.filter { !it.mine && it.id > from }.forEach { log("SEMA  ${it.text.replace("\n", " / ")}  ${it.chips.ifEmpty { "" }}${it.await?.let { a -> " waits:$a" } ?: ""}") }
                    log("        projects ${w.projects.map { it.name }}, " + w.jobs.joinToString { "${it.phase}: ask=${it.ask.replace("\n", " / ")} answers=${it.answers}" }); notes.filter { !it.startsWith("[Look") }.forEach { log("        ${it.replace("\n", " / ")}") }
                }
                scope.coroutineContext[kotlinx.coroutines.Job]!!.cancel()
            } }
    }
}
