package com.emilioeh.semachorus.speedtest

import org.json.JSONArray
import org.json.JSONObject

/*
 * The answer test: the same questions on every chip, with the raw answers kept.
 * The questions and settings come from answers/answers.json. The app looks for a newer one in the repo,
 * so a follow-up test needs no new install and no new model download.
 */

data class Question(val id: String, val title: String, val words: Int, val prompt: String, val checks: List<List<String>>)
data class Setting(val id: String, val title: String, val chip: Chip, val env: Map<String, String>, val args: List<String>)
data class AnswerTest(val version: Int, val questions: List<Question>, val settings: List<Setting>)

/** One answer. `right` has one entry for each thing the answer should hold. */
data class Answer(val setting: Setting, val question: Question, val text: String, val seconds: Double, val problem: String?,
                  val read: Double? = null, val write: Double? = null) {
    val right: List<Boolean> get() = question.checks.map { options -> options.any { it in text.lowercase() } }
}

/**
 * Tokens a second from the engine's own log: reading, then writing. A setting can give right answers only because it
 * quietly leaves the work to the processor, and the reading speed shows that.
 */
fun engineSpeeds(log: String): Pair<Double?, Double?> {
    fun speed(line: String?) = line?.let { Regex("([0-9.]+) tokens per second").find(it) }?.groupValues?.get(1)?.toDoubleOrNull()
    val timed = log.lines().filter { "eval time =" in it }
    return speed(timed.lastOrNull { "prompt eval" in it }) to speed(timed.lastOrNull { "prompt eval" !in it })
}

private fun JSONArray.strings() = (0 until length()).map { getString(it) }

private val SWITCHES = setOf("-fa", "-ub", "-b", "-ngl", "-t", "-c")

/** Reads the file and refuses anything but questions and the engine's own settings. */
fun parseAnswerTest(json: String): AnswerTest {
    val j = JSONObject(json)
    val questions = j.getJSONArray("questions").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.map { q ->
        val checks = q.getJSONArray("checks")
        Question(q.getString("id"), q.getString("title"), q.getInt("words"), q.getString("prompt").replace("{NOTES}", notes()),
            (0 until checks.length()).map { checks.getJSONArray(it).strings() })
    }
    val settings = j.getJSONArray("settings").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.map { s ->
        val env = s.optJSONObject("env") ?: JSONObject()
        Setting(s.getString("id"), s.getString("title"), Chip.valueOf(s.getString("chip")),
            env.keys().asSequence().associateWith { env.getString(it) }, s.optJSONArray("args")?.strings() ?: emptyList())
    }
    require(questions.size in 1..10 && settings.size in 1..8) { "too many or too few" }
    require(questions.all { it.id.matches(Regex("[a-z0-9-]+")) && it.words in 1..400 && it.prompt.length < 20_000 }) { "a question is off" }
    require(settings.all { s -> s.env.all { (k, v) -> k.matches(Regex("GGML_[A-Z0-9_]+")) && v.length < 80 } }) { "only engine settings" }
    require(settings.all { s -> s.args.size % 2 == 0 && s.args.chunked(2).all { it[0] in SWITCHES && it[1].matches(Regex("[a-z0-9]{1,8}")) } }) { "only known switches" }
    return AnswerTest(j.getInt("version"), questions, settings)
}

private val QWEN_CHAT_RE = Regex(
    """^<\|im_start\|>user\n([\s\S]*?)<\|im_end\|>\n<\|im_start\|>assistant\n(?:<think>\s*</think>\s*)?$"""
)

/**
 * Wraps Qwen-formatted chat prompts in the matching model template without prepending BOS,
 * because llama-completion tokenizes with add_special=true. Plain completion prompts pass through unchanged.
 */
fun formatPromptForChat(prompt: String, format: ChatFormat): String {
    val body = QWEN_CHAT_RE.matchEntire(prompt)?.groupValues?.get(1) ?: return prompt
    return when (format) {
        ChatFormat.QWEN -> "<|im_start|>user\n$body<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n"
        ChatFormat.GEMMA4 -> "<|turn>user\n$body<turn|>\n<|turn>model\n<|channel>thought\n<channel|>"
        ChatFormat.LFM3 -> "<|im_start|>user\n$body<|im_end|>\n<|im_start|>assistant\n<think></think>"
    }
}

/** The two settings used by the all-in-one model test: AI chip (shared memory off) and Processor baseline. */
fun modelAnswerSettings(): List<Setting> = listOf(
    Setting("ai-hostbuf", "AI chip (shared memory off)", Chip.AI, AI_SETTINGS, emptyList()),
    Setting("cpu", "Processor", Chip.PROCESSOR, emptyMap(), emptyList()),
)

/** Answer steps for the all-in-one model test, with a generous timeout for large models on CPU. */
fun modelAnswerPlan(
    questions: List<Question>, model: String, promptPath: (Question) -> String, chips: Map<Chip, String>,
): List<Triple<Setting, Question, Step>> =
    modelAnswerSettings().filter { it.chip in chips }.flatMap { s ->
        questions.map { q ->
            Triple(s, q, Step("${s.id}-${q.id}", "${s.title}: ${q.title.lowercase()}", s.chip, Tool.TALK,
                listOf("-m", model, "-dev", chips.getValue(s.chip), "-t", "6") + (if (s.chip == Chip.PROCESSOR) emptyList() else listOf("-ngl", "99")) +
                    listOf("-f", promptPath(q), "-n", "${q.words}", "--temp", "0", "-c", "4096", "-no-cnv", "--no-display-prompt", "--simple-io") + s.args,
                240, Step.Kind.ANSWER, s.env))
        }
    }

/** One step for each setting and question. Settings for a chip that isn't there are left out. */
fun answerPlan(test: AnswerTest, model: String, promptPath: (Question) -> String, chips: Map<Chip, String>): List<Triple<Setting, Question, Step>> =
    test.settings.filter { it.chip in chips }.flatMap { s ->
        test.questions.map { q ->
            Triple(s, q, Step("${s.id}-${q.id}", "${s.title}: ${q.title.lowercase()}", s.chip, Tool.TALK,
                listOf("-m", model, "-dev", chips.getValue(s.chip), "-t", "6") + (if (s.chip == Chip.PROCESSOR) emptyList() else listOf("-ngl", "99")) +
                    listOf("-f", promptPath(q), "-n", "${q.words}", "--temp", "0", "-c", "4096", "-no-cnv", "--no-display-prompt", "--simple-io") + s.args,
                180, Step.Kind.ANSWER, s.env))
        }
    }

private fun score(all: List<Answer>) = all.sumOf { a -> a.right.count { it } } to all.sumOf { it.right.size }

/** Does this setting say word for word what the processor said? Small differences are normal, a wrong answer isn't. */
private fun sameAsProcessor(mine: List<Answer>, all: List<Answer>): Int = mine.count { a ->
    all.any { it.setting.chip == Chip.PROCESSOR && it.question.id == a.question.id && it.problem == null && a.problem == null && it.text.trim() == a.text.trim() }
}

fun answerLines(all: List<Answer>, found: Set<Chip>): List<Pair<String, String>> {
    val lines = all.groupBy { it.setting }.map { (s, mine) ->
        val (right, total) = score(mine)
        val failed = mine.count { it.problem != null }
        s.title to buildString {
            append(if (right == total) "All $total right." else "$right of $total right.")
            if (failed > 0) append(" $failed of ${mine.size} runs didn't work.")
            if (s.chip != Chip.PROCESSOR) append(" ${sameAsProcessor(mine, all)} of ${mine.size} answers match the processor word for word.")
            mine.mapNotNull { it.read }.maxOrNull()?.let { append(" It read up to ${it.toInt()} tokens a second.") }
        }
    }
    val missing = Chip.entries.filter { it !in found }.map { it.title to "This app can't reach it on this phone." }
    return lines + missing
}

fun answerEnding(all: List<Answer>, leftTheApp: Boolean): Pair<String, String> {
    val send = "Tap Copy the results, then paste them into your Sema chat."
    val good = all.groupBy { it.setting }.filter { (_, mine) -> score(mine).let { it.first == it.second } }.keys
    val left = if (leftTheApp) " You left the app during the test, which may have slowed it down." else ""
    return when {
        all.none { it.problem == null } -> "The test didn't work" to "No chip could answer. That's a problem in this app, not something you did. $send"
        good.any { it.chip == Chip.AI } -> "The AI chip got everything right" to "It did so in this mode: ${good.filter { it.chip == Chip.AI }.joinToString(" and ") { it.title.substringAfter(", ") }}.$left $send"
        else -> "Finished" to "The AI chip made mistakes. The answers show which kind.$left $send"
    }
}

fun answerShare(all: List<Answer>, found: Set<Chip>, about: String): String = buildString {
    appendLine("Sema answer test")
    appendLine(about)
    appendLine()
    for ((title, text) in answerLines(all, found)) appendLine("$title: $text")
    for ((question, mine) in all.groupBy { it.question }) {
        appendLine()
        appendLine("Question: ${question.title}")
        for (a in mine) appendLine("[${a.setting.title}, ${a.right.count { it }} of ${a.right.size}, ${"%.1f".format(java.util.Locale.US, a.seconds)} s, reads ${a.read ?: "?"}, writes ${a.write ?: "?"}] " +
            (a.problem?.let { "FAILED: $it " } ?: "") + a.text.trim().take(700).ifEmpty { "(nothing)" })
    }
}
