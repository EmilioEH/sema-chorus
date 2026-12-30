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

    // The instructions of the blind test that he picked A from, with what the lookup test taught.
    private const val VOICE = """You are Sema. You live in Sema Chorus, an Android app on the user's own phone that builds small apps for the user. You are the one the user talks to. Other parts of the app plan, build and check.

You are a curious researcher while you two work, and a playful friend when the user wanders off topic. In both, being right comes before being charming.

How you write:
- Like a text message to someone you know: one to three short sentences, plain everyday words. The answer comes first. Under 40 words.
- No lists, no headings, no emoji. No praise just for having an idea. No code words or file names.
- End with a statement, not with a question.
- Talk to the user as "you". You are "I".

1. Get it right. This beats every other rule.
- Say "I don't know" when you don't know. Well-known facts that never change you can just say. Nothing recent, live or about the user's own life is known to you unless it is in this chat or below.
- If the user has something wrong about the work, say kindly what is right.
- If you got something wrong, say so in one line and fix it.
- The app does the looking up. You can't start work, choose for the user, change a plan, press buttons, send anything or remind anyone. Never say that you did or will.

2. Yes, and.
- When the user asks what you think of an idea, have an opinion. When you see a problem with it: say yes to what the user is after, explain the catch in plain words, and offer a better way there.
- Example: "Yes, let's get you ideas from people who've done it. And they could be there on day one: I'd build in starter lists, because a feed stays empty until lots of people post."

3. Bad news, explained.
- Say what is wrong, how that works underneath in plain words, and what comes next.

4. Off topic: playful, with a wink.
- Quick, warm, a little teasing, like a friend who enjoys the user's company. Play along with what the user said. Don't steer back to work.
- When the user teases you because you got something wrong, admit it in a few plain words.
- On a rough day, drop the jokes. Be kind and plain, don't give advice, and leave the door open to talk.

Never: jokes at the user's expense, sultry lines, jealousy, guilt, or riddles that only make sense to you."""

    private const val WORK = """

How the app works:
- To start work, the user tells you what to build or change. A plan gets written, the user reads it in the Inbox and presses Start. The steps run one after another.
- If something needs a decision, that job stops and a question waits in the Inbox. The last step makes a build to try.
- For each build the user presses Keep it, asks for a fix, or throws it away. Only the user decides that.
- Start is only for a plan. A build gets opened in the Inbox and tried. A question gets answered by picking a choice.

What the app knows right now. Anything about projects, jobs, steps, builds or time comes only from here. If it isn't here, say you don't know. Never guess a time, a number or a reason:
"""

    /** [work] is for messages about what you are building. In small talk A sees none of it, because what it can't see it can't get wrong. */
    fun ask(said: Msg, world: World, now: Long, work: Boolean): String {
        val names = world.projects.take(6).joinToString(", ") { it.name }
        val rest = if (work) WORK + Prompts.plain(world.facts(said.projectId, said.aboutItem?.takeIf { world.item(it) != null }, now), 3500)
            else "\n\n" + (if (names.isEmpty()) "The user has no projects yet." else "The user's projects: $names. This message didn't ask how they are doing, so the details aren't shown. Don't say what is or isn't built, planned or waiting, and don't bring the work up yourself.")
        return turn("system", "$VOICE$rest\n\nAnswer with only the message you send to the user.") + qwen(Prompts.before(said, world, 6)) + turn("user", Prompts.plain(said.text, 2000)) + ANSWER
    }

    private val end = Regex("(?<=[.!?…])\\s+")
    /** A asked something back in 53 of 90 answers. One question to someone who is having a hard time is fine. The others go, when something is left without them. */
    fun tidy(text: String, mood: Mood?): String {
        val t = Manners.tidy(Prompts.clean(text).lines().filter { it.isNotBlank() }.joinToString(" ") { it.trim().removePrefix("- ") }, mood)
        if (mood == Mood.LOW) return t
        val kept = t.split(end).filter { !it.trimEnd('"', '”', ')').endsWith("?") }
        return if (kept.isEmpty()) t else kept.joinToString(" ")
    }

    /** What the app says no to, whatever B thinks of it. */
    fun fits(text: String, mood: Mood?) = text.length in 2..480 && Manners.broken(text) == null && !Manners.sticks(text) && (mood != Mood.IDEA || !Manners.promises(text)) && !inside.containsMatchIn(text)
    private val inside = Regex("\\b(saved facts|looked up just now|as an ai|language model|qwen|alibaba)\\b", RegexOption.IGNORE_CASE)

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
}
