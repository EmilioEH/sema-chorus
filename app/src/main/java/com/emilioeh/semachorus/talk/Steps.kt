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
        What.CHAT -> if (now) "Reading what you wrote" else "Read what you wrote"
        What.CHECK -> if (now) "Checking what I said about myself" else "Checked what I said about myself"
        What.NEED -> if (now) "Deciding if I should look it up" else "Decided if I should look it up"
        What.COMPARE -> if (now) "Checking it against the source" else "Checked it against the source"
        What.QUOTE -> if (now) "Looking for a sentence to quote" else "Looked for a sentence to quote"
        What.ASK -> if (now) "Thinking of a question" else "Thought of a question"
    }
}

/** What the label under the pearl says while you wait. The app picks it from the step that really runs, so it's never made up. */
object Waits {
    /**
     * Two or three words for the small label under the pearl. Emilio on build 149, December 30, 2026: "I want just some text
     * indicator of work under sema pearl." Steps that take a blink share one word, so the label doesn't flicker.
     */
    fun label(did: List<Did>, waking: Boolean = false): String {
        val last = did.lastOrNull(); val read = did.any { it.what == What.PAGE || it.what == What.SEARCH || it.what == What.GITHUB || it.what == What.WEATHER }
        return if (waking) "Waking up" else when (last?.what) {
            What.WAKE -> "Waking up"
            What.NOTES -> "Checking my notes"
            What.SPLIT -> "Breaking it down"
            What.WORDS, What.SEARCH -> "Searching the web"
            What.PAGE -> last.about?.takeIf { it.length <= 24 }?.let { "Reading $it" } ?: "Reading pages"
            What.GITHUB -> "Checking GitHub"
            What.WEATHER -> "Checking the weather"
            What.CHAT -> "Reading back"
            What.CHECK, What.COMPARE, What.QUOTE -> "Double-checking"
            What.WRITE -> if (read) "Writing it up" else "Thinking"
            else -> if (did.any { it.thought != null }) "Trying again" else "Thinking"
        }
    }
}
