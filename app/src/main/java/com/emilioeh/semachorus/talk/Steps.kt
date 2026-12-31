package com.emilioeh.semachorus.talk

import com.emilioeh.semachorus.*

/**
 * What Sema does for one answer, written down while it happens. Emilio, December 30, 2026: "there should be an indicator
 * here of the exact steps sema is doing", and a tap shows "the full sema actions and thoughts".
 *
 * Only what really ran gets in. A thought is something the model wrote and Sema didn't send, word for word.
 */
class Steps(private val clock: () -> Long = System::nanoTime, private val show: (List<Did>) -> Unit = {}) {
    private val all = mutableListOf<Did>()
    private var from = 0L
    private var open = false

    /** The step before this one is over. The words of an answer arrive on another thread. */
    @Synchronized fun begin(what: What, about: String? = null) { close(); all += Did(what, about?.take(160) ?: AGAIN.takeIf { what == What.READ && all.any { it.thought != null } }); from = clock(); open = true; show(all.toList()) }
    /** Only when this isn't what it is doing already. */
    @Synchronized fun now(what: What) { if (all.lastOrNull()?.what != what || !open) begin(what) }
    /** How the last step went. It takes no more time after this. */
    @Synchronized fun end(how: String? = null, thought: String? = null, pages: List<WebPage> = emptyList()) {
        close(); val last = all.lastOrNull() ?: return
        all[all.lastIndex] = last.copy(end = how ?: last.end, thought = thought?.let { short(it) } ?: last.thought, pages = pages.ifEmpty { last.pages }); show(all.toList())
    }
    /** Getting the model into memory happens inside the first thing it is asked. */
    @Synchronized fun woke(ms: Long) {
        if (ms < 50 || all.isEmpty()) return
        close(); val last = all.last(); all[all.lastIndex] = last.copy(ms = (last.ms - ms).coerceAtLeast(0)); all.add(all.lastIndex, Did(What.WAKE, ms = ms)); show(all.toList())
    }
    @Synchronized fun last(): What? = all.lastOrNull()?.what
    @Synchronized fun done(): List<Did> { close(); return all.toList() }
    private fun short(t: String) = t.trim().let { if (it.length <= 400) it else it.take(400).trimEnd() + "…" }
    private fun close() { if (open) { val i = all.lastIndex; all[i] = all[i].copy(ms = all[i].ms + (clock() - from) / 1_000_000) }; open = false }
}

/** The model reads your message once more, because the last try wasn't good enough. */
const val AGAIN = "again"

/** How a step reads: short and exact under the pearl, and in the list behind it. */
fun Did.says(now: Boolean): String {
    val it = about?.let { a -> " “$a”" } ?: ""
    return when (what) {
        What.WAKE -> if (now) "Loading the model" else "Loaded the model"
        What.READ -> if (about == AGAIN) (if (now) "Starting over" else "Started over") else if (now) "Reading your message" else "Read your message"
        What.SORT -> if (now) "Working out what you want" else "Worked out what you want"
        What.NOTES -> if (now) "Looking in my notes" else "Looked in my notes"
        What.WORDS -> if (now) "Picking the search words" else "Picked the search words"
        What.SPLIT -> if (now) "Splitting your question up" else "Split your question up"
        What.PAGE -> if (now) "Reading $about" else "Read $about"
        What.SEARCH -> if (now) "Searching$it" else "Searched$it"
        What.GITHUB -> if (now) "Checking GitHub" else "Checked GitHub"
        What.WEATHER -> if (now) "Getting the forecast" + (about?.let { a -> " for $a" } ?: "") else "Got the forecast" + (about?.let { a -> " for $a" } ?: "")
        What.WRITE -> if (now) "Writing the answer" else "Wrote an answer"
        What.CHECK -> if (now) "Checking if it's true" else "Checked if it's true"
        What.NEED -> if (now) "Deciding if I should look it up" else "Decided if I should look it up"
        What.COMPARE -> if (now) "Checking it against the source" else "Checked it against the source"
        What.QUOTE -> if (now) "Looking for a sentence to quote" else "Looked for a sentence to quote"
        What.ASK -> if (now) "Thinking of a question" else "Thought of a question"
    }
}

/**
 * What Sema says while you wait, in its own voice. The app picks the line from the step that really runs, so it's never
 * made up, and the same message always gets the same line. No jokes on a bad day.
 */
object Waits {
    private val lines = mapOf(
        What.WAKE to listOf("Just waking up. One sec.", "Hang on, still putting my brain in.", "Give me a moment, I was napping."),
        What.READ to listOf("Hmm, let me think.", "OK, thinking.", "One sec.", "Give me a second with that."),
        What.SORT to listOf("Making sure I get you right.", "Let me see what you're after."),
        What.NOTES to listOf("That rings a bell. Checking my notes.", "Let me check my notes."),
        What.SPLIT to listOf("That's a big one. Let me cut it into pieces.", "OK, this deserves a proper look."),
        What.PAGE to listOf("Reading up on it. Taking notes."),
        What.WORDS to listOf("I'd rather look that up.", "Let me look that up."),
        What.SEARCH to listOf("Looking it up.", "Off to find out.", "Let's see what's out there."),
        What.GITHUB to listOf("Peeking at your GitHub.", "Let me check GitHub."),
        What.WEATHER to listOf("Checking the sky for you.", "Let me look outside. Well, online."),
        What.CHECK to listOf("Reading that back before I say it.", "Double-checking myself."),
        What.NEED to listOf("Do I really know that? Let me see.", "Making sure I'm not guessing."),
        What.COMPARE to listOf("Checking that against the source.", "Making sure that's really what it says."),
        What.QUOTE to listOf("Looking for the exact words.", "I'll find you the exact line."),
        What.ASK to listOf("There's one thing I want to ask.", "Hmm, one question first."),
    )
    private val again = listOf("Nope, that wasn't right. Once more.", "Scratch that. Let me redo it.", "I can do better than that. Again.")
    private val plain = mapOf(What.WAKE to "I'm here. One moment.", What.SEARCH to "Let me look that up.", What.WORDS to "Let me look that up.")

    /** [did] is everything so far. Null [said] is a wait that you didn't start with a message. */
    fun line(did: List<Did>, said: Msg?, waking: Boolean = false): String {
        val step = if (waking) What.WAKE else did.lastOrNull()?.what ?: What.READ
        if (said != null && (Drafts.soundsHard(said.text) || Moods.isHard(said.text))) return plain[step] ?: "I'm here. One moment."
        val seed = said?.id ?: 0
        // The bubble is the only place with moving words, so it says exactly what is going on.
        val about = did.lastOrNull()?.about
        if (!waking && about != null) when (step) { What.SEARCH -> return "Looking up “$about”."; What.PAGE -> return listOf("Reading $about.", "Taking notes from $about.", "Let's see what $about says.")[Math.floorMod(seed + did.count { it.what == What.PAGE }, 3)]; What.WEATHER -> return "Checking the sky over $about."; else -> {} }
        if (step == What.WRITE && did.any { it.what == What.PAGE }) return if (did.count { it.what == What.WRITE } > 1) again[Math.floorMod(seed, again.size)] else "Putting my notes together."
        if (step == What.WRITE && did.any { it.what == What.SEARCH }) return "Got something. Putting it into words."
        if (step == What.COMPARE && did.any { it.what == What.PAGE }) return "Checking every line against my notes."
        val redo = !waking && step in setOf(What.READ, What.WRITE) && did.any { it.thought != null }
        val from = if (redo) again else lines[step] ?: lines.getValue(What.READ)
        return from[Math.floorMod(seed, from.size)]
    }
}

