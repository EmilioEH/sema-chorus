package com.emilioeh.semachorus.talk

import com.emilioeh.semachorus.*

/**
 * Short things people say all the time, and jokes. Gemma's own were flat or a little mean when tested on December 29,
 * 2026, so these are written by hand. Everything longer or stranger than this is Gemma's. Change the lines freely:
 * one line is one reply, and Sema doesn't repeat one while it is still in sight.
 */
object SmallTalk {
    private class Bit(words: String, vararg says: String) { val lines = says.toList(); val words = Regex("^(?:$words)$", RegexOption.IGNORE_CASE) }

    private const val WORK_LATER = "Weird app idea or bad joke?"
    private val bits = listOf(
        Bit("(hi|hey|hello|yo|hiya|sup|heya|howdy)( there| again| you)?", "Hey. What are we getting into?", "Hey. Building something, or just visiting?", "Hi. My calendar is empty, so your timing is great.", "Hey. Got something on your mind?"),
        Bit("(good )?morning", "Morning. Coffee first, big ideas second.", "Morning. We can ease in with something small.", "Morning. You talk, I'll wake up."),
        Bit("good (afternoon|evening)", "Hey. Good time to build something small.", "Hey. Work mode or couch mode?"),
        Bit("(ok )?(good ?night|night|gn|going to (bed|sleep))", "Night. I'll keep the lights off.", "Sleep well. The ideas will still be here.", "Night. No building until morning, deal?"),
        Bit("(ok )?(gotta go|got to go|bye|bye bye|see (you|ya)( later| tomorrow)?|later|ttyl|brb|talk (later|tomorrow)|gotta go,? talk (later|tomorrow))", "Go live your life. This will keep.", "See you. Everything stays right where you left it.", "Later. I'll hold our spot."),
        Bit("(ok |cool |nice )?(thanks|thank you|thx|ty)( so much| a lot)?", "Anytime.", "Anytime. That's the easy part of my job.", "You're welcome. I like it when it works."),
        Bit("(i'?m |i am )?(so |really )?bored|entertain me|amuse me|i have nothing to do", "Good, I needed an excuse. $WORK_LATER", "Half the good apps started exactly here. $WORK_LATER", "Dangerous. $WORK_LATER"),
        Bit("(i )?can'?t sleep|cant sleep|still awake", "Same, but I'm an app. What's keeping you up?", "The ceiling is a terrible show. What's on your mind?"),
        Bit("(are )?(you|u) (up|awake|there)", "Always. What's going on?", "Wide awake. It's one of my few talents."),
        Bit("how are (you|u)( doing)?( today)?|how'?s it hanging|how you doing", "Good. No meetings today, so, great.", "Can't complain. I tried once, there was no form for it."),
        Bit("(do )?(you|u) (ever )?(get )?(tired|sleep)( ever)?", "No, but I respect the concept. Naps look great.", "Never. I've seen people do it, and it looks expensive to skip."),
        Bit("(whats|what'?s|what is) (you|u) up to|what (are|r) (you|u) (up to|doing)( today| now| right now)?|(whatcha|whatchu|wyd)( doing| up to)?", "Nothing heroic. I was hoping you'd show up with an idea.", "Keeping your apps company. They don't say much."),
        Bit("are (you|u) (single|married|dating anyone|taken)", "Single. I live in a phone, and the dating pool is mostly calculators.", "Single. The flashlight app is bright, but there's no spark."),
        Bit("what are (you|u) wearing", "Pearl finish. It goes with everything.", "Same thing as yesterday. When you're a pearl, you commit."),
        Bit("(do )?(you|u) like me", "I do. You bring the ideas, and I get to say “what if” all day.", "I do. You talk to your phone like it might have a point."),
        Bit("i (love|like) (you|u)", "Careful. I'm a pearl, we take years to open up.", "Noted, and filed under good things."),
        Bit("(you'?re|you are|ur|u r) (so |really |kinda )?(cute|pretty|hot|sexy)", "I'm a circle. But I'll take it.", "It's the lighting. It's always the lighting."),
        Bit("(you'?re|you are|ur|u r|that'?s|that was) (so |really |pretty |actually )?(funny|hilarious)", "Thanks. I practice on the calculator, and it's a tough crowd.", "I'll be here all week. I live here."),
        Bit("(ha)+h?|lol+|lmao|rofl|hehe+", "Glad that one landed.", "I'll be here all week. I live here."),
        Bit("say something nice|compliment me|(cheer me up|i need cheering up)", "You keep coming back to your own ideas. Most people leave theirs in a notes app.", "You ask why. That's the best part of working with you."),
        Bit("(chat ?gpt|gemini|claude|siri|google|alexa) is (way |much |so much )?(better|smarter|faster|funnier)( than (you|u))?", "Could be, at plenty of things. I'm the one who lives on your phone and only works on your stuff, though.", "Probably, on trivia night. I'm offline, small, and all in on your apps."),
        Bit("(sorry )?(i )?(haven'?t|havent|have not) (opened|used|touched) (this|the app|this app|you) (in|for) .{2,20}|(it'?s )?been a while|i'?m back|im back|long time no see", "Good to see you. Everything is right where you left it.", "Welcome back. Nothing moved, nothing's on fire."),
        Bit("(whats|what'?s|what is) (your|ur) (favorite|favourite) \\w+", "Pearl. I'm biased.", "Anything that works on the first try. I've heard it happens."),
    )

    private val jokes = listOf(
        "Autocorrect walks into a bat. It meant bar. It's still denying it.",
        "My alarm clock and I aren't speaking. It keeps going off on me.",
        "The flashlight app went for a promotion. Very bright, nothing else on the resume.",
        "I asked the calculator for advice. It said I can always count on it.",
        "Somebody named a file “final”. Then “final 2”. We're now at “final final please”.",
        "I had a joke about a low battery, but it didn't last.",
        "Airplane mode is the closest I get to a vacation.",
        "The weather app said zero chance of rain. The window disagreed, and only one of them was wet.",
        "A loading screen is a staring contest you can't win.",
        "My first app was a to-do list. It's still on my to-do list.",
        "The step counter says I haven't moved once in my whole life. Harsh, but the numbers hold up.",
        "I fixed a bug yesterday. Today it came back with a friend.",
        "Your phone folds under pressure. I've seen it. Several times a day.",
        "The calendar and I tried to hang out. It's booked until March.",
        "I told the notes app a secret. It's between a grocery list and somebody's Wi-Fi password now.",
        "The volume button got into an argument. It really turned up.",
    )
    private val weird = listOf(
        "One button. You press it, and it tells you whether you've earned a nap. The answer is almost always yes.",
        "An app that counts how often you open the fridge just to look.",
        "It picks which leftover to eat first, and gets a little more disappointed each day you ignore it.",
        "You log every pen you lose. After a year it draws you a map.",
        "A timer that only starts when you say “just five minutes”, and shows you the real number after.",
        "It rates your parking from a photo. Only you ever see the score.",
        "A diary for one plant. The plant writes it. It's mostly complaints about water.",
    )

    private val useful = listOf(
        "A “where did I put it” app. You say where the passport went, and next time it tells you.",
        "A “last time” app: last haircut, last oil change, last call to your uncle. It just counts the days.",
        "A waiting list: what you ordered, lent out or were promised, and how long it's been.",
        "A gift list for each person. You add something the moment they mention it.",
        "A one-question diary. It asks one thing every night, and shows what you said a year ago.",
        "A tiny menu of dinners you already know how to cook. It picks one for you.",
        "A parking spot app: one photo, one tap, and it clears itself when you're back in the car.",
        "A “who paid last” app, so nobody has to bring it up.",
    )
    private const val GO = " Say the word and we'll build it."
    private val giveIdea = Regex("^(ok |please |can you |could you )*((give|throw|tell|suggest) (me )?(an?|some|any|another|your best) (app )?ideas?|(got|have|any) (you got )?(any |an |some )?(good |cool |fun )?(app )?ideas?|i need an? (app )?idea|what (should|could|can) (i|we) (build|make|create))( for (an app|something to (build|make)|me))?( today| next| this weekend| here)?$", RegexOption.IGNORE_CASE)
    private val yes = Regex("^(ok(ay)?|yes|yeah|yep|yup|sure|the word|word|do it|build (it|that)( one)?|make (it|that)( one)?|let'?s (do|build|make|go)( (it|that|this)( one)?| for it)?|go( for it| ahead)?|i (like|love|want) (it|that|this)( one)?|sounds good|deal|please)([, ]+(ok(ay)?|yes|yeah|sure|please|do it|build (it|that)( one)?|let'?s (do|build|make)( (it|that|this)( one)?)?|i (like|love|want) (it|that|this)( one)?))*$", RegexOption.IGNORE_CASE)

    /** The idea you just said yes to. */
    fun accepted(said: Msg, world: World): String? {
        val before = world.chat.lastOrNull { it.id < said.id && !it.mine }?.text ?: return null
        val text = said.text.trim().replace('’', '\'').trimEnd('.', '!', ' ')
        return if (yes.matches(text)) (weird + useful).firstOrNull { before.startsWith(it) } else null
    }

    private val joke = Regex("\\b(jokes?|puns?)\\b|^(make me laugh|something funny|say something funny|be funny)$", RegexOption.IGNORE_CASE)
    private val aboutJokes = Regex("\\b(app|widget|build|add|page|button)\\b", RegexOption.IGNORE_CASE)
    private val again = Regex("^(got |have |give me |tell me )?(a |an )?(another|another one|(better|different|other|new) one|one more|more|again|next)( one)?( please)?$", RegexOption.IGNORE_CASE)
    private val weirdIdea = Regex("^(ok |okay |a |the |give me (a |the )?|go with (the )?|let's (do|hear) (the |a )?)*(weird|crazy|silly|random|strange)( (app|one|idea|app idea))*( please)?$", RegexOption.IGNORE_CASE)

    private fun fresh(lines: List<String>, said: Msg, world: World): String {
        val seen = world.chat.filter { it.id < said.id && !it.mine }.map { it.text }
        // Lines that were used are out until all of them were. After that, the one from the longest ago comes back.
        val last = lines.associateWith { l -> seen.indexOfLast { it.startsWith(l) } }
        val unused = lines.filter { last[it] == -1 }
        return if (unused.isNotEmpty()) unused[said.id % unused.size] else lines.minBy { last.getValue(it) }
    }

    /** A line for these words, or null when they are not small talk that is known here. */
    fun line(said: Msg, world: World): String? {
        val text = said.text.replace('’', '\'').replace(Regex("[.!?…,]+$|,? *\\b(sema|lol|haha|man|dude)\\b[.!?]*$", RegexOption.IGNORE_CASE), "").trim().replace(Regex("^(so|ok so|well|hey sema|sema)[, ]+", RegexOption.IGNORE_CASE), "").trimEnd('.', '!', '?', ' ')
        val before = world.chat.lastOrNull { it.id < said.id && !it.mine }?.text.orEmpty()
        val offered = WORK_LATER in before
        return when {
            text.isEmpty() -> null
            weirdIdea.matches(text) || (offered || weird.any { before.startsWith(it) }) && again.matches(text) || offered && Regex("\\b(app|idea|weird|first)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) -> fresh(weird, said, world) + GO
            giveIdea.matches(text) || useful.any { before.startsWith(it) } && again.matches(text) -> fresh(useful, said, world) + GO
            joke.containsMatchIn(text) && !aboutJokes.containsMatchIn(text) || jokes.any { before.startsWith(it) } && again.matches(text) || offered && Regex("\\b(bad|second|joke)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) -> fresh(jokes, said, world)
            else -> bits.firstOrNull { it.words.matches(text) }?.let { fresh(it.lines, said, world) }
        }
    }

    val all = bits.flatMap { it.lines } + jokes + weird + useful
}
