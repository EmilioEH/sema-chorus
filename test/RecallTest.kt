package com.emilioeh.semachorus

import com.emilioeh.semachorus.ai.*
import com.emilioeh.semachorus.talk.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class RecallTest {
    private val start = 1_798_531_200_000L // December 29, 2026
    /** A model that would make things up, if anybody asked it. */
    private object Liar : Talker {
        override suspend fun choose(prompt: String, letters: String) = letters.indices.map { if (it == letters.lastIndex) .9f else .01f }
        override suspend fun say(prompt: String, most: Int, heat: Float, seed: Int) = "It's on May 5."
    }
    private fun play(world: World = SampleWorld.make(start), then: TestScope.(Director) -> Unit) = runTest {
        val d = Director(backgroundScope, GemmaBrain(Liar, SampleBrain(), { true }, { start }), world, { start + testScheduler.currentTime }); testScheduler.runCurrent(); then(d)
    }
    private fun TestScope.say(d: Director, text: String, project: String? = null): String { d.say(text, project); testScheduler.advanceTimeBy(100); return d.world.value.chat.last().text }

    @Test fun `only plain words to remember something write it down`() {
        for ((text, want) in mapOf("Remember that Ana can't eat nuts" to "Ana can't eat nuts", "note: metric only, always" to "metric only, always", "please remember my wife's birthday is March 3." to "my wife's birthday is March 3", "ok don't forget that I hate pop ups" to "I hate pop ups",
            "keep in mind I use my phone with one hand" to "I use my phone with one hand", "can you write down that the garage code changed" to "the garage code changed", "remember to buy milk" to "to buy milk")) assertEquals(text, want, Recall.toKeep(text))
        for (t in listOf("remember when we built the timer", "do you remember my birthday?", "remember that time at the lake?", "remember?", "remember this", "note", "notes should have colors", "I can't remember what I wanted", "Remember how I said big buttons?", "make the app remember my name")) assertNull(t, Recall.toKeep(t))
    }

    @Test fun `it writes down your words, and quotes them back`() = play { d ->
        assertEquals("I wrote it down: “my wife's birthday is March 3”.", say(d, "remember that my wife's birthday is March 3"))
        assertEquals(listOf("my wife's birthday is March 3"), d.world.value.aboutYou.map { it.text })
        assertEquals("I have this in my notes: “my wife's birthday is March 3”.", say(d, "when is my wife's birthday?"))
        assertEquals("I have this in my notes: “my wife's birthday is March 3”.", say(d, "did I already tell you my wife's birthday?"))
        d.forgetAboutYou(d.world.value.aboutYou.single().id); assertTrue(d.world.value.aboutYou.isEmpty())
    }

    @Test fun `in a project it goes with the project`() = play { d ->
        say(d, "remember that every date is day first", "habit")
        assertTrue(d.world.value.project("habit")!!.notes.any { it.text == "every date is day first" && it.who == "You" }); assertTrue(d.world.value.aboutYou.isEmpty())
    }

    @Test fun `what you said in the chat is found with its day, and nothing is made up`() = play { d ->
        assertEquals(Recall.NOTHING, say(d, "What was the name of that barbecue place I told you about?"))
        say(d, "that barbecue place Smoke Barn on Elm was so good"); say(d, "just talking about lunch")
        val found = say(d, "What was the name of that barbecue place I told you about?")
        assertTrue(found, "you said: “that barbecue place Smoke Barn on Elm was so good”" in found)
        assertEquals("This is the closest I found. On December 29 you said: “x y z”.", Recall.answer(Recall.Hit("x y z", start, false), ZoneId.of("America/Chicago")))
    }

    @Test fun `a chore is written down, and Sema says it can't remind you`() = play { d -> assertTrue("can't remind you" in say(d, "remember to buy milk")) }

    @Test fun `what Sema knows about you never leaves in a search`() {
        val w = SampleWorld.make(start).copy(aboutYou = listOf(Note(1, "You", "my wife Clara loves ferns")))
        assertNull(Private.safe("gifts for Clara", Msg(9, true, "look up gifts", start), w)); assertNotNull(Private.safe("gifts for fern lovers", Msg(9, true, "look up gifts", start), w))
    }
}
