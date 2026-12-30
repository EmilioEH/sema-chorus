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
    /**
     * A. The phone has room for one model at a time, so A leaves when B has to check something. Keeping both loaded fit
     * on the Fold with 0.5 GB to spare, and one answer took 150 seconds (December 30, 2026).
     */
    val writer: Talker
}

/** Where the seconds of one answer went. The parts add up to the total. */
class Clock {
    var load = 0L; var write = 0L; var check = 0L; var search = 0L
    /** When the first word was there. */
    var first = 0L
    var byA = false
    /** Told how many thousandths of a second it took to get a model into memory. */
    var woke: (Long) -> Unit = {}
    var calls = 0; var checks = 0
    val began = System.nanoTime()

    suspend fun <T> time(who: Talker, writing: Boolean, work: suspend (Talker) -> T): T {
        val loaded = who.loading; val from = System.nanoTime(); calls++; if (!writing) checks++
        try { return work(who) } finally {
            val l = who.loading - loaded; val rest = (System.nanoTime() - from - l).coerceAtLeast(0)
            load += l; woke(l / 1_000_000); if (writing) write += rest else check += rest
        }
    }

    fun says(looked: Boolean = false): String {
        fun s(n: Long) = "%.1f".format(java.util.Locale.US, n / 1e9)
        if (calls == 0) return "Right away. This one is always the same, so no model was asked."
        val total = System.nanoTime() - began
        val parts = listOf("getting the model ready" to load, "writing" to write, "checking" to check, "searching" to search, "other things" to total - load - write - check - search).filter { it.second > 50_000_000 }
        return "${s(total)} seconds" + (if (parts.size < 2) "" else ": " + parts.joinToString(", ") { "${s(it.second)} ${it.first}" }) + (if (first > 0) ". First word after ${s(first)}" else "") +
            ". " + (if (looked) "Written from what the pages say." else if (byA) "A wrote it" + (if (checks > 0) ", B checked it." else ". Nothing in it to check.") else "B wrote it.")
    }
}

object Drafts {
    /** The same words, marked the way Qwen wants them. Your text can't fake a mark: see [Prompts.plain]. */
    fun qwen(gemma: String) = gemma.replace("<|turn>model\n", "<|im_start|>assistant\n").replace("<|turn>", "<|im_start|>").replace("<turn|>", "<|im_end|>")

    // Then nothing under the answer pulls you back to the work.
    private val troubled = Regex("\\b(sick|ill|in pain|surgery|hurt|injured|dying|messed (it |everything )?up|screwed (it |everything )?up|ruined|embarrass(ed|ing)|scared|worried|stressed|overwhelmed|exhausted|heartbroken|miss (him|her|them|my)|had a fight|big fight|fighting with|hate my (job|life)|can'?t (cope|focus|take (it|this))|feel(ing)? (sad|down|bad|lost|alone|empty|like (a failure|crap|shit))|not (doing|feeling) (great|good|well|ok))\\b", RegexOption.IGNORE_CASE)
    fun soundsHard(text: String) = Moods.isLow(text) || troubled.containsMatchIn(text.replace('’', '\''))

    private const val GUARD = """You guard the messages of Sema, an assistant on the user's phone that builds small apps with the user. Sema answers from memory, and that can be wrong. You read the message and Sema's answer, and decide if the app has to check the answer before the user sees it.

The app can look things up in four places:
- its own records: the user's projects, plans, steps and builds, what waits for the user, what was checked, and how the app works
- its notes: what the user said before, saved or decided, and the user's own life
- coding docs and GitHub
- the web: anything recent, live, local or little known

LOOK UP when a right answer depends on something in one of those places, or when the answer claims something about the user's projects, plans, builds, life, or anything recent, even if the user didn't ask about that.
GO AHEAD when there is nothing to look up: small talk, jokes, comfort, opinions, ideas, names, a request that is too vague, and general knowledge that never changes."""

    /** Asked from outside the conversation, about an answer that nobody has seen checked yet. B missed none of 125 in the voice test. */
    fun needsALook(said: Msg, world: World, answer: String): String {
        val chat = world.chat.filter { it.id < said.id && it.text.isNotBlank() }.takeLast(4).joinToString("") { (if (it.mine) "User: " else "Sema: ") + Prompts.plain(it.text, 300) + "\n" }
        return Prompts.turn("system", GUARD) + Prompts.turn("user", "The chat:\n${chat}User: ${Prompts.plain(said.text, 800)}\n\nSema's answer, not sent yet:\n\"${Prompts.plain(answer, 600)}\"\n\nWhat should happen?\nA. LOOK UP\nB. GO AHEAD\nAnswer with one letter.") + Prompts.ANSWER
    }
    const val LOOK = .5f
}
