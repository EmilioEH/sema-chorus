package com.emilioeh.semachorus

import com.emilioeh.semachorus.ai.*
import com.emilioeh.semachorus.talk.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** What a search is for goes along with it, several sides are looked at, and what is still missing gets a second look. */
class SearchTest {
    private val start = 1_800_000_000_000L
    private fun chat(vararg lines: String) = World(welcomed = true, settings = Settings(online = true)).let { w -> lines.foldIndexed(w) { i, x, l -> x.copy(nextId = x.nextId + 1, chat = x.chat + Msg(x.nextId, i % 2 == 0, l, start)) } }
    private val mountain = chat("how do we build a big android app", "That's a mountain.", "Take your time. Look at a few sources. Make some notes.")

    @Test fun `a plan has a goal and what a good answer settles, and its last search stays`() {
        val raw = "GOAL: Find out how somebody gets from an idea to a big app, when they have never made one before and work alone in the evening after the kids are in bed.\n1. What do you settle before anything gets built? | plan an app idea first steps\n2. In which order does a big app come together? | first version of an app what to include\n3. What do people get wrong with their first app? | common mistakes first time app makers"
        val m = Research.read(raw)!!; assertEquals(3, m.parts.size); assertEquals("common mistakes first time app makers", m.parts[2].words); assertEquals(m.goal, m.question); assertTrue(m.goal!!.startsWith("Find out how somebody"))
        val one = Research.read("GOAL: Find out how tall Mount Fuji is.\n1. How tall is Mount Fuji? | Mount Fuji height")!!; assertEquals("How tall is Mount Fuji?", one.question); assertEquals("Find out how tall Mount Fuji is.", one.goal)
        assertEquals("a line that lost its search still gets one", listOf("gluten free flour chocolate cake", "goes wrong baking gluten-free cake"), Research.read("GOAL: Find out which flour to use for a gluten-free chocolate cake.\n1. Which flour works? | gluten free flour chocolate cake\n2. What goes wrong when baking a gluten-free cake?")!!.parts.map { it.words })
        val p = Research.plan(mountain.chat.last(), mountain); assertTrue("how do we build a big android app" in p && "Make some notes.   <- the last message" in p)
    }

    @Test fun `what a search is for is never your own words, and never about your people`() {
        val w = chat("my boss Greg wants the report about the leaking pipes in the old north building by friday", "Ugh.", "look up how to fix that"); val m = w.chat.last()
        assertEquals("Find out how leaking pipes in an old building get fixed", Private.aim("Find out how leaking pipes in an old building get fixed.", m, w))
        assertNull("nine words in a row of yours", Private.aim("Find out what to do when somebody wants the report about the leaking pipes in the old north building.", m, w))
        assertNull(Private.aim("Find out how Greg can fix the pipes.", m, w)); assertNull(Private.aim("Find out who called from 312 555 0199.", m, w)); assertNull(Private.aim(null, m, w))
        assertEquals("Find a first synth for somebody who is four", Private.aim("Find a first synth for the user's daughter who is four.", m, w)); assertEquals("Find out what somebody can bake", Private.aim("Find out what the user can bake.", m, w))
        assertTrue(Private.aim("Find out " + "what a good answer says and ".repeat(20), m, w) == null)
    }

    /** Remembers what each search was told. */
    private class Web(val pages: (String) -> List<Found>) : Looker { val asked = mutableListOf<Triple<String, String?, List<String>>>()
        override suspend fun find(words: String) = find(words, null)
        override suspend fun find(words: String, aim: String?, more: List<String>): List<Found> { asked += Triple(words, aim, more); return pages(words) } }
    private val plan = Found("Planning", "https://plan.example.com/a", "First you write down who the app is for and what it has to do. Teams draw every screen on paper before they write anything for a big app."); private val ship = Found("Shipping", "https://ship.example.com/b", "Google Play takes a one-time fee of \$25 for every new app maker. A big app needs a privacy page before it can go live.")
    private inner class Mind(val lines: String, val settled: (String) -> Boolean = { true }, val gap: String = "NOTHING") : Talker { val prompts = mutableListOf<String>()
        override suspend fun choose(prompt: String, letters: String): List<Float> { prompts += prompt; fun yes(b: Boolean) = if (b) listOf(.9f, .1f) else listOf(.1f, .9f)
            return if ("Is that line right" in prompt) yes("made up" !in prompt.substringAfter("A line of the answer: ")) else if ("Does the answer say something about that?" in prompt) yes(settled(prompt.substringAfter("Somebody also wondered: ").lines()[0])) else letters.indices.map { if (it == 0) .1f else .9f / (letters.length - 1) } }
        override suspend fun say(prompt: String, most: Int, heat: Float, seed: Int): String { prompts += prompt; return when { "plan a web search" in prompt -> "GOAL: Find out how somebody gets from an idea to a big app.\n1. What do you settle before a big app gets built? | plan big app\n2. What does it cost to release an app? | ship app cost"; "One thing is still missing" in prompt -> gap; "A good answer settles these" in prompt -> lines; else -> "Hm." } } }
    private fun go(mind: Mind, web: Web, w: World = mountain, steps: MutableList<Did> = mutableListOf()) = runBlocking { GemmaBrain(mind, SampleBrain(), { true }, { start }, look = web, doing = { steps.clear(); steps += it }).reply(w.chat.last(), w) }

    @Test fun `one search goes out with what it is for, and only lines that the pages back up stay`() {
        val web = Web { listOf(plan, ship) }; val steps = mutableListOf<Did>()
        val r = go(Mind("You plan it first, then you build it.\n- Plan: write down who it's for.\n- Hire: made up, get twelve people.\n- Release: pay Google Play \$25 once.\n- Cost: about \$90,000.\nI'd start with the paper."), web, steps = steps)
        assertEquals("You plan it first, then you build it.\n\n• Plan: write down who it's for.\n• Release: pay Google Play \$25 once.\n\nI'd start with the paper.", r.text)
        assertEquals(listOf(Triple("plan big app", "Find out how somebody gets from an idea to a big app", listOf("ship app cost"))), web.asked)
        assertEquals("2 pages", r.from); val s = r.study!!; assertEquals("Find out how somebody gets from an idea to a big app.", s.question); assertTrue(s.points.none { "90" in it.text }); assertEquals("https://ship.example.com/b", s.points.last().page.address)
        assertEquals(listOf(What.SPLIT, What.SEARCH, What.WRITE, What.COMPARE), steps.map { it.what }); assertTrue("you see what was sent", "Find out how somebody" in steps[1].end!!)
    }

    @Test fun `what is still missing gets a search of its own, and is said when nobody knows`() {
        val web = Web { if ("cost" in it && "plan" !in it) listOf(ship) else listOf(plan) }
        val r = go(Mind("You plan it first.\n- Plan: write down who it's for.\n- Draw: every screen on paper first.", { "cost" !in it }, "- Fee: Google Play takes \$25 once for a new app maker."), web)
        assertEquals("You plan it first.\n\n• Plan: write down who it's for.\n• Draw: every screen on paper first.\n• Fee: Google Play takes \$25 once for a new app maker.", r.text)
        assertEquals(listOf("plan big app", "ship app cost"), web.asked.map { it.first }); assertTrue("What does it cost to release an app" in web.asked[1].second!!)
        assertTrue(go(Mind("You plan it first.\n- Plan: write down who it's for.\n- Draw: every screen on paper first.", { "cost" !in it }), web).text.endsWith("What I couldn't find: What does it cost to release an app?"))
        assertTrue(go(Mind("You plan it first.\n- Plan: write down who it's for.\n- Draw: every screen on paper first.", { "cost" !in it }, "- Cost: The provided text doesn't say what it costs."), web).text.endsWith("What I couldn't find: What does it cost to release an app?"))
    }

    @Test fun `what others do is a question about the world, also when it's about apps`() {
        for (t in listOf("how do people actually get their first 100 users for an app", "how do other parents do bedtime", "so how do companies name their apps")) assertTrue(t, Lookup.isHowTo(t))
        for (t in listOf("how do i open the app", "how do you make the buttons bigger", "how do people get over a breakup")) assertFalse(t, Lookup.isHowTo(t))
    }

    @Test fun `two things from two pages don't become one`() {
        // Each half stands somewhere, and all pages together look like a yes. No single page says it.
        class Mixing : Talker { var single = 0
            private val mind = Mind("You plan it first.\n- Plan: write down who it's for.\n- Ship Kit: this one costs \$25 and draws every screen for you.")
            override suspend fun choose(prompt: String, letters: String): List<Float> { val alone = listOf("plan.example.com", "ship.example.com").count { it in prompt } == 1
                return if ("Is that line right" in prompt && "Ship Kit" in prompt.substringAfter("A line of the answer: ") && alone) listOf(.4f, .6f).also { single++ } else mind.choose(prompt, letters) }
            override suspend fun say(prompt: String, most: Int, heat: Float, seed: Int) = mind.say(prompt, most, heat, seed) }
        val m = Mixing(); val r = runBlocking { GemmaBrain(m, SampleBrain(), { true }, { start }, look = Web { listOf(plan, ship) }).reply(mountain.chat.last(), mountain) }
        assertTrue(r.text, "Plan: write down" in r.text); assertFalse(r.text, "Ship Kit" in r.text); assertTrue("asked both pages", m.single >= 2)
        assertFalse(Research.canMixUp("• Test: try a hidden spot first.")); assertTrue(Research.canMixUp("• Blipblox: it's for ages 4 to 12.")); assertFalse("a step is no fact about something", Research.canMixUp("2. Design UI/UX: draw every screen before it gets built.")); assertTrue(Research.canMixUp("• Price: about 200 dollars.")); assertFalse(Research.canMixUp("It opened in 1937."))
    }

    @Test fun `your own day isn't on the web, and what a page leaves out is no answer`() {
        for (x in listOf("Should I take the car or the train then", "should i eat the soup or the salad")) assertFalse(x, Lookup.asksWorth(x))
        for (x in listOf("should i buy the pixel 11 or the galaxy s26", "should i take a bus or a cab from the airport in denver")) assertTrue(x, Lookup.asksWorth(x))
        for (x in listOf("• Travel: The provided information doesn't detail specific routes.", "• Trains: The forecasts don't offer specific information regarding delays.")) assertTrue(x, Research.saysNothing(x))
        for (x in listOf("• Blend: most brands don't include xanthan gum.", "• Bus: the A Line goes to the airport.")) assertFalse(x, Research.saysNothing(x))
        assertTrue(Research.isTrade("Minimize coupling by having functions handle one job.", "")); assertFalse(Research.isTrade("Couples with a baby need a quick start.", ""))
    }

    @Test fun `a temperature looks like one`() {
        assertEquals("Foggy with a high of 70° and a low of 48°.", Weather.signed("Foggy with a high of 70 and a low of 48."))
        for (x in listOf("A high of 70°F and a low around 48 degrees.", "Wind up to 15 mph, and 40% rain.", "Highs of 60 to 65.")) assertEquals(x, Weather.signed(x))
    }

    @Test fun `no page numbers and dates behind a line`() {
        assertEquals(listOf("• Blend: add 1 teaspoon of xanthan gum.", "• Early: go before the rush.", "• Spring: mid March (after the last frost).", "• Walk: go outside for a bit."),
            Research.lines("- Blend: add 1 teaspoon of xanthan gum (from page 4).\n- Early: go before the rush (Table for Three, 2026-10-05; Lovely Indeed, 2020-06-03).\n- Spring: mid March (after the last frost).\n- Walk: go outside for a bit (Knowles, source 3)."))
        assertTrue(Research.isTrade("Plan the whole backend, database (like MongoDB or PostgreSQL), and frontend.", "a big app that picks clothes")); assertFalse(Research.isTrade("Write down what the app has to do before anybody builds it.", ""))
    }

    @Test fun `more info goes on with the same notes, on new pages`() {
        val old = Study(7, "How do you build a big Android app?", listOf(Point("Write down who the app is for.", WebPage("Planning", "https://plan.example.com/a"), "planning it")))
        val w = chat("how do we build a big android app", "Here is how.", "Can you web search to see if there is any more info?").let { x -> x.copy(studies = listOf(old), chat = x.chat.map { if (!it.mine) it.copy(study = 7) else it }) }
        val r = go(Mind("There is a bit more.\n- Pay: \$25 once.\n- Privacy: a big app needs a privacy page."), Web { listOf(plan, ship) }, w)
        assertEquals(7, r.study!!.id); assertEquals("Write down who the app is for.", r.study!!.points[0].text); assertTrue(r.study!!.points.drop(1).all { it.page.address == "https://ship.example.com/b" }); assertFalse("plan.example.com" in r.pages.joinToString { it.address })
    }

    @Test fun `the pages leave room for the answer`() {
        val many = List(10) { Found("Page $it", "https://p$it.example.com/", "A long line about how a big app gets planned, with 12 numbers and more. ".repeat(60)) }
        val s = Research.sheet(many); assertTrue("${s.length}", s.length in 5000..11000); assertTrue("p4.example.com" in s)
        assertTrue(Research.sheet(List(10) { Found("Page $it", "https://p$it.example.com/", "1234567890 ".repeat(200)) }).length < 4500)
    }

    @Test fun `a choice between two things in the world gets looked up`() {
        for (t in listOf("is it better to learn kotlin or flutter if i only care about my own phone", "should i buy a kindle or a kobo", "should I take the train instead of flying to chicago")) assertTrue(t, Lookup.isFact(t))
        for (t in listOf("is it better to use a swipe or a button in my app", "should i go with the first or the second button", "is it better to stay home")) assertFalse(t, Lookup.isFact(t))
        val t = "is it better to learn kotlin or flutter if i only care about my own phone"; val w = chat("i have a galaxy, been thinking about learning to code for real", "Nice. What would you make first?", t)
        val web = Web { listOf(plan) }; go(Mind("Kotlin, for one phone.\n- Kotlin: made for it.\n- Flutter: made for several."), web, w); assertEquals("a talk about it is no reason to answer from memory", 1, web.asked.size)
    }
}
