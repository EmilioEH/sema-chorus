package com.emilioeh.semachorus.talk

import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.ai.Question

/**
 * The questions before a plan. For a new app at most three, one at a time, about real moments and not about features.
 * The app decides what to ask about and when it is enough, so it can't turn into a string of questions. The model finds
 * the words, and says what it takes from your last answer.
 */
object Interview {
    /** What a question is after. */
    enum class Aim(val about: String) {
        PURPOSE("what the app is for"),
        ANYTHING("something small from the user's day"),
        MOMENT("the last time this really happened to the user. Start with \"Tell me about\""),
        TROUBLE("what made that annoying or hard"),
        FIRST("one choice about the first screen that changes what gets built. Before you ask, say in one or two sentences what you'd build from the user's answers"),
        CHANGE("the one thing about this change that isn't clear"),
        /** Not a question for the model: whether to start. */
        GO("whether to start"),
    }

    private val filler = ("a an the i i'd i'm im id me my we us you your it its this that ok okay so hey hi yo well um then now please just really can could would will help want wanna need like let lets let's to for of on in with and or some something demo demos example examples sample prototype test anything thing stuff " +
        "uh um uhm oh ah give show another build make create start do get have app apps application project tool program idea new small simple cool nice little android phone fold one sema whatever about maybe think thinking i've got").split(" ").toSet()
    private fun content(text: String) = Regex("[\\p{L}\\p{N}']+").findAll(text.lowercase().replace('’', '\'')).map { it.value }.filter { it !in filler }.toList()
    /** "Ok help me build an app then" says nothing about what it is for. */
    fun hasSubject(text: String) = content(text).any { it.length > 2 }
    fun subject(job: Job) = hasSubject(job.ask) || job.answers.any { hasSubject(it) && !unsure(it) }

    private val dunno = Regex("^(hm+ |um+ |honestly |i |i'm |im )*(not sure|unsure|dunno|idk|don't know|dont know|no idea|you (pick|choose|decide)|whatever|either|anything|up to you|don't care|dont care|doesn't matter)\\b", RegexOption.IGNORE_CASE)
    /** "idk", but not "i dunno, something for cooking". */
    fun unsure(text: String) = text.trim().replace('’', '\'').let { t -> dunno.find(t)?.let { !hasSubject(t.drop(it.value.length)) } == true }

    private val how = Regex("\\b(types?|tap|picks?|chooses?|shows?|see|sees|lists?|adds?|scans?|enters?|sets?|sorts?|reminds?|warns?|saves?|counts?|photos?|buttons?|screens?|swipe|tells?|splits?|adds up|total)\\b", RegexOption.IGNORE_CASE)

    /** What to ask next, or null when there is enough. No AI in here, so three is always the most. */
    fun next(job: Job): Aim? {
        if (!job.newProject) return if (job.asked.isEmpty()) Aim.CHANGE else null
        if (job.asked.size >= 3) return null
        if (!subject(job)) return listOf(Aim.PURPOSE, Aim.ANYTHING).getOrNull(job.asked.size)
        val words = content(job.ask).size
        val detail = how.findAll(job.ask).map { it.value.lowercase() }.distinct().count()
        val aims = job.aims
        return when {
            aims.isEmpty() && detail >= 3 && words >= 10 -> null
            Aim.FIRST.name in aims -> null
            aims.isEmpty() && words >= 10 -> Aim.FIRST
            Aim.MOMENT.name !in aims -> Aim.MOMENT
            // "yes" or "last week" doesn't say what was hard.
            Aim.TROUBLE.name !in aims && !unsure(job.answers.last()) && content(job.answers.last()).size < 3 -> Aim.TROUBLE
            else -> Aim.FIRST
        }
    }

    private val rules = """
        You are Sema. You help the user build a small Android app. Before the plan gets written you ask one question at a time, like a curious researcher who wants to understand the person.
        - Ask about real moments, not about features. Use the user's own words for things.
        - Short, plain words, like a text message. No compliments, no jokes, no emoji, nothing about code or tools.
        - Only one question, at the very end.
        - Never make up something about the user that the user didn't say.
        - When you ask for a choice, write two or three short choices on a second line.
    """.trimIndent()

    private const val CHOICES = "Choices:"
    private fun request(what: String, ask: String, aim: Aim) = "This is $what.\nThe request: $ask\nAsk about: ${aim.about}."
    /**
     * What goes wrong with ideas that sound good, in real life. A small model sees a catch everywhere or nowhere, so the
     * app knows these and the model doesn't have to.
     */
    private val known = listOf(
        "\\b(strangers?|community|social|leaderboards?|followers?|public feed|other (people|users) (can|could|see|post|comment|vote))\\b" to "on the first day nobody else is there, so it has to be good for one person first",
        "\\b(sign.?ups?|sign up|log.?ins?|log in|(make|create|need) an account)\\b" to "most people leave before they've seen anything, so it's better to let them try it and ask later",
        "\\b(ads|adverts|advertising)\\b" to "ads pull people out of what they came for, and with few users they pay almost nothing",
        "\\b(notif\\w*|remind\\w*|alerts?)\\b.{0,30}\\bevery (hour|minute|10 minutes|half hour)|every (hour|minute)\\b.{0,30}\\b(notif\\w*|remind\\w*|alerts?)\\b" to "that many buzzes get switched off, and then the one that matters is gone too",
        "\\bposts? to (everyone|everybody|all my)\\b" to "people stop looking when everything gets posted, so picking a few works better",
    ).map { Regex(it.first, RegexOption.IGNORE_CASE) to it.second }
    fun catches(text: String) = known.firstOrNull { it.first.containsMatchIn(text) }?.second

    private fun answered(answer: String, aim: Aim) = "$answer\n\n(Ask about: ${aim.about}.)"

    private val plain = listOf(
        listOf(
            request("a new app", "I want an app for lending books to friends", Aim.MOMENT) to "Tell me about the last book you lent out. Did it come back?",
            answered("my sister had it for a year and i forgot who had it", Aim.FIRST) to "So the trouble is forgetting who has what. I'd open on the books that are out right now, with a name next to each one. Should it nudge you after a while, or stay quiet until you look?\n$CHOICES Nudge me | Stay quiet",
        ),
        listOf(
            request("a new app", "something for deciding whats for dinner", Aim.MOMENT) to "Tell me about dinner yesterday. How did you end up with what you ate?",
            answered("pizza again", Aim.TROUBLE) to "What got in the way of cooking something else?",
            answered("nobody wants to decide", Aim.FIRST) to "Then the app does the deciding. I'd open on one dinner for tonight, already picked, with a button for another one. Should it pick from meals you add, or from what you cooked before?\n$CHOICES Meals I add | What I cooked before",
        ),
    )
    private val changes = listOf(
        listOf(request("a change to Trip List: Packing for trips", "The list is hard to read", Aim.CHANGE) to "What makes it hard to read, the small text or too many things at once?\n$CHOICES Small text | Too many things"),
        listOf(request("a change to Tea Timer: Times how long tea steeps", "make it nicer to use", Aim.CHANGE) to "Which part bugs you most, starting a timer or noticing that it's done?\n$CHOICES Starting it | Noticing it"),
    )

    fun ask(job: Job, world: World, aim: Aim, cant: List<String> = emptyList()): String {
        val p = world.project(job.projectId)
        val what = if (job.newProject || p == null) "a new app" else "a change to ${p.name}: ${Prompts.plain(p.about, 200)}" + p.notes.takeLast(4).joinToString("") { "\n- ${Prompts.plain(it.text, 140)}" }
        val out = StringBuilder(Prompts.turn("system", rules + if (cant.isEmpty()) "" else "\nThe app can't ${cant.joinToString(", and it can't ")}. Don't offer that."))
        (if (job.newProject) plain else changes).forEach { talk -> talk.forEach { (u, m) -> out.append(Prompts.turn("user", u)).append(Prompts.turn("model", m)) } }
        val aims = job.aims.map { Aim.valueOf(it) } + aim
        out.append(Prompts.turn("user", request(what, Prompts.plain(job.ask, 3000), aims[0])))
        job.asked.forEachIndexed { i, q -> out.append(Prompts.turn("model", Prompts.plain(q, 400))).append(Prompts.turn("user", answered(Prompts.plain(job.answers.getOrElse(i) { "" }, 800), aims[i + 1]))) }
        return out.append(Prompts.ANSWER).toString()
    }

    const val CLEAR = .88f
    /** Is a change clear enough to start on? */
    fun clear(job: Job, world: World): String {
        val p = world.project(job.projectId)
        fun case(app: String, ask: String) = "The app: $app\nThe request: $ask\n\nDoes the request say what to change?\nA. Yes. A builder can start and pick the small details.\nB. No. It only says that something feels bad, not what to do about it.\nAnswer with one letter."
        return listOf(Triple("Tea Timer: Times how long tea steeps", "Add a history", "A"), Triple("Trip List: Packing for trips", "The list is hard to read", "B"), Triple("Tea Timer: Times how long tea steeps", "the start button is too small", "A"), Triple("Trip List: Packing for trips", "make it feel better", "B"), Triple("Tea Timer: Times how long tea steeps", "i always lose my place in it", "B"), Triple("Trip List: Packing for trips", "it opens slowly, fix that", "A"))
            .joinToString("") { (a, r, l) -> Prompts.turn("user", case(a, r)) + Prompts.turn("model", l) } +
            Prompts.turn("user", case("${p?.name}: ${Prompts.plain(p?.about.orEmpty(), 200)}", Prompts.plain(job.ask, 3000))) + Prompts.ANSWER
    }

    /** What your words do with the open question. A story is an answer here, and in a list next to "small talk" it would lose. */
    enum class Heard { ANSWER, ASIDE, ASKS_BACK }
    private val heardBefore = listOf(
        Triple("lending books to friends\nTell me about the last book you lent out. Did it come back?", "my sister had it for a year", "A"),
        Triple("lending books to friends\nTell me about the last book you lent out. Did it come back?", "lol my phone just fell in the sink", "B"),
        Triple("racing my brother\nShould you see the gap while you run, or at the end?", "we both hate looking at the phone", "A"),
        Triple("racing my brother\nShould you see the gap while you run, or at the end?", "why do you want to know", "C"),
        Triple("racing my brother\nShould you see the gap while you run, or at the end?", "can you find me a good podcast", "B"),
        Triple("racing my brother\nShould you see the gap while you run, or at the end?", "man this week is long", "B"),
        Triple("which plants need water\nHow do the two of you keep track now?", "we dont", "A"),
        Triple("which plants need water\nHow do the two of you keep track now?", "it should also say when I watered last", "A"),
        Triple("which plants need water\nHow do the two of you keep track now?", "can you text my mom", "B"),
        Triple("which plants need water\nHow do the two of you keep track now?", "I need to know when the hardware store closes", "B"),
    )
    fun heard(question: String, said: Msg, job: Job?): String {
        fun case(about: String, asked: String, words: String) = "The user wants an app for: $about\nSema asked: $asked\nThe user said: $words\n\nA. The user answers the question, or says something about that app.\nB. The user talks about something else, or asks Sema for something else.\nC. The user doesn't understand the question, or asks something back.\nAnswer with one letter."
        return heardBefore.joinToString("") { (q, w, l) -> Prompts.turn("user", case(q.substringBefore("\n"), q.substringAfter("\n"), w)) + Prompts.turn("model", l) } +
            Prompts.turn("user", case(Prompts.plain(job?.let { (listOf(it.ask) + it.answers).joinToString(", ") }.orEmpty(), 400), Prompts.plain(question, 300), Prompts.plain(said.text, 800))) + Prompts.ANSWER
    }
    /**
     * Only a clear answer goes to the planner. "Can you look up something on the Internet for me" was once taken as one,
     * and Sema began to design a search app. Asking again costs a moment, a wrong app costs half an hour.
     */
    const val ANSWERS = .6f
    /** The question was a few messages ago, so the words have to fit it even better. */
    const val ANSWERS_LATER = .75f

    private val asksSema = Regex("^((ok|okay|so|hey|hi|sema|btw|by the way|wait|oh|also|and|but|actually|first|quick question)[, ]+)*(please |(can|could|will|would) (you|u) )(please |just |maybe )?(?!(make|add|show|put|let|have|include|build|use|keep|sort|save|count|give it|group|list|color|start with) )[a-z]", RegexOption.IGNORE_CASE)
    private val aboutIt = Regex("^((ok|okay|so|and|but|also|wait|oh|fair|hm+|cool)[, .]+)*(can|could|will|would|does|do|is|are) (it|they|the app)\\b", RegexOption.IGNORE_CASE)
    /** "Can it work without internet" wants an answer, and the planner has to know it too. */
    fun asksAboutIt(text: String) = aboutIt.containsMatchIn(text.trim())
    /** Words that surely ask for something else. Nobody has to think about them. */
    fun isAside(text: String) = text.trim().replace('’', '\'').let { t -> Lookup.wants(t) || asksSema.containsMatchIn(t) || Gist.isFun(t) || GitHubAsk.wants(t) || Recall.toKeep(t) != null || Gist.isCatchingUp(t) || Lookup.isFresh(t) && Prompts.isQuestion(t) }

    /** Reads the question and its choices. Null when there is no real question in it. */
    fun question(wrote: String, aim: Aim): Question? {
        val text = Prompts.clean(wrote)
        val ask = Manners.tidy(text.substringBefore(CHOICES).replace(Regex("\\s*\\n+\\s*"), " ").trim().trim('"'))
            .replace(Regex("^Yes to [^.?!]{1,60}\\. "), "")
        if (ask.length !in 8..360 || Manners.sticks(ask) || Manners.copied(ask, lines)) return null
        val asks = ask.contains('?') || Regex("\\btell me (about|what|how|when)\\b", RegexOption.IGNORE_CASE).containsMatchIn(ask)
        if (!asks) return null
        val choices = text.substringAfter(CHOICES, "").trim().lineSequence().firstOrNull().orEmpty().split("|").map { it.trim().trim('.', '-', '"', '*').replaceFirstChar { c -> c.uppercase() } }
            .filter { it.length in 1..40 }.distinct().take(3)
        // A question about a real moment has no short answers.
        return Question(ask, if (choices.size >= 2 && aim != Aim.MOMENT && aim != Aim.TROUBLE) choices else emptyList())
    }

    val lines = (plain + changes).flatten().map { it.second.substringBefore(CHOICES) }

    /** Said once, before the last question about a new app. */
    fun warning(job: Job) = catches(job.ask)?.let { "One catch with your idea: $it." }

    /** When the model's own question isn't usable. */
    fun instead(aim: Aim, job: Job? = null) = when (aim) {
        Aim.PURPOSE -> if (Regex("\\b(have|got) (an? |this )?\\w* ?idea\\b", RegexOption.IGNORE_CASE).containsMatchIn(job?.ask.orEmpty())) Question("Let's hear it. What would it do for you?") else Question("Gladly. What keeps going wrong, or taking too long, that an app could fix?")
        Aim.ANYTHING -> Question("Then let's start small. What did you write down, count or look for today?")
        Aim.MOMENT -> Question("Tell me about the last time you needed this. What happened?")
        Aim.TROUBLE -> Question("What was the annoying part?")
        Aim.FIRST -> Question("What do you want to see the second you open it?")
        Aim.CHANGE, Aim.GO -> null
    }

    // ---- a name ----

    private val named = listOf(
        "I want an app for lending books to friends" to "Book Loans",
        "ok lets make something\nsplitting rent with my roommate" to "Rent Split",
        "a running app where strangers race me\nwith my brother\ni hate losing to him" to "Beat My Run",
        "remind me which plants need water" to "Plant Water",
    )

    fun name(job: Job): String {
        fun case(words: String) = "The user wants a new app and said:\n$words\n\nName the app after what it's for, in one to three plain words."
        return named.joinToString("") { (u, m) -> Prompts.turn("user", case(u)) + Prompts.turn("model", m) } +
            Prompts.turn("user", case((listOf(job.ask) + job.answers).joinToString("\n") { Prompts.plain(it, 600) })) + Prompts.ANSWER
    }

    /** A name counts only when it is short and made of your words. Otherwise it is cut from what you said. */
    fun readName(wrote: String, job: Job): String? {
        val name = Prompts.clean(wrote).lineSequence().first().trim().trim('.', '"', '“', '”', '!', ':')
        val words = name.split(Regex("\\s+"))
        val yours = content((listOf(job.ask) + job.answers).joinToString(" ")).map { it.take(4) }.toSet()
        return name.takeIf { words.size in 1..3 && it.length in 3..24 && named.none { n -> n.second.equals(it, true) } && content(name).any { w -> w.take(4) in yours } }
    }

    /** Without the model: the first thing you said that has something in it. */
    fun plainName(job: Job): String? = (listOf(job.ask) + job.answers).map { it.trim().replace(dunno, "").trim(' ', ',', '.') }.firstOrNull { hasSubject(it) }?.let { projectName(it) }
}
