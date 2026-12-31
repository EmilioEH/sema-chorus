package com.emilioeh.semachorus

import com.emilioeh.semachorus.talk.*
import com.emilioeh.semachorus.talk.Learn.Whose
import org.junit.Assert.*
import org.junit.Test

/** Emilio's chat of December 30, 2026, on build 149: whose question it is, and what Sema does with what it learns. */
class LearnTest {
    private val page = WebPage("Good apps", "https://design.example.com/a")
    private fun after(vararg chat: String) = chat.toList().let { all -> val m = all.mapIndexed { i, t -> Msg(i + 1, i % 2 == 0, t, 0L) }; m.last() to World(chat = m.dropLast(1)) }
    private val his = arrayOf("I wanna know what kind stuff you can do", "I can pull up information for you, and even try making some apps.", "Tiny apps? That's no fun", "Haha, I know.")

    @Test fun `what can be told without the model`() {
        fun says(vararg chat: String) = after(*chat).let { (m, w) -> Learn.plainly(m, w) }
        assertEquals(Whose.LEARN, says(*his, "What if we web search to learn more about android apps?"))
        assertEquals(Whose.LEARN, says(*his, "What if we web search to learn more about android apps?", "You can find out what apps do.", "Ok, right. But my question was to you building apps"))
        for (t in listOf("I wanna know what kind stuff you can do", "what can you do", "what kinda apps can you make?", "what are you good at")) assertEquals(t, Whose.WHAT, says(t))
        for (t in listOf("so what's stopping you from bigger ones", "why can't you make bigger ones", "why only small ones?", "why not bigger ones?")) assertEquals(t, Whose.WHY, says(*his, t))
        assertEquals(Whose.WHY, says(*his, "why not bigger ones?", "I make one good screen first.", "can't you just learn that online?")); assertEquals(Whose.LEARN, says(*his, "can't you just read up on good apps?")); assertEquals(Whose.LEARN, says(*his, "why don't you learn how good ones are made"))
        for (t in listOf("what if we look up apps i could download", "why don't cats like water", "let's search for a gift for my mom", "haha that's useful i guess")) assertNull(t, says(*his, t))
        assertEquals(Whose.WHY, says("Why can't you build big apps"))
        after(*his, "Ah ok I see. Hmm walk me through the technical needs of building an android app that will help me pick clothes based on the weather.").let { (m, w) -> assertNull(Learn.plainly(m, w)); assertFalse(Learn.maybe(m, w)) }
        after(*his, "explain how apps get made").let { (m, w) -> assertFalse(Learn.maybe(m, w)) }; after(*his, "look at a few sources: how do i grow tomatoes").let { (m, w) -> assertFalse(Learn.maybe(m, w)) }
        assertNull(says("why can't dogs eat chocolate")); assertNull(says("let's learn about android apps"))
    }

    @Test fun `asking is for Sema, and asking back is about Sema`() {
        fun read(t: String, vararg l: Float) = Learn.read(l.toList(), Msg(1, true, t, 0L))
        assertEquals(Whose.LEARN, read("could you look up how good apps are made", 0f, .9f, .1f, 0f)); assertEquals(Whose.ABOUT_YOU, read("are you getting better at it?", 0f, .87f, .11f, .02f)); assertEquals(Whose.ABOUT_YOU, read("how would searching the web help you build apps", 0f, .9f, .1f, 0f)); assertEquals(Whose.ABOUT_YOU, read("I meant you, not me", .01f, .51f, .48f, 0f))
        assertEquals(Whose.THEIRS, read("look up when the next pixel comes out", .91f, .05f, .03f, .01f)); assertEquals(Whose.THEIRS, read("haha that's useful", .01f, .3f, .07f, .62f))
        assertTrue(Learn.asksGot(Msg(1, true, "You learned nothing from that web search that would help?", 0L))); assertTrue(Learn.asksGot(Msg(1, true, "what did you get out of that", 0L))); assertFalse(Learn.asksGot(Msg(1, true, "are you ok", 0L)))
    }

    @Test fun `what it learns goes into the plans, and only where it fits`() {
        assertTrue(Learn.isCraft("What makes a phone app good to use?")); assertTrue(Learn.isCraft("What makes a good Android app?")); assertTrue(Learn.isCraft("What makes a proof of concept app good?")); assertFalse(Learn.isCraft("What makes a habit tracker app good to use every day?"))
        fun study(q: String, rule: String, craft: Boolean) = Study(craft.hashCode() + rule.length, q, listOf(Point("x", page)), rules = listOf(rule), craft = craft)
        val w = World(studies = listOf(study("What makes a phone app good to use?", "Put one main button on each screen.", true), study("What makes a habit tracker app good to use?", "Show the streak big.", false), Study(9, "How do heat pumps work?", listOf(Point("Heat moves.", page)))))
        assertEquals(listOf("Put one main button on each screen."), Learn.forApp(w, "a tea timer")); assertEquals(listOf("Show the streak big.", "Put one main button on each screen."), Learn.forApp(w, "something to track a habit every day"))
        assertEquals(emptyList<String>(), Learn.forApp(World(), "a tea timer"))
        assertEquals(listOf("Use big buttons.", "Keep it short!"), Learn.lines("Sure:\n- use big buttons\n* **Keep it short!**\n"))
    }

    @Test fun `what it says about its notes fits the question`() {
        val s = Study(1, "What makes a workout app good?", listOf(Point("x", page)), rules = listOf("Log a set with one tap."))
        assertEquals("This is what I'm keeping:\n• Log a set with one tap.\n\nShould I plan it?", Learn.keeps(s, Msg(1, true, "what did you get out of that", 0L))); assertTrue(Learn.keeps(s.copy(craft = true), Msg(1, true, "did you learn anything", 0L)).startsWith("I did. This is what I'm keeping for every app I plan:"))
    }

    @Test fun `in a talk about their own question a search is for them`() {
        val s = World(chat = listOf(Msg(1, true, "How might we climb that mountain? Outline the steps.", 0L), Msg(2, false, "I'd start by figuring out the weather. I can build small apps too.", 0L)))
        for (t in listOf("No not a small app. A big app. Web search to figure it out.", "Can you web search to see if there is any more info?")) { val m = Msg(3, true, t, 0L); assertNull(t, Learn.plainly(m, s)); assertFalse(t, Learn.maybe(m, s)) }
        val studied = s.copy(chat = s.chat.map { if (it.mine) it.copy(text = "hm") else it.copy(study = 1) }, studies = listOf(Study(1, "How do people design an app?", listOf(Point("x", page)))))
        assertFalse(Learn.maybe(Msg(3, true, "Can you web search to see if there is any more info?", 0L), studied))
        val own = studied.copy(studies = studied.studies.map { it.copy(rules = listOf("Keep it simple.")) }); assertTrue(Learn.maybe(Msg(3, true, "can you look up more about that", 0L), own))
        assertEquals(Whose.THEIRS, Learn.read(listOf(.37f, .20f, .40f, .03f), Msg(3, true, "Can you web search to see if there is any more info?", 0L)))
    }

    @Test fun `it keeps nothing that only a programmer would get`() {
        for (t in listOf("Use a ViewModel to handle all the data on the screen.", "Keep data and business rules in a middle layer.", "Implement rules like `geoApi` for the city.", "Pick a good framework.")) assertTrue(t, Learn.isCode(t))
        for (t in listOf("Make logging a set very fast with few taps.", "Keep the look the same on every screen, like YouTube does.", "Show the last activity on top.", "MyFitnessPal shows a streak.", "Add a class to the list with one tap.")) assertFalse(t, Learn.isCode(t))
        assertTrue(Learn.isCraft("What makes a small, perfect app better than a big, messy one?")); assertFalse(Learn.learned(listOf("A."), true, "Yes.", again = true).contains(Learn.STILL))
    }

    @Test fun `it never makes itself smaller than it is`() {
        for (t in listOf("I can even try making some tiny little apps. They're still a bit rough around the edges, though.", "They're definitely more of a proof of concept than a polished masterpiece right now.", "I can try creating simple tools like timers or trackers, but they're super basic.")) assertTrue(t, Conversation.runsDown(t))
        for (t in listOf("I make apps that do one job well, like a timer.", "I'd make a little app for that.", "Enjoy the little things.", "The road was rough today.", "I can't put it on your home screen yet.")) assertFalse(t, Conversation.runsDown(t))
        for (t in listOf(Learn.STILL, Learn.EMPTY, Learn.MISSED, Learn.HOW)) assertFalse(t, Conversation.runsDown(t))
    }
}
