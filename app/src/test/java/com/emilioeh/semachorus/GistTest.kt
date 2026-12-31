package com.emilioeh.semachorus

import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertEquals
import com.emilioeh.semachorus.talk.Conversation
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
    private class Eager(var words: String = "What is the situation") : Talker {
        override suspend fun choose(prompt: String, letters: String): List<Float> = when {
            "Pick the one line that fits best." in prompt -> prompt.substringAfter("Pick the one line that fits best.\n").lines().first { "just talks" in it }.let { line -> letters.map { if (it == line[0]) .9f else .01f } }
            else -> letters.indices.map { if (it == 0) .1f else .9f / (letters.length - 1) }
        }
        override suspend fun say(prompt: String, most: Int, heat: Float, seed: Int) = if ("words for a web search" in prompt) words else if ("What the pages say" in prompt) "The pages say it is so." else if ("couldn't" in prompt || "can't be done" in prompt) "Not much on my side." else "[look up: $words]"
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

    /** As a person types them, with the sample projects in the app. On a practice phone the first one once asked to go online. */
    private val aboutWork = listOf("What is waiting on me", "What did you find in the dark mode build", "Is the dark mode done?", "is the settings page finished?", "how long did dark mode take", "is the recipe box stuck", "so is the habit dark mode ready or what", "what did the check say about the dark mode",
        "how long til the icons are ready", "did the dark mode finish", "do the streak bars look ok", "which project needs the most work", "how many steps are left on the icons", "why is the recipe box waiting", "when will dark mode be finished", "do one about dogs", "what is still running", "What should I do first today?", "did anything break in the newest build", "what changed today")

    @Test fun `questions about your own work never go online`() {
        val wrong = mutableListOf<String>()
        for (t in aboutWork) for (online in listOf(true, null)) { val (r, sent) = ask(t, sample, online = online); if (sent.isNotEmpty() || r.does == Does.AskOnline) wrong += "“$t” searched for ${sent.ifEmpty { listOf("(asked)") }}" }
        for (t in listOf("Ha. Ok make me laugh", "tell me something dumb", "tell me a joke", "im bored")) ask(t, sample, online = null).let { (r, sent) -> if (sent.isNotEmpty() || r.does == Does.AskOnline) wrong += t }
        assertEquals("", wrong.distinct().joinToString("\n"))
    }

    @Test fun `real questions still search`() {
        assertEquals("", real.filter { !Gist.hasSubject(it) }.joinToString("\n"))
        for (t in real.filter { "workout" !in it }) { val (r, sent) = ask(t, mind = Eager("eiffel tower height")); assertTrue("$t: ${r.text}", sent.size in 1..2) } // the second one in other words
        // Search words that lost what it was about are not worth a search.
        assertEquals(emptyList<String>(), ask("why do cats purr", mind = Eager("What is the situation")).second)
        // "When was that?" right after a search is about what was found.
        val after = empty.with(true to "who built the eiffel tower", false to "Gustave Eiffel's company.", searched = true)
        assertTrue(ask("when was that", after, Eager("eiffel tower built year")).second.size in 1..2); assertEquals(0, ask("what's the deal?", after).second.size)
        assertTrue(ask("look it up", empty.with(true to "how old is the eiffel tower", false to "I don't know that one."), Eager("eiffel tower age")).second.size in 1..2)
        assertEquals(Gist.ASK_BACK, ask("look it up").first.text)
    }

    @Test fun `the phone knows the time, and tells the model`() {
        for (t in listOf("what time is it", "What day is it today?", "whats the date", "what's today's date")) assertTrue(t, Gist.clock(t, start)!!.startsWith("It's "))
        for (t in listOf("what time is it in tokyo", "what time does the store close", "what day is easter")) assertNull(t, Gist.clock(t, start))
    }

    @Test fun `how to do something is a fact, and how you do it isn't`() {
        for (t in listOf("how long do i boil an egg for a runny yolk", "Who won the last formula 1 championship?", "what's the capital of Australia", "how tall is the eiffel tower", "do cats dream")) assertTrue(t, Lookup.isFact(t))
        for (t in listOf("what can you do", "what's up", "how long have you been here", "what would you build first", "who are you", "what's the deal", "why did it break", "what do you think about when I'm gone", "how's it going", "what's my anniversary again?")) assertFalse(t, Lookup.isFact(t))
    }

    @Test fun `what waits on you is in the app, not on the web`() {
        for (t in listOf("What is waiting on me", "what's waiting on me?", "whats waiting on me", "what is still running", "what is ready", "what is left to do", "what is stuck", "what needs my attention", "what is in the inbox", "which project needs the most work", "which build failed", "where is the build", "what is the next step", "when is it finished", "what changed today", "who is working on it", "is anything broken", "how many projects do i have", "what is open right now")) {
            assertFalse(t, Lookup.isFact(t)); assertFalse(t, Lookup.isFresh(t))
        }
        for (t in listOf("What is waiting on me", "whats waiting on me", "what is stuck", "what is still running", "what needs my attention")) assertTrue(t, Truth.asksForNews(t))
        for (t in listOf("why does bread rise", "what is a gradle build", "how long does it take to run a marathon", "when does the game start", "how long can i keep leftovers in the fridge", "is the pharmacy open")) assertTrue(t, Lookup.isFact(t))
    }

    @Test fun `orders, sums and advice about people don't go online first`() {
        for (t in listOf("do one about dogs", "do the first one", "which one has a calendar?", "how do i ask for a raise", "how do i tell her I'm sorry", "what's 18 percent tip on 64 bucks", "what is 12 x 9", "how long did it take")) assertFalse(t, Lookup.isFact(t))
        for (t in listOf("rewrite this shorter: I can't make the 3pm call today, can we move it to tomorrow morning?", "whats an easy dinner tonight")) assertFalse(t, Lookup.isFresh(t))
        for (t in listOf("whats the weather in chicago tomorrow", "who won last night", "whats the latest android version")) assertTrue(t, Lookup.isFresh(t))
        assertEquals("Worked out for you: 18 percent of 64 is 11.52. Together that's 75.52.", Gist.sum("what's 18 percent tip on 64 bucks"))
        assertEquals("Worked out for you: 20 percent of 1500 is 300. That leaves 1200.", Gist.sum("20% off \$1,500?")); assertNull(Gist.sum("I'm 90 percent sure"))
    }

    @Test fun `privacy gets the whole truth`() {
        for (t in listOf("Does what I tell you leave my phone?", "So nobody reads this", "is this private", "who can see what i type here, can anyone read this", "where does my data go")) assertTrue(t, "search words" in Truth.askedAboutPrivacy(t, Able(true, true, true)).orEmpty())
        for (t in listOf("I read this book", "my phone died", "did you read it", "is it safe to eat raw eggs")) assertNull(t, Truth.askedAboutPrivacy(t, Able(true, true, true)))
    }

    @Test fun `it has not seen or eaten anything`() {
        for (t in listOf("you ever seen severance", "have you been to japan?", "did you watch the game", "what did you eat today", "so have you tried sushi?")) assertNotNull(t, Truth.askedOfALife(t))
        for (t in listOf("can you see my screen", "i ate too much", "what do you do")) assertNull(t, Truth.askedOfALife(t))
    }

    @Test fun `your own words about the idea reach the planner`() {
        val w = empty.with(true to "why is my coffee always bitter", false to "The beans, maybe.", true to "hmm ok", false to "So what's next?", true to "i have an idea for an app", false to "Ooh, spill it!", true to "it helps me remember what i put in the freezer", false to "Useful. What should it keep?",
            true to "like what it is and when i put it in", false to "Got it.", true to "that sounds good, what would you leave out?", false to "The amounts.")
        assertEquals(listOf("it helps me remember what i put in the freezer", "like what it is and when i put it in"), Agreed.yourWords(w, w.nextId))
        assertEquals(emptyList<String>(), Agreed.yourWords(empty.with(true to "why is my coffee bitter?"), 99))
    }

    @Test fun `asking to go online stays short, and says where the words go`() {
        assertTrue(Lookup.ASK.split(' ').size < 40); for (w in listOf("Parallel", "Google", "keep", "private", "leave your phone")) assertTrue(w, w in Lookup.ASK)
    }

    @Test fun `a bare ok agrees only to an offer`() {
        assertTrue(Agreed.toThat("Ok", "A list with your patches on it. Should I make it?"))
        assertFalse(Agreed.toThat("Ok", "Your neighbor lost a bet."))
        assertFalse(Agreed.makeIt("Ok good. I've got a secret app idea then")); assertFalse(Agreed.makeIt("Ha. Ok make me laugh")); assertFalse(Agreed.makeIt("Ok thanks"))
        for (yes in listOf("Yeah do that", "I like that. Make it", "ok fix it", "Ok yeah do it that way", "yes please")) assertTrue(yes, Agreed.toThat(yes, "I'd make one list with the names on it."))
        assertFalse(Agreed.toThat("do one about dogs", "Why did the phone break up? No connection.")); assertFalse(Agreed.makeIt("do one about dogs"))
        assertFalse(Agreed.writeDown("recipe box should remember my last search")); assertTrue(Agreed.writeDown("Remember that Nora walked today"))
        for (t in listOf("The recipe photos load too slow, fix that", "streaks break when i travel, fix it", "Let me sort recipes by how long they take", "Let me check off a gift I already bought", "Let me delete a plant")) assertTrue(t, com.emilioeh.semachorus.talk.Prompts.isOrder(t))
    }

    @Test fun `the samples are named as made up`() {
        val world = com.emilioeh.semachorus.ai.SampleWorld.make(0)
        assertTrue(world.facts(null, null, 0).contains("Not real, only samples to look around in: ${world.projects.first().name}"))
    }

    @Test fun `asking if it is real is heard`() {
        for (q in listOf("Is any of this real?", "is this real", "Are these projects real?", "are they fake")) assertTrue(q, com.emilioeh.semachorus.talk.Truth.asksIfReal(q))
        for (q in listOf("Is it really cold out", "That's a real problem", "is this done")) assertFalse(q, com.emilioeh.semachorus.talk.Truth.asksIfReal(q))
        assertFalse(com.emilioeh.semachorus.talk.Truth.saysMadeUp("It's all real, in a way."))
    }

    @Test fun `thinking out loud never starts work`() {
        for (t in listOf("What if the app asked how I'm feeling every morning before it lets me see my habits", "I've got a secret app idea then", "Could you make a timer?", "I need a vacation", "Maybe make a list someday")) assertFalse(t, Agreed.saysMake(t))
        for (t in listOf("I want an app that splits the dinner bill", "Build me a pushup counter", "make a tea timer")) assertTrue(t, Agreed.saysMake(t))
    }

    @Test fun `a pattern that wasn't filled in starts nothing`() {
        for (t in listOf("Bottom, for sure. [change NAME: what]", "Sure. [remember: what]", "Got it. [change Moon Diary: bigger letters]")) assertNull(t, Conversation.hear(t).act)
        assertEquals("Bottom, for sure.", Conversation.hear("Bottom, for sure. [change NAME: what]").text)
        assertEquals(Conversation.Act.Build("darker streak bars", "Habit App"), Conversation.hear("[change Habit App: darker streak bars]").act)
    }

    @Test fun `Sema never offers what an app here can't do`() {
        val app = "A thing that tells you what to cook? I'd make one list."
        for (t in listOf("Hmm, a photo would be a start.", "It switches to a nature sound loop.", "It'd give you a gentle notification after 10.", "A pop-up covers the screen.", "Two lists, and you can both see what's needed.", "The app locks your phone at 11.", "It shows a boring spreadsheet whenever you try to open a distracting app after 11.", "An app that replaces the icons of distracting apps with a spreadsheet."))
            assertNotNull(t, com.emilioeh.semachorus.talk.Limits.offered(t, app))
        for (t in listOf("I can't actually lock your phone, though.", "No photos yet, so you'd tap what you have.", "One screen with tonight's color on it, huge.", "A simple list with the name of the patch.", "You open the app and it shows one big color.", "I'd make the gear icon a little sleeker."))
            assertNull(t, com.emilioeh.semachorus.talk.Limits.offered(t, app))
        assertNotNull(com.emilioeh.semachorus.talk.Limits.offered("I can build a tiny little checker that verifies the word before you hit send.", "my phone changed meeting to meatball"))
        assertNull(com.emilioeh.semachorus.talk.Limits.offered("That alarm of yours has no mercy.", "Morning!"))
        assertNotNull(com.emilioeh.semachorus.talk.Limits.offered("It doesn't lock anything, it just gives you a notification that says you've been here a while.", "a tiny tracker app")); assertNull(com.emilioeh.semachorus.talk.Limits.offered("I can't send reminders, alarms or notifications, you'd open it yourself.", "an app"))
        assertNull(com.emilioeh.semachorus.talk.Limits.offered("If I could, I'd make a little app that plays a loud shush sound.", "ugh"))
        assertTrue("camera" in com.emilioeh.semachorus.talk.Limits.asked("Would a photo work?", app)!!)
        assertNull(com.emilioeh.semachorus.talk.Limits.asked("I took a photo of my dog", "Hey!"))
    }

    @Test fun `asking for news is heard`() {
        for (q in listOf("hey what's going on with my stuff", "what should I work on next", "any news?", "how are my projects", "What's waiting on me?", "what did I miss")) assertTrue(q, com.emilioeh.semachorus.talk.Truth.asksForNews(q))
        for (q in listOf("What's up with you", "what's going on tonight in Denver", "What's the deal?", "How's it going")) assertFalse(q, com.emilioeh.semachorus.talk.Truth.asksForNews(q))
    }

    @Test fun `build me one is an order and make me laugh isn't`() {
        for (t in listOf("Build me a pushup counter", "can you make me a tea timer")) assertTrue(t, com.emilioeh.semachorus.talk.Prompts.isOrder(t))
        for (t in listOf("Make me laugh", "make me feel better")) assertFalse(t, com.emilioeh.semachorus.talk.Prompts.isOrder(t))
    }

    @Test fun `small talk isn't sold an app`() {
        val vac = "I think my robot vacuum is avoiding me"
        assertTrue(Conversation.justTalk(vac, "Hey!")); assertFalse(Conversation.justTalk("I scroll too much at night", null)); assertFalse(Conversation.justTalk("Would a photo work?", "We could build a list."))
        val squirrel = "That squirrel has better life choices than most people. If you were trying to keep track of that, I'd make a tiny log."
        assertEquals("That squirrel has better life choices than most people.", Conversation.withoutPitch(squirrel))
        assertEquals("Sometimes they get confused by the rug.", Conversation.withoutPitch("Sometimes they get confused by the rug. We could make a tracker. It would just be a simple log."))
        assertEquals("Maybe a list app?", Conversation.withoutPitch("Maybe a list app?"))
        assertEquals("That squirrel has better life choices than most people.", Conversation.soFar("That squirrel has better life choices than most people. If you were try", true))
        assertEquals("That squirrel has better", Conversation.soFar("That squirrel has better", true))
    }

    @Test fun `nobody is working when nothing runs`() {
        val idle = World(welcomed = true)
        assertTrue(com.emilioeh.semachorus.talk.Claims.claimsWork("They're hard to see. I'm working on making them pop more.", idle))
        assertFalse(com.emilioeh.semachorus.talk.Claims.claimsWork("I'm not building anything right now.", idle)); assertFalse(com.emilioeh.semachorus.talk.Claims.claimsWork("I'm making sure I got that.", idle))
    }

    @Test fun `saying no to a reminder is always true`() {
        val l = com.emilioeh.semachorus.talk.Limits
        assertTrue(l.refuses("I can't set reminders for you yet. What were you hoping the reminder would do?")); assertFalse(l.refuses("Sure, I'll remind you at nine.")); assertFalse(l.refuses("Nice one."))
        assertTrue(com.emilioeh.semachorus.talk.Truth.asksWhatWasDone("what did you end up doing for the dark theme")); assertFalse(com.emilioeh.semachorus.talk.Truth.asksWhatWasDone("what did you eat"))
    }

    @Test fun `a clear wish for a new app starts one`() {
        for (t in listOf("I want an app that tells me when my plants need water", "start a new project for tracking gas mileage", "i want an app that reminds me to drink it", "Build me a pushup counter")) assertTrue(t, Agreed.saysNew(t))
        for (t in listOf("a timer for my tea", "something that tells me how long the laundry still needs", "somewhere to keep gift ideas for people", "maybe a checklist for packing", "just a counter for my pushups", "a simple way to track my water", "some place to save my recipes", "Something to remind me to water the plants", "I want to count my pushups every day", "i need a way to keep track of what we owe")) assertTrue(t, Agreed.namesAThing(t, "Hey."))
        for (t in listOf("something to eat", "something for dinner", "a way out of this meeting", "a day for the history books", "something that happened at work", "somewhere to go this weekend", "a guy at work told me a joke", "a timer for my tea is broken", "something that matters to me", "a list of regrets", "somewhere to eat with my wife")) assertFalse(t, Agreed.namesAThing(t, "Hey."))
        for (t in listOf("I want to count on you", "I want to time travel", "I need to log off", "we want to track down that guy")) assertFalse(t, Agreed.namesAThing(t, "Hey."))
        for (t in listOf("I think a simple counter would be perfect. We could make it keep track of your daily total.", "I’d make it one big button.")) assertTrue(t, Agreed.offersToMake(t))
        for (t in listOf("We could make a run for it.", "You could make a list.", "I can make you laugh, though.", "I can make it work.", "We can make that right.")) assertFalse(t, Agreed.offersToMake(t))
        assertFalse("an answer isn't a request", Agreed.namesAThing("a timer for my tea", "What did your mom give you?"))
        for (t in listOf("I wanted to make a whole app for tracking my synth patches", "I want an app", "What if there was an app that locks my phone at 11", "I've got a secret app idea then", "I want a better boss")) assertFalse(t, Agreed.saysNew(t))
    }

    @Test fun aNameIsNotARepeat() {
        val list = "For that age I'd start with these three. Super Mario Bros. Wonder is an easy one. Mario Kart 8 Deluxe helps them steer."
        assertFalse(com.emilioeh.semachorus.talk.Manners.copied("Super Mario Bros. Wonder and Mario Kart 8 Deluxe are great for two people. Yoshi's Crafted World can also be enjoyed by two players.", listOf(list)))
        assertTrue(com.emilioeh.semachorus.talk.Manners.copied("Mario Kart 8 Deluxe helps them steer.", listOf(list)))
        assertTrue(com.emilioeh.semachorus.talk.Manners.copied("Sure. I can't set reminders for you yet. Want something else?", listOf("I can't set reminders for you yet.")))
    }

    @Test fun aWishForAnAppOfYoursIsHeard() {
        val apps = listOf("Cudo", "Recipe Box"); val p = com.emilioeh.semachorus.talk.Prompts
        for (t in listOf("in cudo the text box should keep its width when i drag it", "I want a shopping list in Recipe Box", "cudo needs bigger handles on the stickies", "I'd like Cudo to remember the last color", "when i drag a frame in cudo it doesn't take its stickies along", "In Cudo, make the text box wider", "I want to be able to lock a box in Cudo", "I want Cudo to open faster")) assertTrue(t, p.isWish(t, apps))
        for (t in listOf("how's Cudo coming along", "is cudo done?", "i want to show cudo to my wife", "I love how cudo feels now", "what should cudo do next?", "I want a sandwich", "cudos to you, i need sleep", "my wife loves recipe box")) assertFalse(t, p.isWish(t, apps))
    }
}
