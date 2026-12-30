package com.emilioeh.semachorus.talk

import com.emilioeh.semachorus.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * What Sema wrote down, and what you said before. The app finds it and quotes it word for word, so a small model can't
 * remember something that never happened. Everything here stays on the phone.
 */
object Recall {
    private val note = Regex("^((ok|hey|sema|please|can you|could you|and|also)[, ]+)*(remember|note|write down|write it down|make a note|take a note|keep in mind|don'?t forget)\\b(?! (when|the time|how|what|who|where|if|me|to|it|this|that)\\b *\\??$)(( that| of this| this| of)?[:,]? +)(.{4,})$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val question = Regex("^(when|the time|how (we|i|you)|what (we|i|you)|who (we|i|you)|our)\\b", RegexOption.IGNORE_CASE)
    /** "Remember that Ana can't eat nuts" is something to write down, in your words. Null for anything else. */
    fun toKeep(text: String): String? {
        val t = text.trim().replace('’', '\'')
        if (t.endsWith("?")) return null
        val what = note.find(t)?.groupValues?.last()?.trim()?.trimEnd('.', '!') ?: return null
        return what.takeUnless { question.containsMatchIn(it) || Prompts.words(it).isEmpty() && it.length < 8 }?.take(400)
    }
    private val chore = Regex("^to\\b", RegexOption.IGNORE_CASE)
    fun kept(what: String) = if (chore.containsMatchIn(what)) "I wrote it down: “$what”. I can't remind you, though, so that part is still yours." else "I wrote it down: “$what”."

    /** For the model, once it is written down. */
    fun told(what: String) = "You just wrote this down for them, word for word: “$what”. Tell them that you did, warmly and in one or two short sentences." + if (chore.containsMatchIn(what)) " You can't remind them, so say that remembering to look is still theirs." else ""
    /** It says what was written down: a word of it is there, and no number that isn't. */
    fun says(answer: String, what: String) = words(answer).any { it in words(what) } && Regex("\\d+").findAll(answer).all { it.value in what }
    const val NONE = "You looked through your notes and this chat, and found nothing about that. Say so, and don't guess."

    private val common = setOf("the", "and", "for", "you", "your", "did", "does", "was", "were", "are", "have", "had", "has", "what", "when", "where", "which", "who", "how", "why", "that", "this", "with", "from", "about", "tell", "told", "say", "said", "mention", "mentioned", "remember", "name", "again", "already", "ever", "can", "could", "would", "know", "think", "thing", "something", "last", "week", "yesterday", "earlier", "before", "ago", "time", "talk", "talked", "talking", "ask", "asked", "not", "but", "just", "like", "get", "got", "one", "some", "any", "our", "his", "her", "their", "its", "she", "they", "him", "them", "there", "will", "want", "called", "were", "been", "being")
    private fun words(s: String) = Regex("[\\p{L}\\d]{3,}").findAll(s.lowercase().replace(Regex("['’]s\\b"), "")).map { it.value.removeSuffix("s") }.filter { it !in common && "${it}s" !in common }.toSet()

    private val yours = Regex("\\b(my|our) (?!app|build|project|plan|job|step|phone)\\w+", RegexOption.IGNORE_CASE)
    /** "When is my wife's birthday?" */
    fun aboutYou(text: String) = yours.containsMatchIn(text)

    data class Hit(val text: String, val at: Long?, val note: Boolean)

    /** The best match in the notes and in everything you ever said here. Null when nothing is close enough to show. */
    fun find(said: Msg, world: World): Hit? {
        val want = words(said.text); if (want.isEmpty()) return null
        val enough = if (want.size <= 2) want.size else (want.size + 1) / 2
        val notes = (world.aboutYou + world.projects.filter { !world.isSample(it.id) }.flatMap { it.notes }.filter { it.who == "You" }).map { Hit(it.text, null, true) }
        val lines = world.chat.filter { it.mine && it.id < said.id && !Prompts.isQuestion(it.text) && "?" !in it.text }.map { Hit(it.text, it.at, false) }
        return (lines + notes).map { it to words(it.text).count { w -> w in want } }.filter { it.second >= enough }.maxWithOrNull(compareBy({ it.second }, { if (it.first.note) 1 else 0 }))?.first
    }

    private val day = DateTimeFormatter.ofPattern("MMMM d", Locale.US)
    fun answer(hit: Hit, zone: ZoneId = ZoneId.systemDefault()): String { val t = Prompts.plain(hit.text, 300)
        return if (hit.note) "I have this in my notes: “$t”." else "This is the closest I found. On ${Instant.ofEpochMilli(hit.at!!).atZone(zone).format(day)} you said: “$t”." }
    const val NOTHING = "I looked through my notes and our chats, and didn't find it. Tell me again, and say “remember”, so I write it down."
}
