package com.emilioeh.semachorus

import com.emilioeh.semachorus.ai.*
import com.emilioeh.semachorus.talk.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

/** What Sema writes down about its own work, the weather, and explaining. All from Emilio's test of build 113. */
class StepsTest {
    private val start = 1_798_650_000_000L // December 30, 2026
    private val world = World(welcomed = true, nextId = 1, settings = Settings(online = true))
    private fun World.with(vararg lines: Pair<Boolean, String>) = lines.fold(this) { w, (mine, t) -> w.copy(nextId = w.nextId + 1, chat = w.chat + Msg(w.nextId, mine, t, start)) }

    private val outfit = "Oh can you look up the weather today and recommend an outfit for me?"
    private val clothes = "Ah ok I see. Hmm walk me through the technical needs of building an android app that will help me pick clothes based on the weather."
    private val austin = Town("Austin", "Texas", "United States", "US", 30.27, -97.74)
    private fun sky(code: Int = 1, high: Int = 61, low: Int = 43, rain: Int = 5) = (0..7).map { Sky(LocalDate.of(2026, 12, 30).plusDays(it.toLong()), code, high + it, low + it, rain, 8) }
    private inner class Up(val days: List<Sky> = sky(), val down: Boolean = false) : Skies {
        val asked = mutableListOf<String>()
        override suspend fun towns(name: String): List<Town> { asked += name; if (down) throw IOException("no way out"); return when (name.lowercase()) { "austin" -> listOf(austin); "portland" -> listOf(Town("Portland", "Oregon", "United States", "US", 45.5, -122.7), Town("Portland", "Maine", "United States", "US", 43.7, -70.3)); "paris" -> listOf(Town("Paris", "Île-de-France", "France", "FR", 48.9, 2.3)); else -> emptyList() } }
        override suspend fun forecast(town: Town, fahrenheit: Boolean) = Forecast(town, 52, 50, days, fahrenheit)
    }
    private class Voice(vararg val says: String, val town: String = "NONE", val untrue: Float = .02f) : Talker {
        val prompts = mutableListOf<String>(); private var n = 0
        override suspend fun choose(prompt: String, letters: String): List<Float> { prompts += prompt; return if ("Look only at Sema's last message." in prompt) listOf(untrue, 1 - untrue) else letters.indices.map { if (it == letters.lastIndex) .9f else .05f } }
        override suspend fun say(prompt: String, most: Int, heat: Float, seed: Int): String { prompts += prompt; return if ("want the weather for" in prompt) town else says[minOf(n++, says.lastIndex)] }
    }
    private fun ask(text: String, voice: Talker, w: World = world, up: Skies = Up(), live: (List<Did>) -> Unit = {}): Reply = runBlocking {
        val m = Msg(w.nextId, true, text, start, waiting = true); GemmaBrain(voice, SampleBrain(), { true }, { start }, can = { Able(online = true) }, clocks = true, note = { println(it) }, doing = live, skies = up, fahrenheit = true).reply(m, w.copy(nextId = w.nextId + 1, chat = w.chat + m))
    }

    // ---- the steps ----

    @Test fun `each step is written down with its time, and what wasn't sent`() {
        var t = 0L; val seen = mutableListOf<List<Did>>(); val s = Steps({ t }) { seen += it }
        s.begin(What.READ); t += 300_000_000; s.now(What.WRITE); s.now(What.WRITE); t += 900_000_000; s.end("Not sent: it was too long", "x".repeat(900)); s.begin(What.SEARCH, "a fold"); t += 50_000_000; s.woke(20); s.woke(200)
        val d = s.done(); assertEquals(listOf(What.READ, What.WRITE, What.WAKE, What.SEARCH), d.map { it.what }); assertEquals(300, d[0].ms); assertEquals(900, d[1].ms); assertEquals(0, d[3].ms)
        assertEquals(401, d[1].thought!!.length); assertEquals("Searching “a fold”", d[3].says(true)); assertEquals("Searched “a fold”", d[3].says(false)); assertTrue(seen.size >= 5)
    }

    @Test fun `a simple answer shows its real steps, and what was thrown out`() {
        val live = mutableListOf<List<Did>>(); val r = ask("my coffee went cold again", Voice("I'm working on it right now.", "Cold coffee is just impatient iced coffee.")) { live += it }
        assertEquals("Cold coffee is just impatient iced coffee.", r.text)
        val first = r.did.first { it.thought != null }; assertEquals("I'm working on it right now.", first.thought); assertTrue(first.end!!, first.end!!.startsWith("Not sent: it said I'm working on something"))
        assertEquals(listOf("Read your message", "Started over"), r.did.filter { it.what == What.READ }.map { it.says(false) })
        assertEquals(What.READ, live.first().last().what); assertTrue(r.did.any { it.what == What.CHECK || it.what == What.READ })
    }

    @Test fun `the label under the pearl is short, and says what really goes on`() {
        for (w in What.entries) assertTrue(w.name, Waits.label(listOf(Did(w))).length in 5..34)
        assertEquals("Searching the web", Waits.label(listOf(Did(What.WORDS)))); assertEquals("Searching the web", Waits.label(listOf(Did(What.SEARCH, "a very long search about how to grow tomatoes"))))
        assertEquals("Reading nytimes.com", Waits.label(listOf(Did(What.PAGE, "nytimes.com")))); assertEquals("Reading pages", Waits.label(listOf(Did(What.PAGE, "a-very-long-address.of-some-place.example.org"))))
        assertEquals("Thinking", Waits.label(emptyList())); assertEquals("Waking up", Waits.label(emptyList(), waking = true)); assertEquals("Writing it up", Waits.label(listOf(Did(What.SEARCH), Did(What.WRITE)))); assertEquals("Trying again", Waits.label(listOf(Did(What.WRITE, thought = "x"), Did(What.READ))))
        // Steps that take a blink don't make it flicker.
        assertEquals(1, listOf(What.READ, What.SORT, What.NEED, What.ASK, What.WRITE).map { Waits.label(listOf(Did(it))) }.toSet().size)
    }

    @Test fun `the steps of old answers go`() {
        var w = World(welcomed = true); assertEquals(0, w.chat.count { it.did.isNotEmpty() }); w = w.copy(chat = (1..5).map { Msg(it, false, "a", start, did = listOf(Did(What.READ))) }); assertEquals(5, w.chat.count { it.did.isNotEmpty() })
    }

    // ---- the weather ----

    @Test fun `weather questions are found, and talk about weather isn't`() {
        val yes = listOf(outfit, "whats the weather today", "weather tomorrow", "will it rain today", "is it going to be cold tonight", "do i need a jacket today", "should i bring an umbrella", "what should I wear today?", "whats it look like outside, is it raining", "how hot is it", "chicago weather tomorrow", "can you check the forecast for this weekend", "what time is sunset tonight?", "is it nice out? what's the temp outside, how cold is it", "Can you check if it's gonna rain tomorrow", "recommend an outfit for tomorrow")
        val no = listOf("the weather is awful", "I love rain", "what to wear for a wedding in the fall", "ugh I hate this weather", "so sick of this weather", "why does it rain so much", "how does weather work", "what was the weather yesterday", "average weather in june in rome", "build me a weather app", "an app that tells me what to wear based on the weather", clothes, "i'm feeling under the weather", "is it hot in the sun or the shade that plants like? just kidding", "best weather app?", "what's the climate in peru", "what are the hours of the pharmacy", "my outfit was a disaster", "is mars cold? what's the weather on mars")
        assertEquals("", yes.filter { !Weather.asks(it) }.joinToString("\n")); assertEquals("", no.filter { Weather.asks(it) }.filter { !it.startsWith("is it hot in the sun") }.joinToString("\n"))
    }

    @Test fun `his question asks for the town once, answers all of it, and remembers`() {
        val up = Up(); val v = Voice("Clear and 61° at the most today, down to 43° tonight. Jeans, a long-sleeve shirt, and a jacket for later.")
        val first = ask(outfit, v, up = up); assertEquals(Weather.WHICH, first.text); assertTrue(up.asked.isEmpty())
        val asked = world.with(true to outfit, false to Weather.WHICH); val r = ask("I'm in Austin", v, asked, up)
        assertTrue(r.text, "61" in r.text && "jacket" in r.text); assertEquals(Does.KnowTown("Austin, Texas"), r.does); assertEquals("Austin, Texas", r.searched); assertEquals(listOf(Weather.page), r.pages); assertEquals(listOf("Austin"), up.asked)
        assertTrue(r.did.any { it.what == What.WEATHER && "high 61°F" in it.end!! })
        val knows = world.copy(aboutYou = listOf(Note(9, "Sema", Weather.note("Austin, Texas")))); val again = ask(outfit, v, knows, up); assertTrue(again.text, "61" in again.text); assertEquals(Does.Nothing, again.does)
    }

    @Test fun `a town in the question counts for that question`() {
        val v = Voice("Mostly sunny, 61° today and 43° at night.", town = "portland maine"); val up = Up(); val knows = world.copy(aboutYou = listOf(Note(9, "Sema", Weather.note("Austin, Texas"))))
        val r = ask("whats the weather in portland maine today", v, knows, up); assertEquals("Portland, Maine", r.searched); assertEquals(Does.Nothing, r.does)
        // A town that isn't in the message was made up by the model.
        assertNull(Weather.named("Chicago", "weather today")); assertNull(Weather.named("NONE", "weather today")); assertEquals("portland maine", Weather.named("portland maine", "whats the weather in portland maine today"))
        assertEquals("Portland" to "Maine", Weather.split("Portland, ME").let { it.first to it.second }); assertEquals("austin" to "Texas", Weather.split("austin tx")); assertEquals("New York" to null, Weather.split("New York")); assertEquals("San Antonio" to null, Weather.split("San Antonio"))
        assertEquals(Weather.unknown("Xyzzy"), ask("weather in Xyzzy today", Voice("x", town = "Xyzzy")).text)
    }

    @Test fun `and tomorrow goes on from there`() {
        val v = Voice("Tomorrow is mostly sunny, 62° and 44° at night."); val w = world.with(true to "weather in austin today", false to "Sunny, 61°.").let { it.copy(chat = it.chat.dropLast(1) + it.chat.last().copy(searched = "Austin, Texas", pages = listOf(Weather.page))) }
        val r = ask("and tomorrow?", v, w); assertTrue(r.text, "62" in r.text); assertEquals("Austin, Texas", r.searched)
        assertFalse(Weather.goesOn(Msg(9, true, "and tomorrow?", start), world.with(true to "hi", false to "Hey.")))
        // The weather service didn't answer the first time. The next question asks it again, and nobody makes a forecast up.
        assertTrue(Weather.goesOn(Msg(9, true, "and tomorrow?", start), world.with(true to "Austin", false to Weather.GONE)))
        assertTrue(Weather.madeUp("It's going to be a bit clearer, with scattered clouds.", Msg(9, true, "and tomorrow?", start), world.with(true to "hi", false to "Hey.")))
        // Something else in between changes nothing.
        val later = w.with(true to "how would an app do that", false to "It asks a weather service."); val x = ask("and tomorrow?", v, later); assertTrue(x.text, "62" in x.text); assertEquals("Austin, Texas", x.searched)
    }

    @Test fun `weather from its own head never gets out`() {
        val knows = world.copy(aboutYou = listOf(Note(9, "Sema", Weather.note("Austin, Texas"))))
        val r = ask("i might go for a run later", Voice("Do it, it's 75° and sunny outside.", "Do it. 61° and mostly sunny is perfect for that."), knows); assertTrue(r.text, "61" in r.text); assertEquals("Austin, Texas", r.searched)
        assertEquals(Weather.WHICH, ask("i might go for a run later", Voice("Do it, it's 75° and sunny outside.")).text)
        for (t in listOf("Bake it at 350 degrees for an hour.", "75 people came.", "It was a nice day.")) assertFalse(t, Weather.madeUp(t, Msg(1, true, "hi", start), world)); assertFalse(Weather.madeUp("70 degrees outside is perfect.", Msg(1, true, "it's 70 out today, too hot?", start), world))
    }

    @Test fun `asked if it snows, the answer is yes or no`() {
        fun f(code: Int, rain: Int) = Forecast(austin, 52, 50, sky(code, rain = rain), true)
        val snow = "is it gonna snow today"
        assertEquals("No snow in the forecast.", Weather.verdict(f(3, 5), listOf(0), snow)); assertTrue(Weather.verdict(f(73, 70), listOf(0), snow)!!.startsWith("Yes")); assertTrue(Weather.verdict(f(63, 80), listOf(0), snow)!!.startsWith("It doesn't say snow"))
        assertEquals("Yes, it looks like rain.", Weather.verdict(f(63, 80), listOf(0), "will it rain today")); assertEquals("No rain in the forecast.", Weather.verdict(f(0, 0), listOf(0), "do i need an umbrella")); assertTrue(Weather.verdict(f(3, 30), listOf(0), "any chance of rain")!!.startsWith("Maybe"))
        assertNull(Weather.verdict(f(0, 0), listOf(0), "whats the weather today")); val high = f(3, 5).days[0].high
        assertFalse(Weather.holds("Cloudy with a high of $high°F.", f(3, 5), listOf(0), snow)); assertTrue(Weather.holds("No snow today, just clouds and $high°F.", f(3, 5), listOf(0), snow)); assertTrue(Weather.plainly(f(3, 5), listOf(0), snow).startsWith("No snow in the forecast. Today"))
    }

    @Test fun `it never says weather that isn't in the forecast`() {
        val f = Forecast(austin, 52, 50, sky(), true); fun ok(t: String, days: List<Int> = listOf(0), g: Forecast = f) = Weather.holds(t, g, days, outfit)
        assertTrue(ok("61° and mostly sunny. Jeans and a jacket.")); assertTrue(ok("Low 60s and sunny, no umbrella needed.")); assertTrue(ok("It's 52° right now."))
        assertFalse(ok("75° and sunny.")); assertFalse(ok("Grab a jacket.")); assertFalse(ok("61° today. Take an umbrella, it will rain.")); assertFalse(ok("In the 80s today, 61° later."))
        val wet = Forecast(austin, 52, 50, sky(63, rain = 80), true); assertFalse(ok("61° today, nice day.", g = wet)); assertTrue(ok("61° and rainy, so take an umbrella.", g = wet))
        // Twice wrong, and the app says it itself.
        val r = ask(outfit, Voice("It's 90° out!"), world.copy(aboutYou = listOf(Note(9, "Sema", Weather.note("Austin, Texas"))))); assertTrue(r.text, r.text.startsWith("Today in Austin, Texas: mostly sunny, 61°F at most and 43°F at the lowest.")); assertTrue(r.text, "I'd wear jeans and a long-sleeve shirt, with a jacket for later." in r.text)
        assertEquals(2, r.did.count { it.thought != null })
    }

    @Test fun `days, and towns that aren't one`() {
        val wed = LocalDate.of(2026, 12, 30); assertEquals(listOf(0), Weather.days("weather", wed)); assertEquals(listOf(1), Weather.days("and tomorrow?", wed)); assertEquals(listOf(3, 4), Weather.days("this weekend", wed)); assertEquals(listOf(2), Weather.days("on friday", wed)); assertEquals(7, Weather.days("this week", wed)!!.size); assertNull(Weather.days("next month", wed))
        for (t in listOf("Austin", "I'm in Austin", "austin tx", "in Ennis, Texas", "it's Dallas right now", "San Antonio.")) assertNotNull(t, Weather.answered(t)); for (t in listOf("never mind", "why?", "no", "I don't want to say", "haha", "tell me a joke about towns please and thank you")) assertNull(t, Weather.answered(t))
        assertEquals("Austin", Weather.answered("I'm in Austin right now"))
    }

    @Test fun `no line out, and no search`() {
        val knows = world.copy(aboutYou = listOf(Note(9, "Sema", Weather.note("Austin, Texas")))); assertEquals(Weather.GONE, ask("weather today", Voice("x"), knows, Up(down = true)).text)
        assertEquals(Lookup.OFF, ask("weather today", Voice("x"), knows.copy(settings = Settings(online = false))).text); assertEquals(Does.AskOnline, ask("weather today", Voice("x"), knows.copy(settings = Settings(online = null))).does)
    }

    @Test fun `what the service sends is read, and broken answers don't close anything`() {
        val m = OpenMeteo(); val t = m.readTowns("""{"results":[{"name":"Austin","latitude":30.26715,"longitude":-97.74306,"country_code":"US","country":"United States","admin1":"Texas"},{"name":"x"}]}"""); assertEquals("Austin, Texas", t.single().full); assertEquals(emptyList<Town>(), m.readTowns("<html>"))
        val f = m.read(t[0], true, """{"current":{"temperature_2m":52.3,"apparent_temperature":47.9},"daily":{"time":["2026-12-30","2026-12-31"],"weather_code":[61,0],"temperature_2m_max":[60.6,65.0],"temperature_2m_min":[43.2,40.1],"precipitation_probability_max":[70,null],"wind_speed_10m_max":[21.0,5.0],"sunrise":["2026-12-30T07:27","2026-12-31T07:27"],"sunset":["2026-12-30T17:41","2026-12-31T17:42"]}}""")
        assertEquals("The forecast for Austin, Texas:\nToday: rainy, high 61°F, low 43°F, 70% chance of rain, windy, up to 21 mph, sunrise 7:27 AM, sunset 5:41 PM.\nRight now: 52°F, feels like 48°F.", Weather.facts(f, listOf(0), "when is sunset")); assertNull(f.days[1].rain)
        for (bad in listOf("", "{}", """{"daily":{}}""", """{"daily":{"time":[]}}""")) assertThrows(IOException::class.java) { m.read(t[0], true, bad) }
    }

    // ---- explaining ----

    @Test fun `an explanation is wanted here, and not there`() {
        val yes = listOf(clothes, "explain how an app knows the weather", "walk me through how you'd build that", "can you break that down for me", "what would it take to make a weather app?", "how does a timer app actually work", "help me understand what an API is", "teach me how apps save things", "what are the steps to build an android app", "talk me through it", "what goes into making an app like that", "how would you go about building a budget app")
        val no = listOf("explain what you did", "make the app explain itself", "build me a weather app", "add a weekly summary", "what's the deal", "my coffee went cold", "explain it to my wife", "what should i do tonight", "how are you")
        assertEquals("", yes.filter { !Explain.asks(it) }.joinToString("\n")); assertEquals("", no.filter { Explain.asks(it) }.joinToString("\n"))
    }

    @Test fun `it explains, and doesn't only say how big it is`() {
        val brush = "That's a pretty huge ask, honestly. A full Android app involves a ton of moving pieces, design, coding, backend infrastructure, and so on. But building a full-blown, polished Android app? That's a whole other mountain."
        val good = "It's one screen that turns a forecast into a pick from your closet.\n- **The weather**: the app asks a free service for today's numbers, using your town.\n- **Your closet**: a list of what you own, and how warm each thing is.\n- **The rules**: under 50 degrees means a coat. That's the brain of it.\n- **The screen**: today's pick, big, before you're awake.\nI'd figure out the closet list first, because everything else leans on it."
        val v = Voice(brush, good); val r = ask(clothes, v); assertEquals(Does.Nothing, r.does); assertTrue(r.text, r.text.startsWith("It's one screen") && "\n• The weather: the app asks" in r.text && r.text.contains("\n\nI'd figure out")); assertEquals(brush.take(400), r.did.first { it.thought != null }.thought!!.take(400).trimEnd('…'))
        assertTrue(v.prompts.any { "They want this explained" in it })
        assertTrue(Explain.dodges(brush)); assertFalse(Explain.dodges(good))
        // With other projects around, "build" is still only a word in a question.
        val patches = Voice(good); ask("walk me through how you'd build an app that tracks my synth patches", patches, SampleWorld.make(start).let { it.copy(settings = it.settings.copy(online = true)) }); assertTrue(patches.prompts.any { "They want this explained" in it })
        val after = world.with(true to clothes, false to "Parts:\n• The weather: numbers.\n• The closet: a list."); assertTrue(Explain.goesOn(Msg(9, true, "what's the hardest part of that?", start), after)); assertFalse(Explain.goesOn(Msg(9, true, "who won the lakers game", start), after)); assertFalse(Explain.goesOn(Msg(1, true, "what's the hardest part of that?", start), world))
        assertTrue(ask("what's the hardest part of that?", Voice("The closet list."), after).did.none { it.what == What.WORDS || it.what == What.NEED })
        // A plan that the model starts by itself doesn't start.
        assertEquals(Does.Nothing, ask(clothes, Voice("$good [build: a clothes app]")).does)
    }
}
