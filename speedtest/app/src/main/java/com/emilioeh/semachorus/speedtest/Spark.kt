package com.emilioeh.semachorus.speedtest

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.util.Locale

/*
 * The Spark test: how fast the phone answers the very question that changes Cudo in the tests on a computer.
 * The question, with the code it is about, is in spark/question.json. Pure code, so it can be tested without a phone.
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

/** The speed tool, only for the numbers this test needs. */
fun sparkBench(model: String, chips: Map<Chip, String>): List<Step> = buildList {
    chips[Chip.AI]?.let { ai ->
        val on = listOf("-m", model, "-dev", ai, "-t", "6", "-ngl", "99", "-o", "jsonl", "-r", "1", "-fa", "1", "-lm", "none")
        add(Step("read-AI", "How fast the AI chip reads", Chip.AI, Tool.BENCH, on + listOf("-p", "512,$LONG_PROMPT,8192", "-n", "0"), 240, Step.Kind.READ, AI_SETTINGS))
        add(Step("write-AI", "How fast the AI chip writes", Chip.AI, Tool.BENCH, on + listOf("-p", "0", "-n", "64", "-d", "0,$LONG_PROMPT"), 240, Step.Kind.WRITE, AI_SETTINGS))
    }
    chips[Chip.PROCESSOR]?.let { cpu ->
        val on = listOf("-m", model, "-dev", cpu, "-t", "6", "-o", "jsonl", "-r", "1", "-fa", "1", "--no-warmup")
        add(Step("read-PROCESSOR", "How fast the processor reads", Chip.PROCESSOR, Tool.BENCH, on + listOf("-p", "512", "-n", "0"), 120, Step.Kind.READ))
        add(Step("write-PROCESSOR", "How fast the processor writes", Chip.PROCESSOR, Tool.BENCH, on + listOf("-p", "0", "-n", "64", "-d", "0"), 120, Step.Kind.WRITE))
    }
}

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

/** The question as it goes to the engine: the same as on a computer, only with other dice, and read from the start every time. */
fun withSeed(question: JSONObject, seed: Int): String = JSONObject(question.toString()).put("seed", seed).put("cache_prompt", false).toString()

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

/** Whether code could put the edits in: each one names a file it was shown, and lines that are really in it. Null when all is well. */
fun whyUnusable(said: String, files: JSONObject): String? {
    val d = runCatching { JSONObject(said) }.getOrNull() ?: return "the answer isn't in the right form"
    val edits = d.optJSONArray("edits") ?: return "the answer has no edits"
    if (edits.length() == 0) return "the answer has no edits"
    fun flat(s: String) = s.lines().joinToString("\n") { it.trim() }.trim()
    for (i in 0 until edits.length()) {
        val e = edits.getJSONObject(i)
        val name = e.optString("file")
        val file = files.keys().asSequence().firstOrNull { it == name || it.endsWith("/" + name.substringAfterLast('/')) } ?: return "edit ${i + 1} is for a file it wasn't shown"
        if (flat(e.optString("old_string")) !in flat(files.getString(file))) return "edit ${i + 1} changes lines that aren't there"
        if (e.optString("old_string") == e.optString("new_string")) return "edit ${i + 1} changes nothing"
    }
    return null
}

data class Change(val chip: Chip, val seed: Int, val seconds: Double, val reply: Reply?, val problem: String?, val battery: Double?, val phone: Int)
data class Turn(val what: String, val seconds: Double)

data class SparkResults(
    val found: Set<Chip> = emptySet(), val readings: List<Reading> = emptyList(), val changes: List<Change> = emptyList(), val turns: List<Turn> = emptyList(),
    val pointed: String? = null, val problems: Map<String, String> = emptyMap(), val totalMb: Int = 0, val freeAtStartMb: Int = 0, val lowestFreeMb: Int = 0,
    val batteryStart: Double? = null, val batteryEnd: Double? = null, val warmest: Int = 0, val waited: Int = 0, val ended: String = "",
) {
    fun speed(chip: Chip, kind: Step.Kind, size: Int) = readings.firstOrNull { it.chip == chip && it.kind == kind && it.size == size }?.speed
}

private fun f(n: Double, digits: Int = 0) = "%.${digits}f".format(Locale.US, n)
private val HOW_WARM = listOf("cool", "a little warm", "warm", "very warm but fine", "too hot", "too hot", "too hot")

fun sparkLines(r: SparkResults): List<Pair<String, String>> = buildList {
    if (r.ended.isNotEmpty()) add("Stopped early" to r.ended)
    val good = r.changes.filter { it.problem == null }
    if (r.changes.isNotEmpty()) {
        val fine = "${good.size} of ${r.changes.size} answers can be used."
        add("Writing a real change to Cudo" to if (good.isEmpty()) fine else "$fine One took ${f(good.map { it.seconds }.average())} seconds.")
    } else add("Writing a real change to Cudo" to "It never got that far.")
    val ai = r.speed(Chip.AI, Step.Kind.WRITE, LONG_PROMPT) ?: r.speed(Chip.AI, Step.Kind.WRITE, 0)
    val cpu = r.speed(Chip.PROCESSOR, Step.Kind.WRITE, 0)
    add("Speed" to listOfNotNull(
        ai?.let { "The AI chip writes ${f(it)} words or signs a second." } ?: "The AI chip didn't do it.",
        cpu?.let { "The processor writes ${f(it)}." }).joinToString(" "))
    if (r.turns.isNotEmpty()) add("Getting ready" to r.turns.joinToString("\n") { "${it.what}: ${f(it.seconds)} seconds" })
    if (r.lowestFreeMb > 0) add("Memory" to "At its fullest, ${f(r.lowestFreeMb / 1024.0, 1)} GB was still free.")
    val rise = if (r.batteryStart != null && r.batteryEnd != null) " The battery went from ${f(r.batteryStart)} to ${f(r.batteryEnd)} °C." else ""
    add("Heat" to "At its warmest, the phone was ${HOW_WARM.getOrElse(r.warmest) { "too hot" }}.$rise" + if (r.waited > 0) " It took breaks of ${r.waited} seconds together to cool down." else "")
}

fun sparkShare(r: SparkResults, phone: String, build: String): String = buildString {
    appendLine("Sema Spark Test")
    appendLine("$phone, engine $build")
    appendLine()
    for ((title, text) in sparkLines(r)) appendLine("$title: ${text.replace("\n", "; ")}")
    appendLine()
    appendLine("Numbers")
    for (x in r.readings) appendLine("${x.chip} ${x.kind} ${x.size}: ${f(x.speed, 1)}")
    appendLine("RAM total ${r.totalMb} MB, free at start ${r.freeAtStartMb}, lowest free ${r.lowestFreeMb}")
    for (c in r.changes) appendLine("CHANGE ${c.chip} seed ${c.seed}: ${f(c.seconds, 1)} s" +
        (c.reply?.let { ", read ${it.read} at ${f(it.readSpeed, 1)}, wrote ${it.wrote} at ${f(it.writeSpeed, 1)}, thought ${it.thoughts} letters" } ?: "") +
        ", battery ${c.battery ?: "?"}, phone ${c.phone}" + (c.problem?.let { ", PROBLEM: $it" } ?: ", usable"))
    for (t in r.turns) appendLine("LOAD ${t.what}: ${f(t.seconds, 1)} s")
    r.pointed?.let { appendLine("POINTED: $it") }
    for ((step, why) in r.problems) appendLine("PROBLEM $step: $why")
    for (c in r.changes) c.reply?.let { appendLine(); appendLine("ANSWER ${c.chip} seed ${c.seed}"); appendLine(it.said.take(6000)) }
}

/** The numbers of the ways that are right for the question of where the text box is handled. */
fun pointedRight(said: String, right: JSONArray): Boolean {
    val ways = runCatching { JSONObject(said).getJSONArray("ways") }.getOrNull() ?: return false
    val good = (0 until right.length()).map { right.getInt(it) }.toSet()
    return (0 until ways.length()).any { ways.optInt(it, -1) in good }
}
