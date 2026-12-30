package com.emilioeh.semachorus.talk

import com.emilioeh.semachorus.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * What Sema may say about the work. It is written from the saved world every time, so the model that talks never has to
 * remember anything, and has the true state in front of it.
 */

private val clock = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy, h:mm a", Locale.US)

private fun String.cut(max: Int) = replace('\n', ' ').trim().let { if (it.length <= max) it else it.take(max).substringBeforeLast(' ') + "…" }

/** Everything the talking model gets to know. [projectId] is the project on the screen: the others get one line. */
fun World.facts(projectId: String?, itemId: Int?, now: Long, zone: ZoneId = ZoneId.systemDefault(), realCoding: Boolean = false): String = buildString {
    val hasReal = realCoding || items.any { it.realBuild }
    appendLine("It is ${Instant.ofEpochMilli(now).atZone(zone).format(clock)}.")
    val busy = jobs.firstOrNull { j -> j.phase == Phase.PLANNING && !j.paused || j.steps.any { it.state == StepState.WORKING } }
    appendLine(when {
        trouble.hot -> "All work is paused, because the phone is too hot."
        trouble.lowBattery -> "All work is paused, because the battery is low."
        busy != null -> "Running right now: “${busy.title}” in ${project(busy.projectId)?.name}."
        else -> "No work is running right now."
    })
    val waiting = waitingItems(projectId)
    appendLine(if (waiting.isEmpty()) "Nothing in the Inbox needs the user." else "In the Inbox, waiting for the user (${waiting.size}): " + waiting.take(6).joinToString("; ") { "${it.title.trimEnd('.')} (${project(it.projectId)?.name})" } + ".")
    if (projects.isEmpty()) appendLine("There are no projects yet.")
    else if (hasReal) {
        val realCount = items.count { it.realBuild }
        appendLine("The user has ${projects.size} ${if (projects.size == 1) "project" else "projects"}. Real builds made so far: $realCount.")
    } else {
        appendLine("The user has ${projects.size} ${if (projects.size == 1) "project" else "projects"}. Real, installable apps made so far: none, because this version only makes samples.")
    }
    val near = projects.filter { projectId == null || it.id == projectId }.take(8)
    near.forEach { p -> append(about(p, detail = projectId != null)) }
    val far = projects - near.toSet()
    if (far.isNotEmpty()) appendLine("Other projects: " + far.joinToString("; ") { "${it.name}, ${statusLine(it.id).replaceFirstChar { c -> c.lowercase() }}" } + ".")
    item(itemId)?.let { append(onScreen(it)) }
}.trimEnd()

private fun World.about(p: Project, detail: Boolean) = buildString {
    val latestItem = items.lastOrNull { it.projectId == p.id && it.kind == Kind.BUILD }
    val buildDesc = when {
        p.lastBuild <= 0 -> " No build yet."
        latestItem?.realBuild == true -> " Newest build: ${buildName(p.lastBuild)}, a real build ready to review."
        else -> " Newest build: ${buildName(p.lastBuild)}, a made-up sample that can't be installed."
    }
    appendLine("Project ${p.name}: ${p.about.cut(120)}.$buildDesc")
    val (live, over) = jobsOf(p.id).partition { it.live }
    live.takeLast(if (detail) 5 else 3).forEach { appendLine("- " + state(it)) }
    if (over.isNotEmpty()) appendLine("- Finished: " + over.takeLast(4).joinToString("; ") { it.title + if (it.phase == Phase.DROPPED) " (thrown away)" else " (kept)" } + ".")
    if (live.isEmpty() && over.isEmpty()) appendLine("- No work asked for yet.")
    if (detail && p.notes.isNotEmpty()) appendLine("- Notes: " + p.notes.takeLast(8).joinToString("; ") { it.text.cut(140).trimEnd('.') } + ".")
}

private fun World.state(j: Job): String {
    val item = items.lastOrNull { it.jobId == j.id && it.open }
    val at = j.steps.indexOfFirst { it.state != StepState.DONE && it.state != StepState.SKIPPED }
    val done = j.steps.filter { it.state == StepState.DONE }
    val steps = if (j.steps.isEmpty() || j.phase == Phase.PLAN_READY) "" else buildString {
        append(" ${done.size} of ${j.steps.size} steps are done")
        if (done.isNotEmpty()) append(" (" + done.joinToString(", ") { it.title.replaceFirstChar { c -> c.lowercase() } } + ")")
        append(".")
        if (at >= 0) {
            val step = j.steps[at]
            append(when (step.state) {
                StepState.WORKING -> " Working on step ${at + 1} now: ${step.title}."
                StepState.WAITING -> " Step ${at + 1}, “${step.title}”, waits for the user's answer."
                StepState.STUCK -> " Step ${at + 1}, “${step.title}”, is stuck."
                else -> " Next is step ${at + 1}: ${step.title}."
            })
        }
    }
    val now = when (j.phase) {
        Phase.ASKING -> " Waits for the user's answer to a question before the plan gets written."
        Phase.PLANNING -> if (j.paused) " Paused before the plan was written." else " The plan is being written."
        Phase.PLAN_READY -> " The plan has ${j.steps.size} steps and waits for the user to read it. Nothing is built yet."
        Phase.WORKING -> (if (j.paused) " Paused." else "") + if (item != null) ask(item) else ""
        Phase.REVIEW -> if (item == null) "" else {
            val kindText = if (item.realBuild) "a real build" else "a made-up sample"
            " Build ${buildName(item.build)}, $kindText, waits in the Inbox for the user to try. What the check found: ${found(item)}."
        }
        Phase.DONE, Phase.DROPPED -> ""
    }
    return "“${j.title}”." + steps + now
}

private fun found(item: Item) = item.findings.joinToString("; ") { it.text + if (it.problem) " (a problem)" else "" }.ifEmpty { "nothing found" }

private fun ask(item: Item) = " Question for the user: “${item.title}”" + if (item.options.isEmpty()) "." else " Choices: " + item.options.joinToString(" or ") { "${it.label} (${it.detail.trimEnd('.')})" } + "."

private fun World.onScreen(item: Item) = buildString {
    val name = job(item.jobId)?.title ?: item.title
    append(when (item.kind) {
        Kind.BUILD -> "On the user's screen: build ${buildName(item.build)} of “$name”, ${if (item.realBuild) "a real build" else "a made-up sample"}. What the check found: ${found(item)}."
        Kind.PLAN -> {
            val job = job(item.jobId)
            "On the user's screen: the plan for “$name”. Steps: " + job?.steps.orEmpty().mapIndexed { i, s -> "${i + 1}. ${s.title}" }.joinToString(" ") +
                job?.plan?.let { ". The user gets: ${it.youGet.joinToString("; ")}. Left out for now: ${it.notNow.joinToString("; ")}. Watch for: ${it.watchFor}" }.orEmpty()
        }
        Kind.QUESTION, Kind.PICK, Kind.STUCK -> "On the user's screen: “${item.title}” ${if (item.kind == Kind.STUCK) "Nothing is lost, everything from before this step is safe. " else ""}${item.body}" + if (item.options.isEmpty()) "" else " Choices: " + item.options.joinToString("; ") { "${it.label}: ${it.detail.trimEnd('.')}" } + "."
    })
    if (!item.open) append(" This is already decided: ${item.outcome}.")
    appendLine()
}
