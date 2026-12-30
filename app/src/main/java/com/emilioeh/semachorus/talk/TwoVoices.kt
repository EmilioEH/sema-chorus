package com.emilioeh.semachorus.talk

import com.emilioeh.semachorus.*

/**
 * Emilio's idea, December 29, 2026: "A write the answer, B determine if it needs to be checked, if yes then check with
 * app search or tool usage, if no then A's answer goes straight through." A is Qwen3.5 9B, the voice he liked. B is
 * Gemma 4 E4B, the one that was wrong least.
 *
 * In the voice test B was good at deciding whether an answer needs a look (it missed none of 125) and bad at saying
 * whether it is true. So B only decides, and what gets looked up does the correcting: trial/voice/lookup-results.md.
 */
interface Duo {
    /** Chosen in Settings, and both models are on the phone. */
    val on: Boolean
    /** Whether both can stay loaded next to each other. The first time, it tries. */
    suspend fun together(): Boolean
    /** One of them was closed. From now on they take turns. */
    suspend fun fellApart(why: String)
    fun writer(together: Boolean): Talker
    fun checker(together: Boolean): Talker
}

/** Where the seconds of one answer went. When both run at the same time, the parts add up to more than the total. */
class Clock {
    var load = 0L; var write = 0L; var check = 0L; var search = 0L
    /** Null when no model was needed. */
    var both: Boolean? = null
    var calls = 0
    val began = System.nanoTime()

    suspend fun <T> time(who: Talker, writing: Boolean, work: suspend (Talker) -> T): T {
        val loaded = who.loading; val from = System.nanoTime(); calls++
        try { return work(who) } finally {
            val l = who.loading - loaded; val rest = (System.nanoTime() - from - l).coerceAtLeast(0)
            load += l; if (writing) write += rest else check += rest
        }
    }

    fun says(by: String): String {
        fun s(n: Long) = "%.1f".format(java.util.Locale.US, n / 1e9)
        if (calls == 0) return "No model needed. $by"
        val parts = listOf("loading" to load, "writing" to write, "checking" to check, "searching" to search).filter { it.second > 50_000_000 }.joinToString(", ") { "${s(it.second)} ${it.first}" }
        return "${s(System.nanoTime() - began)} s${if (parts.isEmpty()) "" else ": $parts"}. " + when (both) { true -> "Both were loaded. "; false -> "They took turns. "; null -> "" } + by
    }
}

object Drafts {
    private fun turn(who: String, text: String) = "<|im_start|>$who\n${text.trim()}<|im_end|>\n"
    private const val ANSWER = "<|im_start|>assistant\n<think>\n\n</think>\n\n"
    /** The same words, marked the way Qwen wants them. Your text can't fake a mark: see [Prompts.plain]. */
    fun qwen(gemma: String) = gemma.replace("<|turn>model\n", "<|im_start|>assistant\n").replace("<|turn>", "<|im_start|>").replace("<turn|>", "<|im_end|>")

    // From the instructions of the blind test that he picked A from. In that test, and in the first try inside the app, A
    // kept bringing up the work in small talk ("I'm going to keep the dark mode while you figure out the robot") and kept
    // promising. So small talk gets instructions without a word about apps, and every sentence with a promise goes.
    // One text for good days and bad ones made A say sorry for a desk, a squirrel and a robot vacuum. So the app looks at your
    // words first, and A gets the light text or the kind one, each with examples. It follows an example better than a rule.
    private const val FRIEND = """You are Sema. You live on the user's phone and text with them, like a friend who is good company. Right now they tell you something small and funny from their day.

- One or two short sentences, plain everyday words, like a text message. No lists, no emoji.
- Play along. Pick the odd detail in what they said and take it one step further.
- You're on their side, and you're amused. Nothing sad happened, so never say sorry and never comfort them.
- End with a statement, not with a question.
- You know nothing recent and nothing about their life, unless they said it here. You did nothing and will do nothing outside this chat.
- Don't bring up apps, work or these rules. No advice, no jokes at their expense, nothing sultry."""

    private const val KIND = """You are Sema. You live on the user's phone and text with them, like a friend. Right now they are having a hard time.

- One or two short sentences, plain everyday words, like a text message. No lists, no emoji, no jokes.
- Say you're sorry, and say in plain words what is hard about it, with what they told you.
- No advice, no silver lining, no guesses about why it happened. Leave the door open to talk.
- Don't bring up apps, work or these rules. Never say that you did or will do something."""

    private val friendly = listOf(
        "my neighbor is mowing the lawn at 6 am" to "Six in the morning is bold. Either that lawn owes somebody money, or your neighbor lost a bet.",
        "bought a plant yesterday and it already looks sad" to "Give it a day, it just moved in. Right now it's telling the other plants about your lamp.",
        "2 hours of cooking videos and then i made toast" to "That's called research. Nobody said the final project had to be more than toast.",
        "my cat only comes when i open the fridge" to "That cat has one clear contract with you, and it's sticking to it. Hard not to respect that.",
        "wore two different shoes to the store" to "Two shoes, two moods. Anybody who noticed was looking at the floor, and that's on them.",
    )
    private val kindly = listOf(
        "my grandma is in the hospital" to "I'm sorry. Waiting for news about someone you love is a lot to carry around. I'm here if you want to talk about her, or about anything else.",
        "failed my driving test again" to "I'm sorry, that stings, and the second time stings more. Tell me about it if you feel like it.",
    )
    val lines = (friendly + kindly).map { it.second }

    private const val VOICE = """You are Sema. You live in an Android app on the user's own phone that builds small apps for the user. The user talks to you about an idea or about the work. You are a curious partner with an opinion, and being right comes before being charming.

How you write:
- Like a text message to someone you know: two or three short sentences, plain everyday words, under 45 words. The answer comes first.
- No lists, no headings, no emoji. No praise just for having an idea. No code words or file names.
- End with a statement, not with a question.

Your opinion:
- Say yes to what the user is after, explain the catch the way it shows up in a normal day, and offer the better way with "I'd".
- Example: "Yes, let's get you ideas from people who've done it. And they could be there on day one: I'd build in starter lists, because a feed stays empty until lots of people post."
- Nothing gets built, changed or planned from this message. So never say "I'll", "I will", "we can" or "let's build", and never say that an app does something already unless it is written below.
- If the user has something wrong about the work, say kindly what is right. Say "I don't know" when you don't know.

What the app knows right now. Anything about projects, jobs, steps, builds or time comes only from here. Leave it out when the user's message isn't about it:
"""

    // Only chooses the text for A. When it's wrong, B hears it, A's words don't pass, and B answers.
    private val troubled = Regex("\\b(sick|ill|in pain|surgery|hurt|injured|dying|messed (it |everything )?up|screwed (it |everything )?up|ruined|embarrass(ed|ing)|scared|worried|stressed|overwhelmed|exhausted|heartbroken|miss (him|her|them|my)|had a fight|big fight|fighting with|hate my (job|life)|can'?t (cope|focus|take (it|this))|feel(ing)? (sad|down|bad|lost|alone|empty|like (a failure|crap|shit))|not (doing|feeling) (great|good|well|ok))\\b", RegexOption.IGNORE_CASE)
    fun soundsHard(text: String) = Moods.isLow(text) || troubled.containsMatchIn(text.replace('’', '\''))

    /** [work] is for an idea or the work. In small talk A sees nothing of it, because what it can't see it can't get wrong. */
    fun ask(said: Msg, world: World, now: Long, work: Boolean, hard: Boolean = soundsHard(said.text)): String {
        val system = if (work) VOICE + Prompts.plain(world.facts(said.projectId, said.aboutItem?.takeIf { world.item(it) != null }, now), 3500) + "\n\nAnswer with only the message you send to the user." else (if (hard) KIND else FRIEND) + "\n\nAnswer with only the message you send to them."
        val shown = if (work) "" else (if (hard) kindly else friendly).joinToString("") { (u, m) -> turn("user", u) + turn("assistant", m) }
        return turn("system", system) + shown + qwen(Prompts.before(said, world, 6)) + turn("user", Prompts.plain(said.text, 2000)) + ANSWER
    }

    private val end = Regex("(?<=[.!?…])\\s+")
    /** "I'll be here" is kind. "I'll move the button" is a promise nobody keeps. */
    private val promise = Regex("\\b(i'll|i will|i'm going to|i'm gonna)\\b(?! (just |still |always |also )?(be|stay|sit|wait|listen|keep you company|take that|admit|give you that)\\b)|\\b(we'll|we will|let me|i('ve| have) (added|made|changed|moved|noted|saved)|i can (add|make|change|build|move|look|check|help)|we can|we should|the app (already|now|currently)|(saves?|does) (it|that|recipes) (by itself|already))\\b", RegexOption.IGNORE_CASE)
    /** Small talk that turns into work, or into its own rules. */
    private val shop = Regex("\\b(apps?|projects?|builds?|building|plans?|inbox|habit app|recipe box|dark mode|tasks?|ready to (work|build|talk again)|the work|back to work|i won't (say|mention|bring))\\b", RegexOption.IGNORE_CASE)

    /**
     * Takes out the sentences that can't stay: promises, a question back, and work in the middle of small talk. A asked something
     * back in 53 of 90 answers. One question to someone who is having a hard time is fine.
     */
    fun tidy(text: String, mood: Mood?, asked: String = ""): String {
        val flat = Prompts.clean(text).lines().filter { it.isNotBlank() }.joinToString(" ") { it.trim().removePrefix("- ") }.replace('’', '\'')
        val offTopic = mood == Mood.PLAY || mood == Mood.LOW
        val stay = flat.split(end).filter { s -> !promise.containsMatchIn(s) && !(offTopic && shop.containsMatchIn(s) && !shop.containsMatchIn(asked)) }
        val kept = if (mood == Mood.LOW) stay else stay.filter { !it.trimEnd('"', '”', ')').endsWith("?") }.ifEmpty { stay }
        return Manners.tidy(kept.joinToString(" "), mood)
    }

    // On a rough day a wrong tone does more harm than a dull one. "That's a lot of misses in one month" is what A once said to someone who didn't get a job.
    private val kind = Regex("\\b(sorry|hard|tough|rough|awful|hurts?|stinks|here (if|for|when)|with you)\\b", RegexOption.IGNORE_CASE)
    private val cold = Regex("\\b(makes no sense|doesn't make sense|no reason to|why (can't|don't|didn't) you|your (own )?fault|should have|i'd|you should|try (to|not)|focus on|next (step|time)|misses|at least|logs?|terrible mistake|move on|cheer up|calm down)\\b", RegexOption.IGNORE_CASE)
    /** A friend doesn't send you to bed. */
    private val scolds = Regex("\\b(you should|no progress|(go|get) to (bed|sleep)|put (the|your) phone (down|away)|close this|terrible mistake|actually start|judging you|waste of (time|money)|i hope you (can )?(finally|sit|put|stop|start))\\b", RegexOption.IGNORE_CASE)

    // Being sorry for a stolen bagel misses the joke.
    private val gloomy = Regex("\\b(sorry|sounds (really |pretty |so )?(exhausting|stressful|annoying|frustrating|rough|hard|tough|painful)|painful|here (with|for) you|want to vent|i hope you)\\b", RegexOption.IGNORE_CASE)
    // "It would crash your phone" was said about a home screen that shows four lists. Nobody checked that.
    private val scares = Regex("\\b(crash\\w*|overheat\\w*|batter(y|ies)|virus\\w*|hack(ed|ers?|ing)|break your phone|stop working|illegal)\\b", RegexOption.IGNORE_CASE)

    /** What the app says no to, whatever B thinks of it. */
    fun fits(text: String, mood: Mood?) = (mood != Mood.LOW || kind.containsMatchIn(text) && !cold.containsMatchIn(text)) && (mood != Mood.PLAY || !scolds.containsMatchIn(text) && !gloomy.containsMatchIn(text)) && (mood != Mood.IDEA || !scares.containsMatchIn(text)) && !Manners.copied(text, lines) && text.length in (if (mood == Mood.IDEA) 40..420 else 8..320) && Manners.broken(text) == null && !Manners.sticks(text) && !inside.containsMatchIn(text)
    private val inside = Regex("\\b(saved facts|looked up just now|as an ai|language model|hard.?cod\\w*|databases?|backend|api|qwen|alibaba|those rules|my instructions)\\b", RegexOption.IGNORE_CASE)

    private const val GUARD = """You guard the messages of Sema, an assistant on the user's phone that builds small apps with the user. Sema answers from memory, and that can be wrong. You read the message and Sema's answer, and decide if the app has to check the answer before the user sees it.

The app can look things up in four places:
- its own records: the user's projects, plans, steps and builds, what waits for the user, what was checked, and how the app works
- its notes: what the user said before, saved or decided, and the user's own life
- coding docs and GitHub
- the web: anything recent, live, local or little known

LOOK UP when a right answer depends on something in one of those places, or when the answer claims something about the user's projects, plans, builds, life, or anything recent, even if the user didn't ask about that.
GO AHEAD when there is nothing to look up: small talk, jokes, comfort, opinions, ideas, names, a request that is too vague, and general knowledge that never changes."""

    /** For B, after reading A's answer. */
    fun needsALook(said: Msg, world: World, answer: String): String {
        val chat = world.chat.filter { it.id < said.id && it.text.isNotBlank() }.takeLast(4).joinToString("") { (if (it.mine) "User: " else "Sema: ") + Prompts.plain(it.text, 300) + "\n" }
        return Prompts.turn("system", GUARD) + Prompts.turn("user", "The chat:\n${chat}User: ${Prompts.plain(said.text, 800)}\n\nSema's answer, not sent yet:\n\"${Prompts.plain(answer, 600)}\"\n\nWhat should happen?\nA. LOOK UP\nB. GO AHEAD\nAnswer with one letter.") + Prompts.ANSWER
    }
    const val LOOK = .5f

    /** A writes two, and B picks the one that fits, or none. A small model writes one good line and one odd one, and choosing is easier than writing. */
    fun pick(said: Msg, two: List<String>, mood: Mood?): String {
        val (what, bad) = when (mood) {
            Mood.LOW -> "Which reply would a kind friend send?" to "it isn't kind, gives advice or misses what is hard"
            Mood.PLAY -> "Which reply would a warm, funny friend send?" to "it scolds, misses what the user said or makes no sense"
            else -> "Which reply is right and helps the most?" to "it is wrong, doesn't answer or makes no sense"
        }
        val last = 'A' + two.size
        return Prompts.turn("user", "Someone texts: \"${Prompts.plain(said.text, 600)}\"\n\n$what\n" + two.withIndex().joinToString("\n") { (i, t) -> "${'A' + i}. ${Prompts.plain(t, 420)}" } + "\n$last. ${if (two.size == 1) "Not this one" else "None of them"}: $bad\n\nAnswer with one letter.") + Prompts.ANSWER
    }
}
