package com.emilioeh.semachorus

import com.emilioeh.semachorus.ai.*
import com.emilioeh.semachorus.talk.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Looking into something: when it happens, what gets searched, and what may stay in the answer. */
class ResearchTest {
    private val start = 1_800_000_000_000L
    private fun chat(vararg lines: String) = World(welcomed = true, settings = Settings(online = true)).let { w -> lines.foldIndexed(w) { i, x, l -> x.copy(nextId = x.nextId + 1, chat = x.chat + Msg(x.nextId, i % 2 == 0, l, start)) } }

    @Test fun `trade words stay out, unless you use them yourself`() {
        assertTrue(Research.isTrade("Supply needed parts with dependency injection.", "how do i design an app")); assertFalse(Research.isTrade("Supply needed parts with dependency injection.", "what is dependency injection"))
        assertFalse(Research.isTrade("Draw every screen on paper before you build it.", "how do i design an app"))
        val all = listOf("Use a domain layer.", "Draw it first.", "Show it to a friend.", "Fix what confuses them.")
        assertEquals(all.drop(1), Research.everyday(all, "how", 3) { it }); assertEquals("too few without it", all, Research.everyday(all, "how", 4) { it })
        assertFalse(Lookup.isCoding("Android app design process")); assertTrue(Lookup.isCoding("jetpack compose predictive back"))
    }

    @Test fun `it knows when you want it done properly`() {
        for (t in listOf("Take your time. Look at a few sources. Make some notes.", "No not a small app. A big app. Web search to figure it out.", "Try figuring out how to design an android app.", "do some research on why toddlers wake up early", "compare a heat pump and a gas furnace for me", "can you look into how to grow them", "dig into what makes that hard")) assertTrue(t, Research.wants(t))
        for (t in listOf("take your time lol", "I need to figure out who ate my lunch", "compared to that, mine is boring", "what a day", "how tall is the eiffel tower", "make it blue", "yo", "I looked into the fridge and there was nothing", "what's for dinner")) assertFalse(t, Research.wants(t))
        for (t in listOf("No not a small app. A big app. Web search to figure it out.", "Can you web search to see if there is any more info?", "ok look it up", "google why the tips turn brown", "can you check online if that's right")) assertTrue(t, Lookup.wants(t))
        for (t in listOf("I want an app that lets me look up recipes", "my mom always googles everything", "it should have a search button", "things are looking up", "I searched the web for hours")) assertFalse(t, Lookup.wants(t))
    }

    @Test fun `the question comes from the whole chat`() {
        val w = chat("how do we build a big android app", "That's a mountain.", "No not a small app. A big app. Web search to figure it out.")
        val p = Research.meant(w.chat.last(), w); assertTrue("how do we build a big android app" in p); assertTrue("A big app. Web search to figure it out.   <- the last message" in p)
        val m = Research.read("QUESTION: What are the steps to build a big Android app?\n1. planning it | how to plan a large android app\n2. what tools | android app development tools kotlin\n3. releasing it | publish android app google play steps")!!
        assertEquals("What are the steps to build a big Android app?", m.question); assertEquals(3, m.parts.size); assertEquals("planning it", m.parts[0].what); assertEquals("publish android app google play steps", m.parts[2].words)
        assertEquals("how to boil eggs", Research.read("QUESTION: How do you boil eggs?\nSEARCH: \"how to boil eggs\"")!!.parts.single().words); assertNull(Research.read("I don't know"))
    }

    private val pages = mapOf("plan" to Found("Planning", "https://plan.example.com/a", "First you write down who the app is for and what it has to do. Teams draw every screen on paper before they write code."), "ship" to Found("Shipping", "https://ship.example.com/b", "Google Play takes a one-time fee of $25. Google keeps 15% of what an app earns. Every app needs a privacy policy before it can go live."))
    private inner class Mind(val lines: String, val notes: (String) -> String = { if ("plan.example" in it) "- Write down who the app is for before any code.\n- Draw every screen on paper before writing code.\n- It takes 14 weeks to plan an app well." else "- Google Play takes a one-time fee of \$25.\n- Google keeps 15% of what an app earns, from the first sale on." }, val expert: String? = null) : Talker {
        val prompts = mutableListOf<String>()
        override suspend fun choose(prompt: String, letters: String): List<Float> { prompts += prompt; if ("Do they get that right away" in prompt) return if (expert != null && expert in prompt) listOf(.1f, .9f) else listOf(.9f, .1f); return if ("Does the page say that?" in prompt || "something new?" in prompt || "Does that tell them at least a part" in prompt) listOf(.9f, .1f) else if ("Is that line right" in prompt) (if ("made up" in prompt.substringAfter("A line of the answer: ")) listOf(.1f, .9f) else listOf(.9f, .1f)) else letters.indices.map { if (it == 0) .1f else .9f / (letters.length - 1) } }
        override suspend fun say(prompt: String, most: Int, heat: Float, seed: Int): String { prompts += prompt; return when { "Write exactly four lines" in prompt -> "QUESTION: How do you build a big Android app?\n1. planning it | plan big android app\n2. releasing it | ship android app google play"; "Write exactly two lines" in prompt -> "QUESTION: Why do you plan an app first?\nSEARCH: plan app first why"; "What the pages say" in prompt -> "All of the pages together say a lot."; "Write down what this page says" in prompt -> notes(prompt); "Your notes from the web" in prompt -> lines; else -> "Hm." } }
    }
    private fun go(mind: Mind, w: World, steps: MutableList<Did> = mutableListOf()) = runBlocking { GemmaBrain(mind, SampleBrain(), { true }, { start }, look = { words -> listOf(pages.getValue(if ("plan" in words) "plan" else "ship")) }, doing = { steps.clear(); steps += it }).reply(w.chat.last(), w) }

    @Test fun `it writes notes from each page, and answers from those that hold`() {
        val w = chat("how do we build a big android app", "That's a mountain.", "Take your time. Look at a few sources. Make some notes."); val steps = mutableListOf<Did>()
        val r = go(Mind("You plan it first, then you build it.\n1. Plan: write down who it's for.\n2. Hire: made up, get twelve people.\n3. Release: pay Google Play \$25 once.\n4. Cost: about \$90,000.\nI'd start with the paper."), w, steps)
        assertEquals("You plan it first, then you build it.\n\n1. Plan: write down who it's for.\n2. Release: pay Google Play \$25 once.\n\nI'd start with the paper.", r.text)
        assertEquals("2 pages", r.from); assertEquals(listOf("https://plan.example.com/a", "https://ship.example.com/b"), r.pages.map { it.address })
        val s = r.study!!; assertEquals("How do you build a big Android app?", s.question); assertEquals("14 isn't on the page", 4, s.points.size); assertTrue(s.points.none { "14" in it.text })
        assertEquals(listOf(What.SPLIT, What.SEARCH, What.PAGE, What.SEARCH, What.PAGE, What.WRITE, What.COMPARE), steps.map { it.what }); assertEquals("Reading plan.example.com", steps[2].says(true))
    }

    @Test fun `a note for experts stays out, unless nothing else came back`() {
        val w = chat("how do we build a big android app", "That's a mountain.", "Look at a few sources."); val lines = "You plan it first.\n1. Plan: write down who it's for.\n2. Release: pay Google Play once."
        val s = go(Mind(lines, { if ("plan.example" in it) "- Write down who the app is for before any code.\n- Draw every screen on paper before writing code.\n- Say in one sentence what it has to do for them." else "- Google Play takes a one-time fee of \$25.\n- Google keeps 15% of what an app earns, from the first sale on." }, "Google keeps"), w).study!!
        assertEquals(4, s.points.size); assertTrue(s.points.none { "Google keeps" in it.text })
        assertEquals(4, go(Mind(lines, expert = "e"), w).study!!.points.size)
    }

    @Test fun `when the answer doesn't hold, the notes are the answer`() {
        val r = go(Mind("All made up.\n1. One: made up.\n2. Two: made up."), chat("how do we build a big android app", "That's a mountain.", "Look at a few sources."))
        assertTrue(r.text, r.text.startsWith("I couldn't put it together nicely") && "• Google Play takes a one-time fee of \$25." in r.text)
    }

    @Test fun `more info goes on with the same notes, on new pages`() {
        val old = Study(7, "How do you build a big Android app?", listOf(Point("Write down who the app is for before any code.", WebPage("Planning", "https://plan.example.com/a"), "planning it")))
        val w = chat("how do we build a big android app", "Here is how.", "Can you web search to see if there is any more info?").let { x -> x.copy(studies = listOf(old), chat = x.chat.map { if (!it.mine) it.copy(study = 7) else it }) }
        assertEquals(old, Research.goesOn(w.chat.last(), w)); val r = go(Mind("There is a bit more.\n1. Pay: \$25 once.\n2. Privacy: every app needs a policy."), w)
        assertEquals(7, r.study!!.id); assertEquals(3, r.study!!.points.size); assertEquals("Write down who the app is for before any code.", r.study!!.points[0].text)
    }

    @Test fun `it never says that it read something it didn't`() {
        assertTrue(Pretend.toHaveRead("I've seen a few guides, and it seems like you'd start with sketching out the user flow on paper.")); assertTrue(Pretend.toHaveRead("From what I've read online, kids need more sleep."))
        for (t in listOf("You'd start with the page that people see first.", "I'd read the manual first.", "I found that funny.", "The guide dog did great.", "I looked, and found nothing.")) assertFalse(t, Pretend.toHaveRead(t))
        assertEquals("You'd start with sketching out the user flow on paper. Then you build.", Pretend.without("I've seen a few guides, and it seems like you'd start with sketching out the user flow on paper. Then you build."))
    }

    @Test fun `what isn't there is said, and the steps are counted again`() {
        assertEquals("Do this.\n\n1. A: b.\n2. C: d.\n\nI found nothing solid on the costs.", Research.put(listOf("Do this.", "1. A: b.", "4. C: d."), listOf("The costs")))
        assertEquals(listOf("Hi there.", "1. Plan: do it.", "• Second: yes."), Research.lines("## Steps\nHi there.\n1) **Plan:** do it. [1, 2]\n- Second: yes (note 3).").map { it.replace("Second: yes.", "Second: yes.").replace("yes .", "yes.") })
        assertEquals(listOf("For a big app, plan first."), Research.lines("Hey! So, for a big app, plan first."))
        assertEquals(listOf("Android app architecture large scale", "live weather data in an app"), Research.read("QUESTION: How do you make live weather and architecture work in an Android app?\n1. Android app architecture large scale\n2. live weather data in an app")!!.parts.map { it.words })
        assertEquals(listOf("essential parts of an Android app", "android app design"), Research.read("QUESTION: How do you design a complex Android app?\n1. essential parts of an Android app | architecture patterns\n2. x y | android app design")!!.parts.map { it.words })
        assertTrue(Research.same("Google Play takes a one-time fee of \$25.", "There is a one-time fee of \$25 that Google Play takes.")); assertFalse(Research.same("Draw every screen on paper.", "Every app needs a privacy policy."))
    }

    @Test fun `sentences that hold stay`() = runBlocking {
        assertEquals("It costs 5. It is blue.", Lookup.held("It costs 5. It is blue. Shops sell it for 3. They are cheap.") { "3" !in it })
        assertEquals("", Lookup.held("One. It two.") { false })
    }

    @Test fun `when all pages together are too much, each is read by itself`() {
        val steps = mutableListOf<Did>(); val r = go(Mind("Write down who it's for first. This part is made up. It's fun."), chat("look up why teams draw an android app on paper first"), steps)
        assertEquals("$steps", "Write down who it's for first.", r.text); assertEquals("1 page", r.from); assertTrue(What.PAGE in steps.map { it.what }); assertTrue(r.study!!.points.isNotEmpty())
        runBlocking { val said = mutableListOf<String>(); Lookup.held("Play Super Mario Bros. Wonder with them. It's easy.") { said += it; true }; assertEquals(listOf("Play Super Mario Bros. Wonder with them.", "It's easy."), said) }
    }

    @Test fun `a plain question stays a plain question`() {
        val raw = "QUESTION: What are the necessary technical steps and components for building a large Android application?\n1. Android app development steps | building an app step by step\n2. the technical requirements | what an app needs"
        assertEquals("What are the steps for building a large Android application?", Research.read(raw, "How might we climb that mountain? Outline the steps.")!!.question)
        assertEquals("big mobile applications for beginners", Research.read("QUESTION: How do you plan big applications?\n1. what to plan | complex mobile applications for beginners", "a big app")!!.parts.first().words)
        assertTrue("technical" in Research.read(raw, "give me the technical steps")!!.question)
    }
    @Test fun `a heading stays with its lines, and none stands alone`() {
        assertEquals("One burns, one moves heat.\n\nGas furnace:\n\n• Heat: it burns gas.\n\nHeat pump:\n\n• Heat: it moves it.", Research.put(listOf("One burns, one moves heat.", "Gas furnace:", "• Heat: it burns gas.", "Heat pump:", "• Heat: it moves it."), emptyList()))
        assertEquals("One burns.\n\n• Heat: it burns gas.\n\nI'd ask first.", Research.put(listOf("One burns.", "• Heat: it burns gas.", "Heat pump:", "I'd ask first."), emptyList()))
    }
    @Test fun `more words that only programmers use`() {
        listOf("Blueprint: You need to create a data class to match it.", "Contract: You define an interface (a set of rules) for the app.", "Talk: You use something called Retrofit.", "Guess: It uses K-Nearest Neighbor.", "Set up a contract (interface) for it.").forEach { assertTrue(it, Research.isTrade(it, "how do i make a big app")) }
        listOf("Screens: Keep the interface simple.", "Test: Let three friends try it.", "Weather: Use a weather service that gives the forecast.").forEach { assertFalse(it, Research.isTrade(it, "how do i make a big app")) }
    }

    @Test fun `which would you do first is for Sema, not for the web`() {
        val old = Study(7, "How do you build a big Android app?", listOf(Point("Write down who the app is for before any code.", WebPage("Planning", "https://plan.example.com/a"), "planning it")))
        fun w(ask: String) = chat("how do we build a big android app", "Here is how.", ask).let { x -> x.copy(studies = listOf(old), chat = x.chat.map { if (!it.mine) it.copy(study = 7) else it }) }
        for (t in listOf("which of those would you do first", "what would you try first", "where should i start", "Which one would you pick?")) assertTrue(t, Research.asksMyPick(w(t).chat.last(), w(t)))
        for (t in listOf("which phone sells best right now", "what about noise", "how do i get red wine out of a white shirt")) assertFalse(t, Research.asksMyPick(w(t).chat.last(), w(t)))
        val x = chat("hi", "Hey.", "where should i start"); assertFalse(Research.asksMyPick(x.chat.last(), x))
    }

    @Test fun `every search says what it is about, and so does every page`() {
        val m = Research.read("QUESTION: What are the best beginner methods for starting to grow tomatoes on a balcony?\n1. how to set it up | beginner setup guide\n2. what helps on a balcony | balcony growing tips\n3. how often to water | beginner watering schedule", "how do i start growing tomatoes on a balcony")!!
        m.parts.forEach { assertTrue(it.words, "balcony" in it.words || "tomatoes" in it.words) }
        fun page(t: String) = Found("Guide", "https://a.example/x", t)
        assertFalse(Research.isOn(page("Connect your new computer to the power source and pick your language, a guide for beginners."), m.question))
        assertTrue(Research.isOn(page("Tomatoes in pots grow well when they get six hours of sun."), m.question))
        assertTrue(Research.isOn(page("Use a small modulation index and two sine waves for a bell sound."), "How does FM synthesis make bell sounds?"))
    }

    @Test fun `code is told from what people see`() {
        for (t in listOf("The `res` folder holds all the visual parts.", "The blueprint, called AndroidManifest.xml, tells the phone what it needs.", "A ViewModel keeps track of the screen.", "You must select a Minimum SDK first.", "Use a tool called Retrofit for the weather.")) assertTrue(t, Research.isInside(t))
        for (t in listOf("Make sure all buttons are big enough to be tapped.", "Focus on one main action and make it the biggest thing.", "The app gets the weather from a service on the internet.")) assertFalse(t, Research.isInside(t))
        assertTrue(Research.aboutApps("How do people build big Android apps?")); assertFalse(Research.aboutApps("How do heat pumps compare in Texas?"))
    }
}
