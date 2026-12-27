package com.emilioeh.semachorus.speedtest

/** A model to download. The size and the SHA-256 checksum are the ones Hugging Face lists for the file. */
data class Model(val id: String, val title: String, val note: String, val file: String, val url: String, val bytes: Long, val sha256: String)

private fun hf(repo: String, file: String) = "https://huggingface.co/$repo/resolve/main/$file"

val MODELS = listOf(
    Model("4b-q4_0", "Qwen3.5 4B, made for the AI chip", "2.6 GB. Start with this one.",
        "Qwen3.5-4B-Q4_0.gguf", hf("unsloth/Qwen3.5-4B-GGUF", "Qwen3.5-4B-Q4_0.gguf"), 2_583_221_408,
        "298fcb5fe7a77ccc79745ae24751560c5ac56874caff4bb39b1f2055bd72b8bb"),
    Model("4b-q4_k_m", "Qwen3.5 4B, the one in the design", "2.7 GB",
        "Qwen3.5-4B-Q4_K_M.gguf", hf("unsloth/Qwen3.5-4B-GGUF", "Qwen3.5-4B-Q4_K_M.gguf"), 2_740_937_888,
        "00fe7986ff5f6b463e62455821146049db6f9313603938a70800d1fb69ef11a4"),
    Model("9b-q4_0", "Qwen3.5 9B, made for the AI chip", "5.4 GB. Smarter, slower, fills most of the memory.",
        "Qwen3.5-9B-Q4_0.gguf", hf("unsloth/Qwen3.5-9B-GGUF", "Qwen3.5-9B-Q4_0.gguf"), 5_379_417_312,
        "17670346b4260ddcb0173965145155885024f3c9a4a24389a3370751edbcde24"),
)

/** Stands in for the model on the emulator: 40 MB of the letter A. */
val PRACTICE = Model("practice", "Practice file", "40 MB", "practice.bin", "http://10.0.2.2:8123/practice.bin", 40_000_000,
    "a02e0e0f5fea9e65c7694576f7c4b43c2b2802fbd63e6c21ee82071c486c8b55")

enum class Chip(val title: String) { AI("AI chip"), GRAPHICS("Graphics chip"), PROCESSOR("Processor") }

/** One of llama.cpp's own tools, and the function that starts it. */
enum class Tool(val lib: String, val symbol: String) {
    BENCH("libllama-bench-impl.so", "_Z11llama_benchiPPc"),
    TOGETHER("libllama-batched-bench-impl.so", "_Z19llama_batched_benchiPPc"),
    TALK("libllama-completion-impl.so", "_Z16llama_completioniPPc"),
}

data class Step(
    val id: String, val title: String, val chip: Chip?, val tool: Tool, val args: List<String>,
    val limitSeconds: Int, val kind: Kind, val env: Map<String, String> = emptyMap(),
) {
    enum class Kind { DEVICES, READ, WRITE, ANSWER, TOGETHER, HEAT }
}

const val SECRET = "PERSIMMON"
const val LONG_PROMPT = 4096

/** Sixty dull lines, so that an answer has to be found in a long text. check-answers.py writes the same ones. */
fun notes(): String = buildString {
    repeat(60) { append("On day ${it + 1} we swept the floor, sorted ${it * 7 + 3} screws and closed the windows.\n") }
}

/** Text with one odd fact near the start, to see if a chip still gets the answer right. */
fun factPrompt(): String = buildString {
    append("Notes from the workshop.\n\nThe password for the green box is $SECRET.\n\n")
    append(notes())
    append("\nQuestion: What is the password for the green box?\nAnswer: The password for the green box is")
}

val LOOK = Step("devices", "Looking for the chips", null, Tool.BENCH, listOf("--list-devices"), 60, Step.Kind.DEVICES)

/**
 * With shared memory on, Qwen3.5 can give wrong answers on this AI chip: llama.cpp issue 32994, seen on a Galaxy S26 Ultra
 * and an S24 Ultra. Turning it off fixed it there and cost about 5% speed.
 */
val AI_SETTINGS = mapOf("GGML_HEXAGON_HOSTBUF" to "0")

/** The steps for the chips that were found. `chips` holds the engine's own name for each. */
fun quickPlan(model: String, prompt: String, chips: Map<Chip, String>): List<Step> {
    val steps = mutableListOf<Step>()
    for (chip in Chip.entries) {
        val name = chips[chip] ?: continue
        val env = if (chip == Chip.AI) AI_SETTINGS else emptyMap()
        val on = listOf("-m", model, "-dev", name, "-t", "6") +
            if (chip == Chip.PROCESSOR) emptyList() else listOf("-ngl", "99")
        val bench = on + listOf("-o", "jsonl", "-r", "1", "-fa", "1") +
            if (chip == Chip.PROCESSOR) listOf("--no-warmup") else listOf("-lm", "none")
        val sizes = when (chip) {
            Chip.AI -> "512,$LONG_PROMPT,16384"
            Chip.GRAPHICS -> "512,$LONG_PROMPT"
            Chip.PROCESSOR -> "512,$LONG_PROMPT"
        }
        steps += Step("answer-$chip", "${chip.title}: is the answer right?", chip, Tool.TALK,
            on + listOf("-f", prompt, "-n", "12", "--temp", "0", "-c", "4096", "-no-cnv", "--no-display-prompt", "--simple-io"),
            180, Step.Kind.ANSWER, env)
        steps += Step("read-$chip", "${chip.title}: reading", chip, Tool.BENCH, bench + listOf("-p", sizes, "-n", "0"), 300, Step.Kind.READ, env)
        steps += Step("write-$chip", "${chip.title}: writing", chip, Tool.BENCH, bench + listOf("-p", "0", "-n", "64", "-d", "0,$LONG_PROMPT"), 300, Step.Kind.WRITE, env)
    }
    val ai = chips[Chip.AI] ?: return steps
    steps += Step("together", "AI chip: 1, 2 and 4 agents at once", Chip.AI, Tool.TOGETHER,
        listOf("-m", model, "-dev", ai, "-ngl", "99", "-t", "6", "-fa", "on", "-c", "8192",
            "-npp", "512", "-ntg", "64", "-npl", "1,2,4", "--output-format", "jsonl"), 300, Step.Kind.TOGETHER, AI_SETTINGS)
    return steps
}

/** Ten minutes of steady work on one chip, to see if heat slows it down. */
fun heatStep(model: String, chip: Chip, name: String): Step = Step("heat", "${chip.title}: steady work", chip, Tool.BENCH,
    listOf("-m", model, "-dev", name, "-t", "6", "-o", "jsonl", "-r", "1", "-fa", "1", "-ngl", "99", "-lm", "none",
        "-n", "0", "-p", "0") + List(30) { listOf("-pg", "2048,256") }.flatten(), 600, Step.Kind.HEAT,
    if (chip == Chip.AI) AI_SETTINGS else emptyMap())

// ---------- reading the tools' output ----------

data class Reading(val chip: Chip, val kind: Step.Kind, val size: Int, val speed: Double)
data class Together(val agents: Int, val total: Double)

private fun number(line: String, key: String): Double? =
    Regex("\"$key\"\\s*:\\s*(-?[0-9.eE+]+)").find(line)?.groupValues?.get(1)?.toDoubleOrNull()

fun parseBench(output: String, step: Step): List<Reading> = output.lines().filter { it.startsWith("{") }.mapNotNull { line ->
    val speed = number(line, "avg_ts") ?: return@mapNotNull null
    val prompt = number(line, "n_prompt")?.toInt() ?: 0
    val depth = number(line, "n_depth")?.toInt() ?: 0
    if (speed <= 0) null else Reading(step.chip!!, step.kind, if (step.kind == Step.Kind.WRITE) depth else prompt, speed)
}

/** The tool writes to its log, so a line can have something in front of the JSON. */
fun parseTogether(output: String): List<Together> = output.lines().filter { "\"speed_tg\"" in it }.mapNotNull { line ->
    Together(number(line, "pl")?.toInt() ?: return@mapNotNull null, number(line, "speed_tg") ?: return@mapNotNull null)
}

/** Finds each chip and what the engine calls it, like "HTP0" or "HTP0:0". */
fun parseDevices(output: String): Map<Chip, String> = buildMap {
    for (line in output.lines()) {
        val name = Regex("^\\s+(\\S+): ").find(line)?.groupValues?.get(1) ?: continue
        if (name.startsWith("HTP")) putIfAbsent(Chip.AI, name)
        if (name.startsWith("GPUOpenCL")) putIfAbsent(Chip.GRAPHICS, name)
    }
    put(Chip.PROCESSOR, "none")
}

fun answerIsRight(output: String): Boolean = SECRET in output.uppercase()
