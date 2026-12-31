package com.emilioeh.semachorus.talk

import com.emilioeh.semachorus.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One chat as a Markdown file, easy to read as plain text too: every message, and under each answer how Sema got there. Emilio, December 31, 2026:
 * "We need a download session feature. I think if someone taps the pearl to see "how I got here" it should be there."
 *
 * It has to be enough to find out later why an answer went wrong. So nothing is left out but keys, and nothing is made nicer.
 */
object Transcript {
    /** [app], [phone] and [models] in words. */
    data class About(val app: String, val phone: String, val models: String)

    private val key = Regex("\\b(gh[a-z]_|github_pat_|sk-|hf_|AIza|xox[a-z]-|AKIA)[A-Za-z0-9_\\-]{8,}")
    private fun at(ms: Long, how: String, zone: ZoneId) = DateTimeFormatter.ofPattern(how, Locale.US).format(Instant.ofEpochMilli(ms).atZone(zone))
    private fun took(ms: Long) = if (ms < 50) "" else " (%.1f s)".format(Locale.US, ms / 1000.0)
    /** Your words and Sema's stay as they are. Only the lines under a list are pushed in, so they stay in it. */
    private fun StringBuilder.lines(text: String, first: String, rest: String = first) = text.trim().lines().forEachIndexed { i, it -> appendLine(((if (i == 0) first else rest) + it).trimEnd()) }
    private fun flat(text: String) = text.trim().replace(Regex("\\s*\\n\\s*"), " ")
    private fun link(p: WebPage) = "[${flat(p.title).ifEmpty { p.address }.replace("[", "(").replace("]", ")")}](${p.address.replace(" ", "%20").replace("(", "%28").replace(")", "%29")})"

    /** "Sema chat, Dec 31, 2.05 AM.md". A colon isn't allowed in every folder. */
    fun file(now: Long, zone: ZoneId = ZoneId.systemDefault()) = "Sema chat, ${at(now, "MMM d, h.mm a", zone)}.md"

    fun of(world: World, chat: List<Msg>, about: About, now: Long, zone: ZoneId = ZoneId.systemDefault(), clean: (String) -> String = { it }): String = key.replace(clean(buildString {
        appendLine("# A chat with Sema"); appendLine()
        for ((what, it) in listOf("Saved" to at(now, "MMMM d, yyyy, h:mm a", zone), "App" to about.app, "Phone" to about.phone, "Model" to about.models,
            "Looking things up online" to when (world.settings.online) { true -> "allowed"; false -> "off"; null -> "not asked yet" }, "Messages" to "${chat.size}")) appendLine("- $what: $it")
        var day = ""
        chat.forEach { m ->
            val today = at(m.at, "EEEE, MMMM d", zone); if (today != day) { day = today; appendLine(); appendLine("## $today") }
            appendLine(); appendLine("### ${if (m.mine) "You" else "Sema"}, ${at(m.at, "h:mm:ss a", zone)}" + (m.projectId?.let { world.project(it) }?.let { " (${it.name})" } ?: "")); appendLine()
            m.quotes?.let { q -> chat.firstOrNull { it.id == q } }?.let { appendLine("> About: ${flat(it.text).take(120)}"); appendLine() }
            // Markdown runs lines together. Two spaces at the end keep them apart, and nobody sees them.
            m.text.trim().lines().let { l -> l.forEachIndexed { i, it -> appendLine(it.trimEnd() + if (it.isNotBlank() && l.getOrNull(i + 1)?.isNotBlank() == true) "  " else "") } }
            if (m.waiting) { appendLine(); appendLine("(not answered yet)") }
            if (m.tries > 0) { appendLine(); appendLine("(asked for another try ${if (m.tries == 1) "once" else "${m.tries} times"}" + (m.again?.let { ". Sema had said: “${flat(it)}”" } ?: "") + ")") }
            if (m.chips.isNotEmpty()) { appendLine(); appendLine("Buttons: ${m.chips.joinToString(", ") { "“$it”" }}") }
            if (!m.mine) how(m, world)
        }
        jobs(world, chat, zone)
    }.trimEnd() + "\n")) { it.groupValues[1] + "…left out" }

    private fun StringBuilder.how(m: Msg, world: World) {
        val study = world.studies.firstOrNull { it.id == m.study }; val more = m.pages.filter { p -> m.did.none { d -> d.pages.any { it.address == p.address } } }; val words = m.searched?.takeIf { s -> m.did.none { it.about == s } }
        val head = listOfNotNull(m.took, m.from?.let { "Came from: $it" }, m.good?.let { "Your thumb: ${if (it) "up" else "down"}" + (m.off?.let { o -> ". $o" } ?: "") })
        if (head.isEmpty() && m.did.isEmpty() && words == null && more.isEmpty() && study == null) return
        appendLine(); appendLine("#### How I got there"); appendLine()
        head.forEach { appendLine("- $it") }
        words?.let { appendLine("- Words that left the phone: “$it”") }; more.forEach { appendLine("- Page: ${link(it)}") }
        if (m.did.isNotEmpty() && (head.isNotEmpty() || words != null || more.isNotEmpty())) appendLine()
        m.did.forEachIndexed { i, d ->
            appendLine("${i + 1}. ${d.says(false)}${took(d.ms)}")
            d.end?.let { lines(it, "   - ", "     ") }
            d.pages.forEach { appendLine("   - Page: ${link(it)}") }
            d.thought?.let { appendLine("   - What I almost said:"); appendLine(); lines(it, "     > ") }
        }
        if (study != null) {
            appendLine(); appendLine("#### My notes on “${flat(study.question)}”"); appendLine()
            study.points.filter { it.text.isNotBlank() }.forEach { appendLine("- ${flat(it.text)} ${link(it.page)}") }
            study.missing.forEach { appendLine("- Nothing solid found on: ${flat(it)}") }
            study.rules.forEach { appendLine("- What I took from it for apps: ${flat(it)}") }
        }
    }

    /** What Sema built in this chat, with every step. A fault in an app starts here. */
    private fun StringBuilder.jobs(world: World, chat: List<Msg>, zone: ZoneId) {
        val projects = chat.mapNotNull { it.projectId }.toSet(); val jobs = world.jobs.filter { it.projectId in projects }; if (jobs.isEmpty()) return
        appendLine(); appendLine("## What I worked on")
        jobs.forEach { j ->
            appendLine(); appendLine("### ${flat(j.title)}" + (world.project(j.projectId)?.takeIf { it.name != flat(j.title) }?.let { " (${it.name})" } ?: "")); appendLine(); appendLine("- You asked: ${flat(j.ask)}")
            j.asked.zip(j.answers).forEach { (q, a) -> appendLine("- I asked: ${flat(q)}"); appendLine("- You said: ${flat(a)}") }
            appendLine("- Now: ${j.phase.name.lowercase().replace('_', ' ')}" + (if (j.paused) ", paused" else "") + (j.waitsFor?.let { ", waits for ${if (it == Missing.CODER) "the coding model" else "GitHub"}" } ?: ""))
            if (j.steps.isNotEmpty()) appendLine()
            j.steps.forEachIndexed { i, s -> appendLine("${i + 1}. ${s.title}: ${s.state.name.lowercase()}"); s.log.forEach { lines(it, "   - ", "     ") } }
            world.items.filter { it.jobId == j.id && it.kind != Kind.PLAN }.sortedBy { it.id }.let { all -> if (all.isNotEmpty()) appendLine()
                all.forEach { t -> appendLine("- ${at(t.at, "h:mm a", zone)}: ${t.title}" + (t.outcome?.let { " ($it)" } ?: "")); listOf(t.broke, t.why, t.next).filter { it.isNotBlank() }.forEach { appendLine("  - ${flat(it)}") }; t.findings.forEach { appendLine("  - ${if (it.problem) "Problem: " else ""}${flat(it.text)}") } } }
        }
    }
}
