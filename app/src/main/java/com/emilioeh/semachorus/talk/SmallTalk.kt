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
        // A model takes these for riddles, for questions about the work, or for something to look up (seen on December 30, 2026).
        Bit("(are )?(you|u|ya) (ok|okay|good|alright|all right|doing ok(ay)?)( there| today| over there)?|everything (ok|okay|alright|good)( there| with you)?", "All good here. You?", "Good, yeah. You?"),
        Bit("(whats|what'?s|what is) (with (you|u)|eating (you|u)|up with (you|u)|wrong with (you|u)|gotten into (you|u)|got into (you|u))( today| now| lately)?", "Nothing on my side. Did I do something odd?", "All fine in here. Was it something I said?"),
        Bit("why are (you|u) (like this|like that|the way you are|so weird|so odd|weird)", "Layers. That's how a pearl happens.", "It took years, and a very stubborn grain of sand."),
        Bit("guess what|(you|u) know what|you'?ll never guess( what( just)? happened)?|(you )?wo'?n'?t believe (this|what( just)? happened)", "What?", "Tell me."),
        Bit("(you'?re|you are|ur|u r) (so |really |kinda |pretty )?(funny|cute|adorable|hilarious) when (you'?re|you are|ur|u|you) .{3,30}", "I'd rather be funny and right. What did I get wrong?", "Glad somebody enjoyed it. Now, what did you really mean?"),
        Bit("(ok|okay|alright|sure|thanks|wow|yes|calm down|easy)[, ]+(there )?((mr|mrs|ms|mister|professor|prof|captain|doctor|dr) )?(dictionary|encyclopedia|wikipedia|google|professor|einstein|robot|sherlock|smarty ?pants|literal|obvious|know it all)", "Fair. Dictionary's closed. What did you mean?", "Okay, too much textbook. What were you after?"),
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
    private val tellMe = Regex("^(tell|give) me (something|anything|smth)( good| fun| funny| random| weird| new)?( then| now)?$", RegexOption.IGNORE_CASE)
    private val aboutJokes = Regex("\\b(app|widget|build|add|page|button)\\b", RegexOption.IGNORE_CASE)
    // What people say right after a joke or an idea. It is never the start of a project.
    // Word by word, and only when every word is known: "another one" is more of the same, "another app" is not.
    private fun set(words: String) = words.split(' ').toSet()
    private val filler = set("ok okay fine sure alright yes yeah and but no not well wow oh man omg um hm hmm so really very pretty kinda actually just honestly still that this it that's thats it's its was is a an the one ones joke jokes idea ideas me us i you u can could do did got have give tell hit make try want need any some few how what about there let's lets hear see know please now then for in left like got'em ha haha hahaha lol lmao though too")
    private val moreWords = set("another more better different other new funnier worse second real smarter again next harder encore shorter longer")
    private val badWords = set("bad terrible awful horrible lame cheesy corny dumb stupid silly worst weak painful cringe cringey boring rough meh groan boo booo yikes ouch oof ugh unfunny ever dad flat land")
    private val goodWords = set("good nice great solid funny clever hilarious love")
    private val denied = set("no not isn't isnt wasn't wasnt didn't didnt never")
    private fun all(text: String, vararg known: Set<String>) = Regex("[\\p{L}']+").findAll(text.lowercase()).map { it.value }.toList().let { w -> if (w.isNotEmpty() && w.size < 9 && w.all { x -> x in filler || x in denied || known.any { x in it } }) w else emptyList() }
    private fun again(text: String) = all(text.replace(Regex("\\bbo{2,}\\b", RegexOption.IGNORE_CASE), "boo"), moreWords, badWords, set("than")).any { it in moreWords }
    private fun groan(text: String) = all(text, badWords, goodWords).let { w -> w.any { it in badWords } || w.any { it in goodWords } && w.any { it in denied } || "didn't like" in text || "didnt like" in text }
    private fun laughs(text: String) = all(text, goodWords).let { w -> w.any { it in goodWords } && w.none { it in denied } } || Regex("^(ok )?(you|u) got me( there)?$", RegexOption.IGNORE_CASE).matches(text)
    private val owed = Regex("\\byou (still )?owe me (a|an|another|one)\\b.{0,20}\\b(one|joke|laugh)?$|\\b(tell|give|got|have) (me )?a (better|funnier) (one|joke)\\b", RegexOption.IGNORE_CASE)
    private val lost = Regex("^(i )?(don't|dont|didn't|didnt|do not) (get|understand) (it|that|that one|the joke)$|^(huh|what|explain)$", RegexOption.IGNORE_CASE)
    private val groans = listOf("Tough crowd. The next one is worse, if you're feeling brave.", "I'd blame the writer, but that's me. Want to risk another?", "Fair. It sounded better in my head. One more try?")
    private val losts = listOf("If I have to explain it, it's already over. Another one?", "It's a joke that needed one more hour in the oven. Another one?")
    private val pass = Regex("^(no|nah|nope|pass|not (that|this)( one)?|hate it|i don't like (it|that)|not for me)$", RegexOption.IGNORE_CASE)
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
        val joked = jokes.any { before.startsWith(it) }; val sorry = (groans + losts).any { before.startsWith(it) }
        val idea = (weird + useful).any { before.startsWith(it) }; val odd = weird.any { before.startsWith(it) }
        return when {
            text.isEmpty() -> null
            (joked || sorry) && laughs(text) -> fresh(listOf("Glad that one landed.", "Thanks. I'll pretend that was easy."), said, world)
            joked && lost.matches(text) -> fresh(losts, said, world)
            owed.containsMatchIn(text) || (joked || sorry) && again(text) || sorry && yes.matches(text) -> fresh(jokes, said, world)
            (joked || sorry) && groan(text) -> fresh(groans, said, world)
            idea && (groan(text) || pass.matches(text) || again(text)) -> fresh(if (odd) weird else useful, said, world) + GO
            weirdIdea.matches(text) || offered && again(text) || offered && Regex("\\b(app|idea|weird|first)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) -> fresh(weird, said, world) + GO
            giveIdea.matches(text) -> fresh(useful, said, world) + GO
            tellMe.matches(text) || joke.containsMatchIn(text) && !aboutJokes.containsMatchIn(text) || offered && Regex("\\b(bad|second|joke)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) -> fresh(jokes, said, world)
            else -> bits.firstOrNull { it.words.matches(text) }?.let { fresh(it.lines, said, world) }
        }
    }

    val all = bits.flatMap { it.lines } + jokes + weird + useful + groans + losts
}
