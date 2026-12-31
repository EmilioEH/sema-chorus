package com.emilioeh.semachorus

import com.emilioeh.semachorus.ai.*
import com.emilioeh.semachorus.talk.*
import org.junit.Assert.*
import org.junit.Test

/** What the app knows about the chat itself, so that no model has to guess it. */
class RecordTest {
    private fun chat(vararg lines: String, last: (Msg) -> Msg = { it }) = World(welcomed = true, settings = SampleWorld.make(0).settings.copy(online = true), nextId = lines.size + 1,
        chat = lines.mapIndexed { i, t -> Msg(i + 1, i % 2 == 0, t, 0).let { if (i == lines.size - 1) last(it) else it } })
    private fun World.says(t: String) = Msg(nextId, true, t, 0)

    @Test fun askingWhereItCameFrom() {
        for (t in listOf("You found that online?", "What's the source for that?", "did you look that up?", "source?", "where'd you get that", "where'd you get those from", "is that from the internet or did you make it up", "did you check that", "is that true or are you guessing", "ok but did you actually google that", "says who?", "what's your source", "you made that up?", "Where did you find that", "did you check or are you guessing", "did you check?", "did you google first", "where did that come from", "how do you know that?", "where does this come from"))
            assertTrue(t, Record.asksWhence(t))
        for (t in listOf("What's the source of the Nile?", "did you make it bigger", "where do I find it", "Is that right?", "can you look that up", "look it up", "did you make that", "Where is that from Paris", "what are good sources of protein", "you found that funny?", "did you check the build", "did you check my list", "how do you know my name", "where did the moka pot come from"))
            assertFalse(t, Record.asksWhence(t))
    }
    @Test fun theSavedAnswerSaysWhereItCameFrom() {
        val page = WebPage("Games", "https://www.example.com/games")
        val looked = chat("what's popular in board games", "Party games.") { it.copy(from = "1 page", pages = listOf(page), searched = "popular board games") }
        assertEquals("Yes. It's from example.com, and I checked it against what that page says.", Record.whence(Record.meant(looked.says("you found that online?"), looked)!!, "you found that online?"))
        val head = chat("what's popular in board games", "Party games.")
        assertNull(Record.whence(Record.meant(head.says("source?"), head)!!, "source?"))
        assertTrue(Record.canCheck(head.chat[0], head.chat[1]))
        assertTrue(Record.noSource("source?").startsWith("There's no source")); assertTrue(Record.noSource("You found that online?").startsWith("No,"))
        assertFalse(Record.canCheck(Msg(1, true, "tell me a joke", 0), Msg(2, false, "A horse walks into a bar.", 0)))
        // Asked twice, it is still about the answer, and not about "no, I hadn't".
        val twice = chat("what's popular in board games", "Party games.", "did you look that up", "No, I hadn't looked that up.")
        assertEquals(2, Record.meant(twice.says("so what's the source"), twice)!!.id)
    }
    @Test fun whoSaidWhat() {
        val w = chat("I might paint the shed", "Nice! And you're right, blue would be too much.")
        assertEquals(Record.Asks.RIGHT, Record.asksWho(w.says("I'm right about what?"), w)); assertEquals(Record.Asks.WHEN, Record.asksWho(w.says("When did I say or imply that?"), w))
        assertEquals(Record.Asks.NEVER, Record.asksWho(w.says("I never said that"), w)); assertEquals(Record.Asks.NEVER, Record.asksWho(w.says("I didn't say anything about blue"), w)); assertEquals(Record.Asks.NEVER, Record.asksWho(w.says("You're putting words in my mouth"), w))
        assertEquals(Record.Asks.WHAT, Record.asksWho(w.says("what did I actually say"), w))
        for (t in listOf("did I tell you my wife's birthday?", "I never drink coffee", "I didn't mean to wake you up", "right", "when did they say it rains", "Did I mention my sister visits?")) assertNull(t, Record.asksWho(w.says(t), w))
        val m = chat("I hate mornings, always have", "Same.", "I might start running", "Evenings then, since you hate mornings.")
        assertEquals(Record.Asks.WHEN, Record.asksWho(m.says("when did I say I hate mornings?"), m))
        assertTrue(Record.youDid(m.chat[0], zone = java.time.ZoneOffset.UTC).endsWith("“I hate mornings, always have”"))
    }
    @Test fun aQuestionPutsNothingOnRecord() {
        val w = chat("So small doesn't mean small buttons? I like big ones.", "Right.", "is a cat easier?", "You're right, cats are easier. What's its name?")
        assertEquals(listOf("I like big ones."), Record.yours(4, w).map { it.second }); assertEquals("You're right, cats are easier.", Record.piece(w.chat[3]))
    }
    @Test fun owningUp() {
        assertTrue(Record.admits("You didn't, I got that wrong.")); assertTrue(Record.admits("Oh, you never said that. My mix-up."))
        assertFalse(Record.admits("You're right that I'm still figuring it out.")); assertFalse(Record.admits("Whoops, my bad! What were you thinking?"))
        for (a in Record.Asks.entries.filter { it != Record.Asks.WHAT }) assertTrue(Record.plainly(a), Record.admits(Record.plainly(a)))
    }
    @Test fun wordsInYourMouth() {
        assertNotNull(Record.putsInYourMouth("Ha, sure. But you're totally right, I'm still learning the fine details."))
        assertNotNull(Record.putsInYourMouth("By name, like you wanted.")); for (t in listOf("I'd start with the note-taker because you mentioned wanting to capture thoughts.", "You told me you hate mornings.", "Since you were talking about things bugging you, a list.", "Since you asked for something small, a timer.")) assertNotNull(t, Record.putsInYourMouth(t)); for (t in listOf("You didn't say that, my mistake.", "Tell me what you want.", "Anything you like.")) assertNull(t, Record.putsInYourMouth(t)); assertNull(Record.putsInYourMouth("You're right! Let's do it.")); assertNull(Record.putsInYourMouth("It's right there."))
        assertEquals("Ha, sure.", Record.without("Ha, sure. But you're right, I'm still new.", "But you're right, I'm still new."))
        assertTrue(Record.onlyAsks("So what sticks out to you?")); assertFalse(Record.onlyAsks("No. What sticks out to you?"))
    }
    @Test fun aTeaseIsNoSearch() {
        for (t in listOf("And here I was thinking you can only make sticky notes haha", "I thought you were smarter than that", "you're just a toaster")) assertTrue(t, Record.teases(t))
        for (t in listOf("look up what you can make", "I think the bird is a swift", "can you only do timers?")) assertFalse(t, Record.teases(t))
        for (t in listOf("google swift for beginners, i keep seeing them over my roof", "ok google easy bread recipes", "google it")) assertTrue(t, Lookup.wants(t))
        for (t in listOf("google is weird", "Google Play is slow", "google maps sent me the wrong way", "google says it rains")) assertFalse(t, Lookup.wants(t))
    }
    @Test fun goingFirst() {
        for (t in listOf("I'm not sure. Anyway, what should we do?", "what should we make", "you pick", "idk, you tell me", "any other ideas?", "let's build something", "so what now", "got any app ideas for me?", "I don't know, you tell me")) assertTrue(t, Lead.asks(t))
        for (t in listOf("what should we do about the blue button", "let's build a tea timer", "what should I cook tonight", "tell me about whales", "what do we do if it rains", "ideas are cheap", "what should the button say")) assertFalse(t, Lead.asks(t))
        assertFalse(Lead.leads("We should figure out what the little app is actually for!")); assertFalse(Lead.leads("What do you want to make?"))
        val two = chat("what should we make", "A bin checker with tonight's color, or a list of plants with the last water day. I'd start with the bins, because the trash can't wait.")
        assertTrue(Lead.told(two, two.says("you pick")).contains("Take one of those")); assertTrue(Lead.told(two, two.says("any other ideas?")).contains("Offer two small apps"))
        for (i in 0..80) { val t = Lead.plainly(i, two); assertTrue(t, Lead.leads(t)); assertNull(t, Limits.offered(t, null)); assertNull(t, Manners.broken(t)) }
    }
    @Test fun whatIsGoingOnRightNow() {
        for (t in listOf("What's fresh and popular in the world of android apps?", "what are people into right now", "so what's everybody using for budgeting lately", "ok what's new with folding phones?", "Yes. What's trending in knitting?", "and what's popular in origami these days?")) assertTrue(t, Lookup.isNow(t) || Lookup.isFresh(t))
        for (t in listOf("what's new?", "how have you been lately", "what's new with my app", "I've been tired lately", "people like that annoy me")) assertFalse(t, Lookup.isNow(t))
        assertTrue(Record.claimsNow("People are really into budgeting apps right now.")); assertFalse(Record.claimsNow("A cat has four legs."))
    }
    @Test fun theseDaysPointsAtTheCalendar() {
        val steps = chat("how do I fold a crane", "Like this:\n1. Fold it.\n2. Turn it.")
        assertFalse(Explain.goesOn(steps.says("and what's popular in origami these days?"), steps)); assertTrue(Explain.goesOn(steps.says("what's the hardest part of that?"), steps))
        assertTrue(Research.saysNothing("• Creator: Not mentioned in the notes.")); assertFalse(Research.saysNothing("• Basil: not happy below 50 degrees."))
    }
    @Test fun theWrongMeaning() {
        val w = chat("google swift for beginners", "Swift is a language by Apple.") { it.copy(from = "1 page", searched = "swift for beginners", pages = listOf(WebPage("Swift", "https://example.com"))) }
        for (t in listOf("the bird!! swifts. not the coding language", "I meant the bird", "no the bird that flies over my roof", "the bird not the language, where does it nest", "birds! not the programming thing", "ha no, swift like the bird, not the language", "Ah, another mix-up of word meaning. I meant swift as in the bird, not the language for coding apps")) assertTrue(t, Lookup.corrects(w.says(t), w))
        for (t in listOf("no thanks", "not bad", "cool, that helps", "nice, how long does it take to learn?", "hm, that's not the best answer")) assertFalse(t, Lookup.corrects(w.says(t), w))
        for (t in listOf("in texas i mean", "I meant for kids", "no i mean for a five year old")) assertFalse(t, Lookup.wrongMeaning(t)); assertTrue(Lookup.wrongMeaning("I meant the bird"))
        assertFalse(chat("hi", "hey").let { Lookup.corrects(it.says("I meant the bird"), it) })
        assertTrue(Research.plan(w.says("the bird!!"), w, today = "Thursday, December 31, 2026").contains("search for 2026"))
    }
    @Test fun anotherOne() {
        val two = chat("surprise me", "A freezer list, or a chore wheel for the week. I'd start with the freezer list, because nobody likes mystery soup.")
        for (t in listOf("nah, another one", "something else", "what else?")) assertTrue(t, Lead.another(two.says(t), two))
        assertFalse(Lead.another(two.says("ok yes make that"), two)); assertFalse(chat("hi", "Hey!").let { Lead.another(it.says("another one"), it) })
        val school = chat("my kid starts school in fall", "Big step! You were right to pick the small school.")
        assertEquals(Record.Asks.WHEN, Record.asksWho(school.says("we haven't picked any school. when did I say we did"), school))
    }
    @Test fun whyItSaidThat() {
        val sorry = chat("the dog barks at the mail", "You didn't say that, I got it wrong.")
        for (t in listOf("ok. but where did you get the uniform thing from", "why did you say it then", "so where does that come from")) assertTrue(t, Record.asksWhy(sorry.says(t), sorry))
        for (t in listOf("ok, no worries", "where can I get dog food")) assertFalse(t, Record.asksWhy(sorry.says(t), sorry))
        assertFalse(chat("hi", "Hey!").let { Record.asksWhy(it.says("why did you say it"), it) })
    }
    @Test fun aNameWhenYouAskForOne() {
        for (t in listOf("Oh, a boat! That's a big decision.", "A boat name is such a big deal. You gotta match the vibe, don't you?")) assertTrue(t, Record.namesNone("what would you name a boat", t))
        for (t in listOf("Something cheeky, like \"Slightly Salty.\"", "I'd go with Salty, no question.", "Maybe “Waffles”.")) assertFalse(t, Record.namesNone("whats a good name for a boat", t))
        assertFalse(Record.namesNone("what would you do", "I'd wait a day."))
    }
    @Test fun inYourOwnWords() {
        val y = listOf("I like tea", "we moved the couch twice and it still blocks the heater", "I don't like green walls")
        assertEquals(1, Record.inYourWords(listOf("Then the other wall, since you said it blocks the heater."), y))
        assertEquals(1, Record.inYourWords(listOf("Sure.", "when did I say it blocks the heater?"), y))
        // A "not" on one side only, a word that never came, or only one word: the model decides.
        for (t in listOf("You said you want green walls.", "You said the heater blocks the window.", "Like you said, tea.")) assertNull(t, Record.inYourWords(listOf(t), y))
    }
    @Test fun theClosestThing() {
        assertEquals(1, Record.closest("You're right that the button is hard to hit.", listOf("what color would you take", "the button is way too small")))
        assertNull(Record.closest("You're right that I'm still figuring out how to make things look perfect.", listOf("let's make a little app", "I'm only used to regular sized apps")))
    }
    @Test fun ideasYouDidntTakeUp() {
        val w = chat("anyway, what should we do?", "A travel packing list that knows your packing mistakes, or a size card. I'd start with the packing list, because everybody forgets the charger.")
        fun left(t: String) = Lead.aside(w.says(t), w).chat.size
        assertEquals(1, left("sure, web search what's new for android apps right now")); assertEquals(2, left("look up how to do that")); assertEquals(2, left("search what people put on a packing list"))
        assertTrue(Research.saysNothing("• No specific apps were found in the provided web pages.")); assertTrue(Research.saysNothing("It looks like the search results didn't bring up any apps."))
    }
    @Test fun freshIdeas() {
        val none = chat("hi", "hey"); val first = Lead.some(7, none, 2).map { it.first }
        // What it brought up a moment ago goes to the end of the list.
        val then = chat("hi", "Two ideas. One is ${first[0]}. The other is ${first[1]}.")
        for (i in 0..40) assertTrue(Lead.some(i, then, 4).none { it.first in first })
    }
    @Test fun aFewWordsBeforeTheQuestion() {
        for (t in listOf("barely lol. so what do we build", "I'm not sure. Anyway, what should we do?", "long day. surprise me", "surprise me with an app idea", "give me a good idea")) assertTrue(t, Lead.asks(t))
        for (t in listOf("My boss yelled at me. What should I do?", "is it raining? what should we do", "The build broke. what now is wrong with it")) assertFalse(t, Lead.asks(t))
    }
    @Test fun itTakesNothingBack() {
        val sorry = chat("Tea is nice.", "You're so right about mornings!", "when did I say that?", "You didn't say that, I got it wrong.")
        assertTrue(Record.admits(Record.claim(chat("Tea is nice.", "You didn't say that, I got it wrong.").let { it.says("when did I say that?") }, chat("Tea is nice.", "You didn't say that, I got it wrong."))!!.text))
        assertTrue(Record.didAgree(sorry.says("I'm right about what?"), sorry))
        val none = chat("Tea is nice.", "We could make a tea timer. It may need a second try to feel just right for you.")
        assertFalse(Record.didAgree(none.says("I'm right about what?"), none))
        // A question in the middle is left out, and the quote shows that.
        assertEquals("I like tea. … I hate mornings.", Record.yours(3, chat("I like tea. Do you? I hate mornings.", "Ha.")).single().second)
    }
}
