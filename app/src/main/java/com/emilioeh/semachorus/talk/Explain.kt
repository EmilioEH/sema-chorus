package com.emilioeh.semachorus.talk

import com.emilioeh.semachorus.*

/**
 * "Walk me through the technical needs of building an app that picks my clothes." On December 30, 2026, Sema said that
 * this was a huge ask, and explained nothing. Somebody who asks for an explanation gets one, right away. It is no order
 * to build something either.
 */
object Explain {
    private val asked = Regex("\\b((walk|talk|take|run|guide) (me|us) through|(step me|go) through (how|what|the|it|that|this)|explain|break (it|this|that|the \\w+|[\\w ]{3,40}) down|break down (how|what|the|it|this|that)|teach me|help me understand|give me (an?|the) (\\w+ )?(overview|rundown|breakdown|explanation)|what('s| is) involved|what goes into|" +
        "what (would|does|do|will|might) (it|that|this|we|i|you|one|someone|an? [\\w ]{2,40}?) (really |actually )?(take|need|require|involve)( to| for|\\b)|what (are|would be) the (\\w+ )?(steps|parts|pieces|requirements|needs|building blocks|ingredients)|how (would|could|do|does|can) (you|we|i|one|someone|people) (go about|even (start|build|make)|(build|make|code|create) (an?|the|this|that|something))|" +
        "how (does|do|would|could|will) (it|that|this|they|an? [\\w -]{2,40}?|the [\\w -]{2,40}?|apps?) (actually |really )?work)\\b", RegexOption.IGNORE_CASE)
    // "Explain what you did" is about Sema's own work, and "can you make it explain itself" is a change.
    private val own = Regex("\\b(what (you|sema) (did|made|changed|built)|your (plan|work|build|answer)|the (plan|build|error|check)|step \\d|(make|have|let) (it|the app|them) explain|explain(s|ed) (it|the)|explain (it )?to (him|her|them|my|people))\\b", RegexOption.IGNORE_CASE)
    fun asks(text: String) = text.trim().replace('’', '\'').let { asked.containsMatchIn(it) && !own.containsMatchIn(it) }

    private val back = Regex("\\b(that|it|this|those|these|them|one|first|last|second|third|part|step|hardest|easiest|trickiest)\\b", RegexOption.IGNORE_CASE)
    /** "What's the hardest part of that?", right after an explanation. It asks about what stands there, and no page knows that. */
    fun goesOn(said: Msg, world: World) = back.containsMatchIn(said.text) && !Lookup.wants(said.text) && world.chat.lastOrNull { it.id < said.id && !it.mine }?.text?.contains("\n• ") == true

    private val making = Regex("\\b(apps?|build(ing)?|code|coding|program(ming)?|develop\\w*|website|software)\\b", RegexOption.IGNORE_CASE)
    /** How something gets made. No page of today's news answers that, even when it's about the weather. */
    fun ofMaking(text: String) = making.containsMatchIn(text)
    /** For this one message. */
    fun told(text: String) = "They want this explained, so explain it now, in this message. First one plain sentence with the big picture. Then the three to five parts that matter, each on its own line that starts with a dash: what it is, in everyday words, and why it's needed. They think in concepts and aren't a programmer: when you need a technical word, say what it means. " +
        "Up to 130 words. Talk about their case, not in general. Don't say that it's a big ask, don't offer to do something else instead, don't start building, and don't use square brackets." +
        if (making.containsMatchIn(text)) " This is about how it would be done by anyone, not about what you can do yourself. End with one short sentence that names the part you'd figure out first, and why." else ""

    const val MOST = 420
    private val dodges = Regex("\\b((huge|big|tall|massive|pretty big) (ask|order|project|undertaking)|whole other (mountain|story|thing|level)|ton of moving (parts|pieces)|too (big|much) (for|to))\\b", RegexOption.IGNORE_CASE)
    /** It says how hard it is and leaves it there. */
    fun dodges(answer: String) = answer.length < 220 || dodges.containsMatchIn(answer) && answer.length < 420
    /** Keeps the lines apart. Everything else is cleaned as always. */
    fun tidy(answer: String): String = answer.replace("**", "").replace(Regex("(?m)^#+ *"), "").lines().map { it.trim() }.filter { it.isNotEmpty() }
        .joinToString("\n") { l -> val m = Regex("^([-*•]|\\d+[.)]) *").find(l); val rest = Manners.tidy(if (m == null) l else l.drop(m.value.length)); if (m == null) rest else "• $rest" }
        .replace(Regex("\n(?=[^•])"), "\n\n")
}
