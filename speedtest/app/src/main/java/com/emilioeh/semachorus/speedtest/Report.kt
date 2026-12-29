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

// ---------- Step 1: all-in-one model test & pair co-residency test ----------

data class ModelTestResults(
    val model: String,
    val role: Role,
    val totalRamMb: Int,
    val found: Set<Chip> = emptySet(),
    val answers: List<Answer> = emptyList(),
    val readings: List<Reading> = emptyList(),
    val gpuAnswer: String? = null,
    val together: List<Together> = emptyList(),
    val memoryMb: Map<Chip, Int> = emptyMap(),
    val lowestFreeMb: Map<Chip, Int> = emptyMap(),
    val problems: Map<String, String> = emptyMap(),
    val batteryStart: Double? = null,
    val batteryEnd: Double? = null,
    val warmest: Int = 0,
) {
    fun read(chip: Chip, size: Int) = readings.firstOrNull { it.chip == chip && it.kind == Step.Kind.READ && it.size == size }?.speed
    fun write(chip: Chip, depth: Int) = readings.firstOrNull { it.chip == chip && it.kind == Step.Kind.WRITE && it.size == depth }?.speed
}

private fun formatGb(mb: Int) = "%.1f GB".format(java.util.Locale.US, mb / 1024.0)

private fun answerScore(list: List<Answer>): Pair<Int, Int> =
    list.sumOf { a -> a.right.count { it } } to list.sumOf { a -> a.right.size }

private fun matchesCpuCount(mine: List<Answer>, all: List<Answer>): Int = mine.count { a ->
    all.any { it.setting.chip == Chip.PROCESSOR && it.question.id == a.question.id && it.problem == null && a.problem == null && it.text.trim() == a.text.trim() }
}

fun modelTestLines(r: ModelTestResults): List<Pair<String, String>> {
    val lines = mutableListOf<Pair<String, String>>()
    val aiAnswers = r.answers.filter { it.setting.chip == Chip.AI }
    val cpuAnswers = r.answers.filter { it.setting.chip == Chip.PROCESSOR }
    if (aiAnswers.isNotEmpty()) {
        val (right, total) = answerScore(aiAnswers)
        val failed = aiAnswers.count { it.problem != null }
        val same = if (cpuAnswers.isNotEmpty()) " ${matchesCpuCount(aiAnswers, r.answers)} of ${aiAnswers.size} match the processor word for word." else ""
        val failTxt = if (failed > 0) " $failed of ${aiAnswers.size} runs didn't work." else ""
        lines += "AI chip answers" to ((if (right == total) "All $total right." else "$right of $total right.") + failTxt + same)
    } else if (Chip.AI !in r.found) {
        lines += "AI chip" to "This app can't reach it on this phone."
    } else {
        lines += "AI chip answers" to "Didn't finish."
    }
    if (cpuAnswers.isNotEmpty()) {
        val (right, total) = answerScore(cpuAnswers)
        val failed = cpuAnswers.count { it.problem != null }
        val failTxt = if (failed > 0) " $failed of ${cpuAnswers.size} runs didn't work." else ""
        lines += "Processor answers" to ((if (right == total) "All $total right." else "$right of $total right.") + failTxt)
    }
    r.gpuAnswer?.let { lines += "Graphics chip password check" to if (answerIsRight(it)) "Right." else "Wrong." }
    val reads4k = listOfNotNull(
        r.read(Chip.AI, LONG_PROMPT)?.let { "AI chip: ${time(LONG_PROMPT / it)} (${"%.0f".format(java.util.Locale.US, it)} tok/s)" },
        r.read(Chip.GRAPHICS, LONG_PROMPT)?.let { "Graphics chip: ${time(LONG_PROMPT / it)} (${"%.0f".format(java.util.Locale.US, it)} tok/s)" },
    )
    if (reads4k.isNotEmpty()) lines += "Reading 400 lines (4K)" to reads4k.joinToString("\n")
    r.read(Chip.AI, 16384)?.let { lines += "Reading long text (16K, AI chip)" to "${time(16384.0 / it)} (${"%.0f".format(java.util.Locale.US, it)} tok/s)" }
    val writes = listOfNotNull(
        (r.write(Chip.AI, LONG_PROMPT) ?: r.write(Chip.AI, 0))?.let { "AI chip: ${time(1000.0 / it)} (${"%.1f".format(java.util.Locale.US, it)} tok/s)" },
        r.write(Chip.GRAPHICS, 0)?.let { "Graphics chip: ${time(1000.0 / it)} (${"%.1f".format(java.util.Locale.US, it)} tok/s)" },
        r.write(Chip.PROCESSOR, 0)?.let { "Processor: ${time(1000.0 / it)} (${"%.1f".format(java.util.Locale.US, it)} tok/s)" },
    )
    if (writes.isNotEmpty()) lines += "Writing 100 lines" to writes.joinToString("\n")
    val one = r.together.firstOrNull { it.agents == 1 }
    val most = r.together.maxByOrNull { it.agents }
    if (one != null && most != null && most.agents > 1 && one.total > 0) {
        val gain = most.total / one.total
        lines += "${most.agents} agents at once" to when {
            gain >= 1.2 -> "Together they write ${"%.1f".format(java.util.Locale.US, gain)} times as much as one agent."
            gain > 0.9 -> "No gain. They write about the same as one agent alone."
            else -> "Slower. Taking turns is better."
        }
    }
    if (r.memoryMb.isNotEmpty()) {
        val totalStr = if (r.totalRamMb > 0) " (of ${formatGb(r.totalRamMb)})" else ""
        lines += "Memory used" to r.memoryMb.entries.sortedBy { it.key }.joinToString("\n") { (chip, used) ->
            val free = r.lowestFreeMb[chip]?.let { ", lowest free ${formatGb(it)}" } ?: ""
            "${chip.title}: ${formatGb(used)}$free$totalStr"
        }
    }
    val rise = if (r.batteryStart != null && r.batteryEnd != null) ", and the battery went from %.0f to %.0f °C".format(java.util.Locale.US, r.batteryStart, r.batteryEnd) else ""
    lines += "Heat" to "At its warmest the phone was ${WARMTH.getOrElse(r.warmest) { "too hot" }}$rise."
    return lines
}

fun modelTestEnding(r: ModelTestResults, leftTheApp: Boolean): Pair<String, String> {
    val send = "Tap Copy the results, then paste them into your Sema chat."
    val left = if (leftTheApp) " You left the app during the test, so speeds may look slower." else ""
    val aiAnswers = r.answers.filter { it.setting.chip == Chip.AI }
    val (aiRight, aiTotal) = answerScore(aiAnswers)
    return when {
        r.readings.isEmpty() && r.answers.none { it.problem == null } ->
            "The test didn't work" to "No chip could run this model. $send"
        r.problems.isNotEmpty() ->
            "Finished, but ${if (r.problems.size == 1) "1 part" else "${r.problems.size} parts"} didn't work" to
                "That's useful to know too.$left $send"
        aiTotal > 0 && aiRight == aiTotal ->
            "Finished — all $aiTotal right on the AI chip" to "Everything ran.$left $send"
        else ->
            "Finished" to "Check the answers below for details.$left $send"
    }
}

fun modelTestShare(r: ModelTestResults, phone: String, build: String, questionsVersion: Int): String = buildString {
    appendLine("Sema Model Test")
    appendLine("$phone, ${r.model} (${r.role.title}), engine $build, questions $questionsVersion")
    appendLine()
    for ((title, text) in modelTestLines(r)) appendLine("$title: ${text.replace("\n", "; ")}")
    appendLine()
    appendLine("Numbers (tokens per second)")
    for (x in r.readings) appendLine("${x.chip} ${x.kind} ${x.size}: ${"%.1f".format(java.util.Locale.US, x.speed)}")
    for (t in r.together) appendLine("AI TOGETHER ${t.agents}: ${"%.1f".format(java.util.Locale.US, t.total)}")
    r.gpuAnswer?.let { appendLine("GRAPHICS PASSWORD: ${it.trim().take(200).ifEmpty { "(nothing)" }}") }
    if (r.answers.isNotEmpty()) {
        appendLine()
        appendLine("Answers")
        for ((question, mine) in r.answers.groupBy { it.question }) {
            appendLine("Question: ${question.title}")
            for (a in mine) {
                appendLine("[${a.setting.title}, ${a.right.count { it }} of ${a.right.size}, ${"%.1f".format(java.util.Locale.US, a.seconds)} s, reads ${a.read ?: "?"}, writes ${a.write ?: "?"}] " +
                    (a.problem?.let { "FAILED: $it " } ?: "") + a.text.trim().take(700).ifEmpty { "(nothing)" })
            }
        }
    }
    if (r.problems.isNotEmpty()) {
        appendLine()
        appendLine("What went wrong")
        for ((step, why) in r.problems) appendLine("$step: $why")
    }
}

data class PairCase(
    val label: String,
    val talkerChip: Chip,
    val talkerLoaded: Boolean,
    val talkerLoadSeconds: Double? = null,
    val talkerRamMb: Int? = null,
    val talkerSurvived: Boolean = false,
    val combinedRamMb: Int? = null,
    val lowestFreeMb: Int? = null,
    val readings: List<Reading> = emptyList(),
    val passwordAnswer: String? = null,
    val problem: String? = null,
    val embedDims: Int? = null,
    val embedMsBefore: Double? = null,
    val embedMsAfter: Double? = null,
) {
    fun read(size: Int) = readings.firstOrNull { it.kind == Step.Kind.READ && it.size == size }?.speed
    fun write(depth: Int) = readings.firstOrNull { it.kind == Step.Kind.WRITE && it.size == depth }?.speed
}

data class PairResults(
    val coder: String,
    val talker: String,
    val totalRamMb: Int,
    val baselineReadings: List<Reading> = emptyList(),
    val baselineRamMb: Int? = null,
    val baselineFreeMb: Int? = null,
    val cases: List<PairCase> = emptyList(),
    val batteryStart: Double? = null,
    val batteryEnd: Double? = null,
    val warmest: Int = 0,
    val problems: Map<String, String> = emptyMap(),
    val primaryRoleLabel: String = "Coder",
    val secondaryRoleLabel: String = "Talking",
) {
    fun baseRead(size: Int) = baselineReadings.firstOrNull { it.kind == Step.Kind.READ && it.size == size }?.speed
    fun baseWrite(depth: Int) = baselineReadings.firstOrNull { it.kind == Step.Kind.WRITE && it.size == depth }?.speed
}

private fun slowdownText(label: String, base: Double?, paired: Double?): String? {
    if (base == null || paired == null || base <= 0.0) return null
    val pct = ((1.0 - paired / base) * 100.0).roundToInt()
    val word = when {
        pct > 1 -> "$pct% slower"
        pct < -1 -> "${-pct}% faster"
        else -> "same speed"
    }
    return "$label: ${"%.1f".format(java.util.Locale.US, paired)} tok/s ($word vs ${"%.1f".format(java.util.Locale.US, base)} alone)"
}

fun pairLines(r: PairResults): List<Pair<String, String>> {
    val lines = mutableListOf<Pair<String, String>>()
    val baseParts = listOfNotNull(
        r.baseRead(LONG_PROMPT)?.let { "Reads 4K at ${"%.0f".format(java.util.Locale.US, it)} tok/s" },
        (r.baseWrite(LONG_PROMPT) ?: r.baseWrite(0))?.let { "Writes at ${"%.1f".format(java.util.Locale.US, it)} tok/s" },
        r.baselineRamMb?.let { "Uses ${formatGb(it)}" },
        r.baselineFreeMb?.let { "lowest free ${formatGb(it)}" },
    )
    lines += "${r.primaryRoleLabel} alone (${r.coder})" to if (baseParts.isEmpty()) "Didn't run." else baseParts.joinToString(" · ")
    for (c in r.cases) {
        val text = when {
            !c.talkerLoaded -> "${r.secondaryRoleLabel} model did not load: ${c.problem ?: "unknown reason"}."
            !c.talkerSurvived -> "Does NOT fit comfortably — the ${r.secondaryRoleLabel.lowercase()} model was stopped while the ${r.primaryRoleLabel.lowercase()} ran." +
                (c.problem?.let { " ($it)" } ?: "")
            else -> buildList {
                add("Both fit in ${formatGb(r.totalRamMb)}.")
                c.combinedRamMb?.let { add("Combined peak: ${formatGb(it)}" + (c.lowestFreeMb?.let { f -> " (lowest free ${formatGb(f)})" } ?: "") + ".") }
                slowdownText("Reading 4K", r.baseRead(LONG_PROMPT), c.read(LONG_PROMPT))?.let(::add)
                slowdownText("Writing 4K", r.baseWrite(LONG_PROMPT), c.write(LONG_PROMPT))?.let(::add)
                c.passwordAnswer?.let { add("Password check: ${if (answerIsRight(it)) "right" else "wrong"}.") }
                if (c.embedDims != null) {
                    val beforeS = c.embedMsBefore?.let { "${it.roundToInt()} ms before" } ?: "missing before"
                    val afterS = c.embedMsAfter?.let { "${it.roundToInt()} ms after" } ?: "missing after"
                    add("Embedding check: ${c.embedDims}-dim vector ($beforeS, $afterS).")
                }
                c.problem?.let { add("Note: $it") }
            }.joinToString(" ")
        }
        lines += c.label to text
    }
    val rise = if (r.batteryStart != null && r.batteryEnd != null) ", and the battery went from %.0f to %.0f °C".format(java.util.Locale.US, r.batteryStart, r.batteryEnd) else ""
    lines += "Heat" to "At its warmest the phone was ${WARMTH.getOrElse(r.warmest) { "too hot" }}$rise."
    return lines
}

fun pairEnding(r: PairResults, leftTheApp: Boolean): Pair<String, String> {
    val send = "Tap Copy the results, then paste them into your Sema chat."
    val left = if (leftTheApp) " You left the app during the test." else ""
    val fit = r.cases.filter { it.talkerLoaded && it.talkerSurvived && it.readings.isNotEmpty() }
    return when {
        r.baselineReadings.isEmpty() -> "The pair test didn't work" to "The ${r.primaryRoleLabel.lowercase()} could not run alone. $send"
        fit.isNotEmpty() -> "Finished — pair fit in memory" to "${fit.size} of ${r.cases.size} pair modes kept both models alive.$left $send"
        else -> "Finished — pair did not fit" to "Neither pair mode kept both models alive together.$left $send"
    }
}

fun pairShare(r: PairResults, phone: String, build: String): String = buildString {
    appendLine("Sema Pair Test")
    appendLine("$phone, ${r.primaryRoleLabel}: ${r.coder}, ${r.secondaryRoleLabel}: ${r.talker}, Total RAM: ${formatGb(r.totalRamMb)}, engine $build")
    appendLine()
    for ((title, text) in pairLines(r)) appendLine("$title: $text")
    appendLine()
    appendLine("Numbers (tokens per second)")
    for (x in r.baselineReadings) appendLine("BASELINE ${x.kind} ${x.size}: ${"%.1f".format(java.util.Locale.US, x.speed)}")
    r.baselineRamMb?.let { appendLine("BASELINE RAM_MB: $it (lowest free ${r.baselineFreeMb ?: "?"} MB)") }
    for (c in r.cases) {
        val tag = c.talkerChip.name
        val embExtra = if (c.embedDims != null || c.embedMsBefore != null || c.embedMsAfter != null) {
            ", embed_dims=${c.embedDims ?: "?"}, embed_ms_before=${c.embedMsBefore?.roundToInt() ?: "?"}, embed_ms_after=${c.embedMsAfter?.roundToInt() ?: "?"}"
        } else ""
        appendLine("PAIR $tag: loaded=${c.talkerLoaded}, load_s=${c.talkerLoadSeconds?.let { "%.1f".format(java.util.Locale.US, it) } ?: "?"}, talker_ram_mb=${c.talkerRamMb ?: "?"}, survived=${c.talkerSurvived}, combined_ram_mb=${c.combinedRamMb ?: "?"}, lowest_free_mb=${c.lowestFreeMb ?: "?"}$embExtra")
        for (x in c.readings) appendLine("PAIR $tag ${x.kind} ${x.size}: ${"%.1f".format(java.util.Locale.US, x.speed)}")
        c.passwordAnswer?.let { appendLine("PAIR $tag ANSWER: ${it.trim().take(200).ifEmpty { "(nothing)" }}") }
        c.problem?.let { appendLine("PAIR $tag PROBLEM: $it") }
    }
    if (r.problems.isNotEmpty()) {
        appendLine()
        appendLine("What went wrong")
        for ((step, why) in r.problems) appendLine("$step: $why")
    }
}
