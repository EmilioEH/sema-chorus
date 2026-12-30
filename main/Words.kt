package com.emilioeh.semachorus

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The four status colors, most serious first. Nothing else in the app uses them. */
enum class Signal { PROBLEM, DECIDE, WORKING, READY, NONE }

fun buildName(n: Int) = "0.$n"

fun World.project(id: String?) = projects.firstOrNull { it.id == id }
fun World.job(id: Int?) = jobs.firstOrNull { it.id == id }
fun World.item(id: Int?) = items.firstOrNull { it.id == id }
fun World.waitingItems(projectId: String? = null) =
    items.filter { it.open && (projectId == null || it.projectId == projectId) }.sortedWith(compareBy({ it.signal.ordinal }, { it.id }))
fun World.doneItems(projectId: String? = null) =
    items.filter { !it.open && (projectId == null || it.projectId == projectId) }.sortedByDescending { it.at }
fun World.jobsOf(projectId: String) = jobs.filter { it.projectId == projectId }

val Job.live get() = phase != Phase.DONE && phase != Phase.DROPPED
val Job.working get() = phase == Phase.PLANNING || (phase == Phase.WORKING && steps.none { it.state == StepState.WAITING || it.state == StepState.STUCK })
fun Job.whoDoes(step: Step) = if (team) step.who.label else "Sema"

/** The job a project page is about: the one being worked on, then the newest one waiting for you, then the last one. */
fun World.mainJob(projectId: String): Job? {
    val all = jobsOf(projectId)
    return all.firstOrNull { j -> j.steps.any { it.state == StepState.WORKING } }
        ?: all.firstOrNull { it.live && it.working }
        ?: all.filter { it.live }.maxByOrNull { j -> items.filter { it.jobId == j.id && it.open }.maxOfOrNull { it.at } ?: 0 }
        ?: all.lastOrNull { it.phase == Phase.DONE }
}

/** The dot shows the most serious thing, so a build with a problem is never green. */
val Item.signal get() = when {
    !open -> Signal.READY
    kind == Kind.STUCK || findings.any { it.problem } -> Signal.PROBLEM
    kind == Kind.QUESTION || kind == Kind.PICK -> Signal.DECIDE
    else -> Signal.READY
}

val Item.button get() = when (kind) {
    Kind.BUILD -> if (tried) "Decide" else "Try it"
    Kind.QUESTION -> "Answer"
    Kind.PICK -> "Compare"
    Kind.PLAN -> "Read"
    Kind.STUCK -> "Help"
}

val Finding.signal get() = when { problem -> Signal.PROBLEM; good -> Signal.READY; else -> Signal.DECIDE }

/** What a finished row is called. "Ready to try" is no longer true once you tried it. */
fun World.doneTitle(item: Item) = when (item.kind) {
    Kind.BUILD -> "${job(item.jobId)?.title}, build ${buildName(item.build)}"
    Kind.PLAN -> "Plan for “${job(item.jobId)?.title}”"
    else -> item.title
}

fun World.signalOf(step: Step, job: Job): Signal = when (step.state) {
    StepState.STUCK -> Signal.PROBLEM
    StepState.WAITING -> Signal.DECIDE
    StepState.WORKING -> Signal.WORKING
    StepState.DONE ->
        if (step == job.steps.last() && job.phase == Phase.REVIEW && waitingItems(job.projectId).any { it.jobId == job.id && it.signal == Signal.PROBLEM }) Signal.PROBLEM
        else Signal.READY
    else -> Signal.NONE
}

/** One piece of the ring for each step. */
fun World.ring(projectId: String): List<Signal> {
    val job = mainJob(projectId) ?: return List(4) { Signal.NONE }
    if (job.steps.isEmpty()) return listOf(if (job.phase == Phase.PLANNING) Signal.WORKING else Signal.DECIDE) + List(3) { Signal.NONE }
    return job.steps.map { signalOf(it, job) }
}

fun World.statusLine(projectId: String): String {
    val job = mainJob(projectId) ?: return "Nothing running"
    val open = waitingItems(projectId)
    val now = job.steps.indexOfFirst { it.state == StepState.WORKING }
    return when {
        job.live && job.waitsFor == Missing.CODER -> "Waiting for the coding model"
        job.live && job.waitsFor == Missing.GITHUB -> "Waiting for GitHub"
        job.phase == Phase.PLANNING -> if (job.paused) "Paused" else if (waitsBehind(job) != null) "Waiting for your decision" else "Writing the plan"
        job.phase == Phase.ASKING -> "Waiting for your answer"
        trouble.stops && job.working -> if (trouble.hot) "Paused, phone is too hot" else "Paused, battery is low"
        job.paused && job.phase == Phase.WORKING -> "Paused on step ${firstUnfinished(job)} of ${job.steps.size}"
        now >= 0 -> "Step ${now + 1} of ${job.steps.size}"
        open.any { it.kind == Kind.STUCK } -> "Stuck, needs your help"
        open.any { it.kind == Kind.BUILD } -> "Build ${buildName(open.first { it.kind == Kind.BUILD }.build)} is ready"
        open.any { it.kind == Kind.PLAN } -> "Plan is ready to read"
        open.isNotEmpty() -> if (open.size == 1) "1 question for you" else "${open.size} questions for you"
        job.phase == Phase.WORKING -> if (othersTurn(job)) "Next in line" else "Step ${firstUnfinished(job)} of ${job.steps.size}"
        job.phase == Phase.DONE -> "All done"
        else -> "Nothing running"
    }
}

/** Why this job can't go on, and what moves it. Null when it only has to wait its turn. */
fun World.stopped(job: Job): String? = when {
    !job.live -> null
    job.waitsFor == Missing.CODER -> "It waits for the model that writes the code. Download it in Settings, under “Writes the code”, and I'll go on by myself."
    job.waitsFor == Missing.GITHUB -> "It waits for GitHub. Connect it in Settings, and I'll go on by myself."
    else -> waitsBehind(job)?.let { "It waits for your decision about “${it.title}”, because both change the same app." }
}

/** Another job has the model right now. */
fun World.othersTurn(job: Job) = jobs.any { j -> j.id != job.id && (j.phase == Phase.PLANNING || j.steps.any { it.state == StepState.WORKING }) }

private fun firstUnfinished(job: Job) = job.steps.indexOfFirst { it.state != StepState.DONE && it.state != StepState.SKIPPED } + 1

/** A truthful report, made only from what is saved. The model that talks may reword it, never add to it. */
fun World.report(projectId: String?): String {
    val busy = jobs.filter { j -> j.steps.any { it.state == StepState.WORKING } || j.phase == Phase.PLANNING || (j.phase == Phase.WORKING && j.working) }
        .filter { (projectId == null || it.projectId == projectId) && !it.paused && waitsBehind(it) == null }
    val stopped = jobs.filter { (projectId == null || it.projectId == projectId) && stopped(it) != null }
    val open = waitingItems(projectId)
    val parts = buildList {
        busy.firstOrNull()?.let { j ->
            val step = j.steps.firstOrNull { it.state != StepState.DONE && it.state != StepState.SKIPPED }
            val done = j.steps.count { it.state == StepState.DONE }
            add(if (step == null) "I'm writing the plan for ${j.title}." else "${j.title}: $done of ${j.steps.size} steps are done. Next is “${step.title}”.")
        }
        if (busy.isEmpty()) add("Nothing is running right now.")
        stopped.firstOrNull()?.let { add("${it.title}: ${stopped(it)!!.replaceFirstChar { c -> c.lowercase() }}") }
        jobs.firstOrNull { (projectId == null || it.projectId == projectId) && it.live && it.paused && it.waitsFor == null }?.let { add("${it.title} is paused. Say “continue” and I'll go on.") }
        if (open.isNotEmpty()) add(
            if (open.size == 1) "One thing needs you: ${open[0].title}" + if (open[0].title.last() in "?.") "" else "."
            else "${open.size} things need you: " + open.take(3).joinToString(", ") { "“${it.title}”" } + if (open.size > 3) " and ${open.size - 3} more." else "."
        )
    }
    return parts.joinToString(" ")
}

private val clock: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
private val day: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM d", Locale.US)

fun dayWord(at: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val d = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    val today: LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return when (d) { today -> "Today"; today.minusDays(1) -> "Yesterday"; else -> d.format(day) }
}

fun ago(at: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val minutes = (now - at) / 60_000
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "$minutes min ago"
        dayWord(at, now, zone) == "Today" -> Instant.ofEpochMilli(at).atZone(zone).format(clock)
        dayWord(at, now, zone) == "Yesterday" -> "yesterday"
        else -> dayWord(at, now, zone)
    }
}

/** Turns "can you add a dark mode to the habit app please" into "Add a dark mode". */
fun shortTitle(said: String, projectName: String? = null, max: Int = 34): String {
    var t = said.trim().trimEnd('.', '!', '?')
    t = t.replace(Regex("^((ok|okay|so|well|um|yo|alright|then|now)[, ]+)+", RegexOption.IGNORE_CASE), "").replace(Regex(",? +then$", RegexOption.IGNORE_CASE), "")
    t = t.replace(Regex("^(hey |hi )?(sema[, ]+)?((can|could|would) you |please |i want (you )?to |i'd like (you )?to |i want |let's )+", RegexOption.IGNORE_CASE), "")
    if (projectName != null) t = t.replace(Regex(",? *\\b(to|in|for|on) (the |my )?${Regex.escape(projectName)}\\b", RegexOption.IGNORE_CASE), "")
    t = t.replace(Regex(",? *please$", RegexOption.IGNORE_CASE), "").trim().lineSequence().first()
    if (t.length > max) t = t.take(max).substringBeforeLast(' ')
    return t.ifBlank { "New job" }.replaceFirstChar { it.uppercase() }
}
