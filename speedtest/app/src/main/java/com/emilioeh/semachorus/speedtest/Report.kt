package com.emilioeh.semachorus.speedtest

import kotlin.math.roundToInt

/** Everything that was measured. Pure data, so it can be tested without a phone. */
data class Results(
    val model: String,
    val found: Set<Chip> = emptySet(),
    val readings: List<Reading> = emptyList(),
    val answers: Map<Chip, String> = emptyMap(), // word for word
    val together: List<Together> = emptyList(),
    val problems: Map<String, String> = emptyMap(),
    val memoryMb: Map<Chip, Int> = emptyMap(),
    val heat: List<Double> = emptyList(),
    val batteryStart: Double? = null,
    val batteryEnd: Double? = null,
    val warmest: Int = 0,
) {
    fun read(chip: Chip, size: Int) = readings.firstOrNull { it.chip == chip && it.kind == Step.Kind.READ && it.size == size }?.speed
    fun write(chip: Chip, depth: Int) = readings.firstOrNull { it.chip == chip && it.kind == Step.Kind.WRITE && it.size == depth }?.speed
}

private fun time(seconds: Double) = when {
    seconds < 9.95 -> "%.1f seconds".format(java.util.Locale.US, seconds)
    seconds < 90 -> "${seconds.roundToInt()} seconds"
    else -> "${(seconds / 60).roundToInt()} minutes"
}

private val WARMTH = listOf("cool", "a little warm", "warm", "hot", "very hot", "too hot", "too hot")

/** The answer in plain words, most important line first. */
fun plainLines(r: Results): List<Pair<String, String>> {
    val lines = mutableListOf<Pair<String, String>>()
    val aiRead = r.read(Chip.AI, LONG_PROMPT)
    lines += "AI chip" to when {
        aiRead != null && r.answers[Chip.AI]?.let(::answerIsRight) == true -> "It works from a normal app, and its answer was right."
        aiRead != null && r.answers[Chip.AI]?.let(::answerIsRight) == false -> "It runs, but its answer was wrong. It can't be trusted yet."
        aiRead != null -> "It runs from a normal app."
        Chip.AI in r.found -> "The app can see it, but the test on it didn't work."
        else -> "This app can't reach it on this phone."
    }
    if (r.answers.isNotEmpty()) lines += "The password question" to
        r.answers.entries.sortedBy { it.key }.joinToString("\n") { (c, a) -> "${c.title}: ${if (answerIsRight(a)) "right" else "wrong"}" }
    val reads = Chip.entries.mapNotNull { c -> r.read(c, LONG_PROMPT)?.let { c to it } }.sortedByDescending { it.second }
    if (reads.isNotEmpty()) lines += "Reading 400 lines of code" to
        reads.joinToString("\n") { (c, s) -> "${c.title}: ${time(LONG_PROMPT / s)}" }
    val writes = Chip.entries.mapNotNull { c -> (r.write(c, LONG_PROMPT) ?: r.write(c, 0))?.let { c to it } }.sortedByDescending { it.second }
    if (writes.isNotEmpty()) lines += "Writing 100 lines of code" to
        writes.joinToString("\n") { (c, s) -> "${c.title}: ${time(1000 / s)}" }
    val one = r.together.firstOrNull { it.agents == 1 }
    val most = r.together.maxByOrNull { it.agents }
    if (one != null && most != null && most.agents > 1) {
        val gain = most.total / one.total
        lines += "${most.agents} agents at once" to when {
            gain >= 1.2 -> "Together they write ${"%.1f".format(java.util.Locale.US, gain)} times as much as one agent."
            gain > 0.9 -> "No gain. They write as much together as one agent alone."
            else -> "Slower. Together they write less than one agent alone, so taking turns is better."
        }
    }
    val memory = r.memoryMb.entries.sortedBy { it.key }
    if (memory.isNotEmpty()) lines += "Memory used" to memory.joinToString("\n") { "${it.key.title}: ${"%.1f".format(java.util.Locale.US, it.value / 1024.0)} GB" }
    if (r.heat.size >= 4) {
        val quarter = r.heat.size / 4
        val slow = (1 - r.heat.takeLast(quarter).average() / r.heat.take(quarter).average()) * 100
        lines += "Steady work" to if (slow < 5) "It kept its speed." else "It got ${slow.roundToInt()}% slower by the end."
    }
    val rise = if (r.batteryStart != null && r.batteryEnd != null) ", and the battery went from %.0f to %.0f °C".format(java.util.Locale.US, r.batteryStart, r.batteryEnd) else ""
    lines += "Heat" to "At its warmest the phone was ${WARMTH.getOrElse(r.warmest) { "too hot" }}$rise."
    return lines
}

/** What gets shared: the plain words, then every number. */
fun shareText(r: Results, phone: String, build: String): String = buildString {
    appendLine("Sema Speed Test")
    appendLine("$phone, ${r.model}, engine $build")
    appendLine()
    for ((title, text) in plainLines(r)) appendLine("$title: ${text.replace("\n", "; ")}")
    appendLine()
    appendLine("Numbers (tokens per second)")
    for (x in r.readings) appendLine("${x.chip} ${x.kind} ${x.size}: ${"%.1f".format(java.util.Locale.US, x.speed)}")
    for (t in r.together) appendLine("AI TOGETHER ${t.agents}: ${"%.1f".format(java.util.Locale.US, t.total)}")
    if (r.heat.isNotEmpty()) appendLine("HEAT: ${r.heat.joinToString(" ") { "%.0f".format(java.util.Locale.US, it) }}")
    for ((chip, answer) in r.answers) appendLine("$chip ANSWER: ${answer.take(200).ifEmpty { "(nothing)" }}")
    if (r.problems.isNotEmpty()) {
        appendLine()
        appendLine("What went wrong")
        for ((step, why) in r.problems) appendLine("$step: $why")
    }
}

/** The headline and what to do next, once a test has ended by itself. */
fun ending(r: Results, leftTheApp: Boolean): Pair<String, String> {
    val send = "Tap Copy the results, then paste them into your Sema chat."
    val missing = r.problems.size
    val left = if (leftTheApp) " You left the app during the test, so the speeds may look slower than they are." else ""
    return when {
        r.readings.isEmpty() && r.answers.isEmpty() ->
            "The test didn't work" to "No chip could run the model. That's a problem in this app, not something you did. $send"
        missing > 0 -> "Finished, but ${if (missing == 1) "1 part" else "$missing parts"} didn't work" to
            "That's useful to know too, and there's no need to run it again.$left $send"
        else -> "Finished" to "Everything ran.$left $send"
    }
}

const val STOPPED = "You stopped the test, so there are no results. Nothing is broken. You can run it again, and it starts from the beginning."
