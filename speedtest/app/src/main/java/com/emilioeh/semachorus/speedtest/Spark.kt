package com.emilioeh.semachorus.speedtest

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.util.Locale

/*
 * The test of one whole change: the phone gets every question that a model gets while it builds the map pill for Cudo.
 * The questions, with the code they are about, are in spark/question.json. Pure code, so it can be tested without a phone.
 */

val SPARK = Model("spark-4b-q4_0", "Spark X2.6 4B", "Writes the code · 2.4 GB.",
    "Spark-X2.6-4B-Q4_0.gguf", hf("bartowski/Spark-X2.6-4B-GGUF", "Spark-X2.6-4B-Q4_0.gguf"), 2_412_137_088,
    "11cb688da063865c23bf8e0a40e2ad1e30af26ba5545e8e3c4d48367a76edc26")

const val PORT = 8137
const val TOO_HOT_BATTERY = 43.0
const val TOO_HOT_PHONE = 4 // PowerManager.THERMAL_STATUS_CRITICAL
const val VERY_HOT_PHONE = 3 // PowerManager.THERMAL_STATUS_SEVERE

fun tooHot(phone: Int, battery: Double?) = phone >= TOO_HOT_PHONE || (battery ?: 0.0) >= TOO_HOT_BATTERY

/** llama.cpp's own server inside the app, with the same settings as in the tests on a computer. */
fun serverStep(model: String, title: String, chip: Chip, device: String): Step = Step(
    "server-${chip.name}", title, chip, Tool.SERVER,
    listOf("-m", model, "-dev", device) + (if (chip == Chip.PROCESSOR) emptyList() else listOf("-ngl", "99", "-lm", "none")) +
        listOf("-c", "16384", "-np", "1", "-t", "6", "-fa", "on", "--jinja", "--reasoning-format", "deepseek", "--no-mmproj",
            "--cache-ram", "0", "--no-webui", "--host", "127.0.0.1", "--port", "$PORT"),
    240, Step.Kind.ANSWER, if (chip == Chip.AI) AI_SETTINGS else emptyMap(),
)

/** What a model answered, with the engine's own times. */
data class Reply(val said: String, val thoughts: Int, val read: Int, val readSpeed: Double, val wrote: Int, val writeSpeed: Double)

fun readReply(body: String): Reply {
    val j = JSONObject(body)
    val message = j.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
    val t = j.optJSONObject("timings") ?: JSONObject()
    fun text(k: String) = if (message.isNull(k)) "" else message.optString(k)
    return Reply(text("content"), text("reasoning_content").length, t.optInt("prompt_n"), t.optDouble("prompt_per_second", 0.0),
        t.optInt("predicted_n"), t.optDouble("predicted_per_second", 0.0))
}

/** The question as it goes to the engine: the same as on a computer, read from the start every time. */
fun bodyFor(q: JSONObject, model: String): String = JSONObject(q.getJSONObject("bodies").getJSONObject(model).toString()).put("cache_prompt", false).put("stream", false).toString()

fun ask(body: String, limitSeconds: Int, onOpen: (HttpURLConnection) -> Unit = {}, port: Int = PORT): String {
    val c = URI("http://127.0.0.1:$port/v1/chat/completions").toURL().openConnection() as HttpURLConnection
    onOpen(c)
    c.requestMethod = "POST"; c.doOutput = true
    c.connectTimeout = 5000; c.readTimeout = limitSeconds * 1000
    c.setRequestProperty("Content-Type", "application/json")
    try {
        c.outputStream.use { it.write(body.toByteArray()) }
        val ok = c.responseCode == 200
        val text = (if (ok) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        check(ok) { "the engine said ${c.responseCode}: ${text.take(200)}" }
        return text
    } finally { c.disconnect() }
}

private fun flat(s: String) = s.filterNot { it.isWhitespace() }

/** The blocks of code in an answer. A last one that was never closed counts too. */
fun fenced(said: String): List<String> {
    val out = mutableListOf<String>(); var block: StringBuilder? = null
    for (row in said.lines()) {
        if (row.trim().startsWith("```")) { block = block?.let { out += it.toString().trimEnd(); null } ?: StringBuilder() } else block?.appendLine(row)
    }
    block?.let { out += it.toString().trimEnd() }
    return out.filter { it.isNotBlank() }
}

/** How many more of each bracket open than close, without what stands in quotes and comments. */
fun brackets(code: String): List<Int> {
    val bare = code.lines().joinToString("\n") { it.replace(Regex("\"(\\\\.|[^\"\\\\])*\""), "").replace(Regex("//.*"), "") }
    return listOf("()", "{}", "[]").map { p -> bare.count { it == p[0] } - bare.count { it == p[1] } }
}

/** Whether code could go on with this answer: as many places as asked for, each with the brackets of the old one, and the names that the step gives. Null when all is well. */
fun whyUnusable(said: String, q: JSONObject): String? {
    if (q.optBoolean("json")) {
        val d = runCatching { JSONObject(said) }.getOrNull() ?: return "the answer isn't in the right form"
        return if (d.optString("why").isBlank() || d.optString("change").isBlank()) "the answer says no reason" else null
    }
    val old = q.getJSONArray("old"); val code = fenced(said)
    if (code.size != old.length()) return "${code.size} pieces of code instead of ${old.length()}"
    for (i in code.indices) if (brackets(code[i]) != brackets(old.getString(i))) return "the brackets don't fit"
    val all = flat(code.joinToString("\n")); val must = q.getJSONArray("must")
    return (0 until must.length()).map { must.getString(it) }.firstOrNull { flat(it) !in all }?.let { "it left out $it" }
}

/** One question of the change. [rest]: the seconds before it in which the phone only cooled down, on top of the time that GitHub builds anyway. Phone: Android's heat levels from 0 to 6. */
data class Worked(val model: String, val name: String, val seconds: Double, val reply: Reply?, val problem: String?, val rest: Int, val before: Int, val after: Int, val battery: Double?, val room: Float?)
data class Turn(val what: String, val seconds: Double)

data class SparkResults(
    val answers: List<Worked> = emptyList(), val turns: List<Turn> = emptyList(), val asked: Map<String, Int> = emptyMap(), val problems: Map<String, String> = emptyMap(),
    val totalMb: Int = 0, val freeAtStartMb: Int = 0, val lowestFreeMb: Map<String, Int> = emptyMap(),
    val batteryStart: Double? = null, val batteryEnd: Double? = null, val warmest: Int = 0, val ended: String = "",
)

private fun f(n: Double, digits: Int = 0) = "%.${digits}f".format(Locale.US, n)
private fun time(seconds: Double): String { val s = seconds.toInt(); return if (s < 90) "$s seconds" else "${s / 60} min ${s % 60} s" }
private val HOW_WARM = listOf("cool", "a little warm", "warm", "very warm but fine", "too hot", "too hot", "too hot")

fun sparkLines(r: SparkResults): List<Pair<String, String>> = buildList {
    if (r.ended.isNotEmpty()) add("Stopped early" to r.ended)
    if (r.answers.isEmpty()) add("One whole change to Cudo" to "It never got that far.")
    for ((model, mine) in r.answers.groupBy { it.model }) {
        val good = mine.count { it.problem == null }; val rest = mine.sumOf { it.rest }; val all = r.asked[model] ?: mine.size
        add("One whole change with $model" to "$good of ${mine.size} answers can be used." + (if (mine.size < all) " It got through ${mine.size} of $all questions." else "") +
            " Thinking took ${time(mine.sumOf { it.seconds })}" + (if (rest > 0) ", and the phone needed ${time(rest.toDouble())} more to cool down." else ", and the phone needed no extra time to cool down."))
        val speeds = mine.mapNotNull { it.reply }.filter { it.wrote > 20 }
        if (speeds.isNotEmpty()) add("$model's speed" to "It writes ${f(speeds.sumOf { it.wrote } / speeds.sumOf { it.wrote / maxOf(it.writeSpeed, 0.1) })} words or signs a second.")
    }
    if (r.problems.isNotEmpty()) add("What went wrong" to r.problems.entries.joinToString("\n") { "${it.key}: ${it.value}" })
    if (r.turns.isNotEmpty()) add("Getting ready" to r.turns.joinToString("\n") { "${it.what}: ${f(it.seconds)} seconds" })
    if (r.lowestFreeMb.isNotEmpty()) add("Memory" to r.lowestFreeMb.entries.joinToString("\n") { "With ${it.key}, ${f(it.value / 1024.0, 1)} GB was still free at its fullest." })
    val rise = if (r.batteryStart != null && r.batteryEnd != null) " The battery went from ${f(r.batteryStart)} to ${f(r.batteryEnd)} °C." else ""
    add("Heat" to "At its warmest, the phone was ${HOW_WARM.getOrElse(r.warmest) { "too hot" }}.$rise")
}

fun sparkShare(r: SparkResults, phone: String, build: String): String = buildString {
    appendLine("Sema Spark Test")
    appendLine("$phone, engine $build")
    appendLine()
    for ((title, text) in sparkLines(r)) appendLine("$title: ${text.replace("\n", "; ")}")
    appendLine()
    appendLine("Numbers")
    appendLine("RAM total ${r.totalMb} MB, free at start ${r.freeAtStartMb}, lowest ${r.lowestFreeMb.entries.joinToString { "${it.key} ${it.value}" }}")
    for (t in r.turns) appendLine("LOAD ${t.what}: ${f(t.seconds, 1)} s")
    for (a in r.answers) appendLine("${a.model} ${a.name}: ${f(a.seconds, 1)} s" + (a.reply?.let { ", read ${it.read} at ${f(it.readSpeed)}, wrote ${it.wrote} at ${f(it.writeSpeed, 1)}" } ?: "") +
        ", rest ${a.rest}, phone ${a.before} to ${a.after}, battery ${a.battery ?: "?"}, room ${a.room?.let { f(it.toDouble(), 2) } ?: "?"}" + (a.problem?.let { ", PROBLEM: $it" } ?: ", usable"))
    for ((step, why) in r.problems) appendLine("PROBLEM $step: $why")
    for (a in r.answers) if (a.problem != null) a.reply?.let { appendLine(); appendLine("ANSWER ${a.model} ${a.name}"); appendLine(it.said.take(3000)) }
}

/** Whether the phone may go on after a break: not while it is very hot, and when it was that since the last answer, only once it is hardly warm any more. */
fun mayGoOn(phone: Int, wasVeryHot: Boolean) = phone < if (wasVeryHot) 2 else VERY_HOT_PHONE
