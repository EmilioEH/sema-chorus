package com.emilioeh.semachorus

import com.emilioeh.semachorus.ai.*
import com.emilioeh.semachorus.talk.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** On December 30, 2026, "What's the deal?" was looked up on the real phone, and answered with a dictionary. */
class GistTest {
    private val start = 1_798_531_200_000L
    private val sample = SampleWorld.make(start).let { it.copy(settings = it.settings.copy(online = true)) }
    private val empty = World(welcomed = true).let { it.copy(settings = it.settings.copy(online = true)) }

    /** The worst case: a model that takes everything for a question for a fact, and never knows the answer. */
    private class Eager(var words: String = "What is the situation", val sense: Float = .9f) : Talker {
        override suspend fun choose(prompt: String, letters: String): List<Float> = when {
            "make sense as an answer" in prompt -> listOf(sense, 1 - sense)
            "What kind of message is it?" in prompt -> letters.indices.map { if (it == mood.ordinal) .9f else .02f }
            "Pick the one line that fits best." in prompt -> prompt.substringAfter("Pick the one line that fits best.\n").lines().first { "just talks" in it }.let { line -> letters.map { if (it == line[0]) .9f else .01f } }
            else -> letters.indices.map { if (it == 0) .1f else .9f / (letters.length - 1) }
        }
        var mood = Mood.KNOW
        override suspend fun say(prompt: String, most: Int, heat: Float, seed: Int) = if ("words for a web search" in prompt) words else if ("What the pages say" in prompt) "The pages say it is so." else if (mood == Mood.PLAY) "The definition just seemed to take the hint." else "I don't know that one for sure."
    }

    private fun ask(text: String, world: World = empty, mind: Eager = Eager(), online: Boolean? = true): Pair<Reply, List<String>> {
        val sent = mutableListOf<String>(); val w = world.copy(settings = world.settings.copy(online = online)); val m = Msg(w.nextId, true, text, start)
        val r = runBlocking { GemmaBrain(mind, SampleBrain(), { true }, { start }, look = { sent += it; listOf(Found("A page", "https://www.example.com/a", "The pages say it is so. Yes.")) }).reply(m, w.copy(nextId = w.nextId + 1, chat = w.chat + m)) }
        return r to sent
    }
    private fun World.with(vararg lines: Pair<Boolean, String>, searched: Boolean = false) = lines.fold(this) { w, (mine, text) -> w.copy(nextId = w.nextId + 1, chat = w.chat + Msg(w.nextId, mine, text, start, searched = if (searched && !mine) "words" else null)) }

    private val howAreThings = listOf("What's the deal?", "whats the deal", "what's up", "What's going on?", "how's it going", "what's the story", "so what now", "so what's the deal", "What’s the situation?", "what's the word", "what's cooking", "what's new with you", "how are things", "what's happening man", "ok now what", "what's the latest", "where are we", "what's shaking", "hey whats good", "what gives", "how's life", "what's the plan", "wats up", "what's really going on")
    /** Written afterwards, to see how far the words carry. */
    private val others = listOf("what's the deal here", "so, what's the scoop?", "yo what's poppin", "how we doing", "how's your day going", "what's the move tonight", "whats the vibe today", "how's everything over there", "what are we doing today", "alright what's next", "what's crackin", "hows it hanging", "what's the state of things", "so what's going on with you", "what's the haps", "how goes it", "what's good sema", "lol what's the deal with you", "so how are things looking", "what's brewing")
    /** Not greetings, and still nothing that a page could answer. */
    private val vague = listOf("is that a thing?", "what's the point", "why though", "how come", "what's it about?", "who is that", "what's the score", "really?", "what's the catch", "what do you mean", "who won", "how much is it", "is this normal", "what's the big idea", "what was that all about", "are you sure about that", "when is it")
    private val real = listOf("How tall is the Eiffel Tower?", "why do cats purr", "who won the super bowl in 2025", "what's the deal with airline food", "what's the situation in ukraine", "what's the story of moby dick", "do birds sleep", "how much is a galaxy z fold 8", "what's in the news today", "is ibuprofen ok with coffee", "what's the plot of dune", "how long do i boil an egg", "what's the weather in chicago", "who is ada lovelace", "whats the latest android version", "what's the word for cat in spanish", "is water wet", "what's 5 miles in km", "what is love", "when is easter", "what's up with the stock market", "whats a good workout for beginners")

    @Test fun `small talk is never searched, and never asks to go online`() {
        val wrong = mutableListOf<String>()
        for (t in howAreThings + others + vague) for (online in listOf(true, null)) for (w in listOf(empty, sample)) {
            val (r, sent) = ask(t, w, online = online)
            if (sent.isNotEmpty() || r.does == Does.AskOnline) wrong += "“$t” searched for ${sent.ifEmpty { listOf("(asked)") }}"
            if (r.text.isBlank() && r.does == Does.Nothing) wrong += "“$t” got nothing"
        }
        assertEquals("", wrong.distinct().joinToString("\n"))
    }

    @Test fun `words a friend throws at you get a friend's answer`() {
        val known = listOf("you good?", "are you ok?", "what's with you today", "what's eating you", "why are you like this", "guess what", "tell me something", "sup with you", "ok mr dictionary", "okay, professor", "you're funny when you're wrong", "what's the craic", "whats the holdup")
        for (t in known) for (w in listOf(empty, empty.with(true to "what's a situation", false to "The pages say a situation is a combination of things."))) { val (r, sent) = ask(t, w); assertTrue("$t: ${r.text}", sent.isEmpty() && r.does == Does.Nothing && "definition" !in r.text && r.text != Gist.ASK_BACK && "projects" !in r.text) }
        for (t in listOf("do birds sleep", "do cats dream about mice", "so do fish drink water", "do most people like cilantro")) assertTrue(t, Prompts.isQuestion(t))
        for (t in listOf("do the icons first", "do pushups next", "do it", "do the dark mode one", "do this one instead", "do both")) assertFalse(t, Prompts.isQuestion(t))
        for (t in listOf("guess what color it is", "what's with the red button", "you good with dark mode?")) assertNull(t, SmallTalk.line(Msg(1, true, t, start), empty))
        assertTrue(Lookup.isHowTo("my boss Greg is driving me nuts, how do i ask for a raise")); assertFalse(Lookup.isHowTo("my app is slow, how do i make the app faster"))
    }

    @Test fun `telling something isn't asking for a fact`() {
        val know = Mood.entries.map { if (it == Mood.KNOW) .9f else .02f }
        fun mood(t: String) = Moods.decide(Msg(1, true, t, start), know)
        assertEquals(Mood.PLAY, mood("we have four remotes and none of them turn on the tv")); assertEquals(Mood.PLAY, mood("my kid can name every dinosaur")); assertEquals(Mood.KNOW, mood("why do cats purr")); assertEquals(Mood.KNOW, mood("my car is a 2019, how much oil does it take?"))
    }

    @Test fun `words that point at nothing get asked back`() {
        for (t in listOf("so, any thoughts?", "is that even a thing", "thoughts?", "really?")) { assertEquals(t, Gist.ABOUT_WHAT, ask(t).first.text); assertNotEquals(t, Gist.ABOUT_WHAT, ask(t, empty.with(true to "a timer for tea", false to "Tea and a timer, that fits.")).first.text) }
        assertFalse(Gist.pointsAtNothing(Msg(1, true, "is the tea app done", start), empty)); assertEquals("I pick \"Rhythm.\"", Prompts.clean("I pick \"Rhythm.\"")); assertEquals("Hello there.", Prompts.clean("\"Hello there.\""))
    }

    @Test fun `asking how things are gets a friend's answer, or what is going on`() {
        assertEquals("", (howAreThings + others).filter { !Gist.isCatchingUp(it) }.joinToString("\n"))
        assertEquals("", (vague + real).filter { Gist.isCatchingUp(it) }.joinToString("\n"))
        assertTrue(ask("What's the deal?", sample).first.text.contains("need you")); assertTrue(ask("What's the deal?").first.text.length < 90)
    }

    @Test fun `real questions still search`() {
        assertEquals("", real.filter { !Gist.hasSubject(it) }.joinToString("\n"))
        for (t in real.filter { "workout" !in it }) { val (r, sent) = ask(t, mind = Eager("eiffel tower height")); assertTrue("$t: ${r.text}", sent.size == 1) }
        // Search words that lost what it was about are not worth a search.
        assertEquals(emptyList<String>(), ask("why do cats purr", mind = Eager("What is the situation")).second)
        // "When was that?" right after a search is about what was found.
        val after = empty.with(true to "who built the eiffel tower", false to "Gustave Eiffel's company.", searched = true)
        assertEquals(1, ask("when was that", after, Eager("eiffel tower built year")).second.size); assertEquals(0, ask("what's the deal?", after).second.size)
        assertEquals(1, ask("look it up", empty.with(true to "how old is the eiffel tower", false to "I don't know that one."), Eager("eiffel tower age")).second.size)
        assertEquals(Gist.ASK_BACK, ask("look it up").first.text)
    }

    @Test fun `Sema owns a miss and gets back to you`() {
        val missed = empty.with(true to "What's the deal?", false to "I'd have to look that up.", true to Lookup.YES, false to "The pages say a situation is a combination of things.")
        val own = ask("Ha wow on you took that pretty literally", missed).first.text
        assertTrue(own, own.startsWith("Yeah, I took that way too literally. You were just asking how it's going. ")); assertFalse("?" in own.dropLast(1))
        val fact = empty.with(true to "how long do i boil an egg", false to "Twelve hours.")
        for (t in listOf("that's not what i meant", "you totally missed the point", "lol you took it so seriously", "whoosh", "it was a figure of speech", "a bit literal there", "i was just kidding", "you misunderstood me", "not exactly what i was asking", "you didn't get it")) { val r = ask(t, fact).first; assertTrue("$t: ${r.text}", r.text.endsWith("What did you mean?")) }
        for (t in listOf("make the text literal", "i want an app that explains every figure of speech", "take it to the inbox", "did you miss me", "my son takes everything literally in school")) assertFalse(t, Gist.isMissed(t))
        // A riddle never reaches you.
        val mind = Eager(sense = .2f).apply { mood = Mood.PLAY }
        assertEquals(Gist.FAIR, ask("wow you are something else", fact, mind).first.text)
    }

    @Test fun `the phone knows the time`() {
        for (t in listOf("what time is it", "What day is it today?", "whats the date", "what's today's date")) { val (r, sent) = ask(t); assertTrue("$t: ${r.text}", r.text.startsWith("It's ")); assertEquals(0, sent.size) }
        for (t in listOf("what time is it in tokyo", "what time does the store close", "what day is easter")) assertNull(t, Gist.clock(t, start))
    }

    @Test fun `asking to go online stays short, and says where the words go`() {
        assertTrue(Lookup.ASK.split(' ').size < 40); for (w in listOf("Parallel", "Google", "keep", "private", "leave your phone")) assertTrue(w, w in Lookup.ASK)
    }
}
