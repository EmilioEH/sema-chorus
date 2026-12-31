package com.emilioeh.semachorus.speedtest

enum class Role(val title: String) { CODER("Coder"), TALKER("Talking"), EMBEDDER("Embedding") }
enum class ChatFormat { QWEN, GEMMA4, LFM3 }

/** A model to download. The size and the SHA-256 checksum are the ones Hugging Face lists for the file. */
data class Model(
    val id: String, val title: String, val note: String, val file: String, val url: String, val bytes: Long, val sha256: String,
    val role: Role = Role.CODER, val chat: ChatFormat = ChatFormat.QWEN,
)

internal fun hf(repo: String, file: String) = "https://huggingface.co/$repo/resolve/main/$file"

val MODELS = listOf(
    Model("bonsai-27b-q2_0", "Bonsai 2.5 27B (Q2_0)", "Coder · 7.7 GB. 27B ternary model for the AI chip.",
        "Ternary-Bonsai-2.5-27B-Q2_0.gguf", hf("prism-ml/Ternary-Bonsai-2.5-27B-GGUF", "Ternary-Bonsai-2.5-27B-Q2_0.gguf"), 7_673_194_848,
        "84496171ca79d4d33fb45612a2afd8303ec494baf916281023b7dc9cb3b3b9fa", Role.CODER, ChatFormat.QWEN),
    Model("ornith-9b-q4_0", "Ornith 1.5 9B (Q4_0)", "Coder · 5.5 GB. Qwen3.5-based 9B coder.",
        "Ornith-1.5-9B-Q4_0.gguf", hf("bartowski/Ornith-1.5-9B-GGUF", "Ornith-1.5-9B-Q4_0.gguf"), 5_482_832_768,
        "a5d329392574fd050af89231ca64eb004121ed51e373c441c4c748599f3cf489", Role.CODER, ChatFormat.QWEN),
    Model("gemma4-12b-q4_0", "Gemma 4 12B (Q4_0)", "Coder · 7.0 GB. Google QAT 4-bit model.",
        "gemma-4-12b-it-qat-q4_0.gguf", hf("google/gemma-4-12B-it-qat-q4_0-gguf", "gemma-4-12b-it-qat-q4_0.gguf"), 6_975_879_296,
        "93567e57a8fe10b23569b9d9ec38cd005deedf71e29477c421a4b83f418a538b", Role.CODER, ChatFormat.GEMMA4),
    Model("lfm3-1.7b-q4_0", "LFM3 1.7B (QAD Q4_0)", "Talking · 1.0 GB. Small, fast Liquid model.",
        "LFM3-1.7B-QAD-Q4_0.gguf", hf("LiquidAI/LFM3-1.7B-GGUF", "LFM3-1.7B-QAD-Q4_0.gguf"), 1_049_615_680,
        "43a7d09a0e9cba91b63eb7052488b9564569bddfd65754d2e426465e572a7452", Role.TALKER, ChatFormat.LFM3),
    Model("gemma4-e2b-q4_0", "Gemma 4 E2B (Q4_0)", "Talking · 3.3 GB. Google QAT 4-bit talking model.",
        "gemma-4-E2B_q4_0-it.gguf", hf("google/gemma-4-E2B-it-qat-q4_0-gguf", "gemma-4-E2B_q4_0-it.gguf"), 3_349_516_256,
        "fa401b55b07ee70a54c6dae3903c783a6e65064312529ea57175cb5f8dec6634", Role.TALKER, ChatFormat.GEMMA4),
    Model("embeddinggemma-2-q8_0", "EmbeddingGemma 2 (Q8_0)", "Embedding · 310 MB. Google multimodal/text note search model.",
        "embeddinggemma-2-Q8_0.gguf", hf("ggml-org/embeddinggemma-2-GGUF", "embeddinggemma-2-Q8_0.gguf"), 309_855_456,
        "2188ac1deca4b77dffefd603c2776a9d76d9d74ec01841392982ebb840b09135", Role.EMBEDDER, ChatFormat.GEMMA4),
    Model("gemma4-e4b-q4_0", "Gemma 4 E4B (Q4_0)", "Talking · 5.2 GB. The next size up from E2B.",
        "gemma-4-E4B_q4_0-it.gguf", hf("google/gemma-4-E4B-it-qat-q4_0-gguf", "gemma-4-E4B_q4_0-it.gguf"), 5_154_941_280,
        "676c35070db6dbe52f93e9c864ee0fba4eddea94b9c875d9cb10daff453fbaee", Role.TALKER, ChatFormat.GEMMA4),
    Model("bonsai2-9b-q2_0", "Bonsai 2 9B (Q2_0)", "Talking · 2.6 GB. Qwen3.5 9B, squeezed to 2 bits.",
        "Ternary-Bonsai-2-9B-Q2_0.gguf", hf("prism-ml/Ternary-Bonsai-2-9B-gguf", "Ternary-Bonsai-2-9B-Q2_0.gguf"), 2_556_640_128,
        "1f884aa56aacd2bbbb2e4b7abaead2b1102b74a9c75a23fc33dab916813a384d", Role.TALKER, ChatFormat.QWEN),
    Model("9b-q4_0", "Qwen3.5 9B, made for the AI chip", "Coder · 5.4 GB. Baseline already tested; keep for pair tests.",
        "Qwen3.5-9B-Q4_0.gguf", hf("unsloth/Qwen3.5-9B-GGUF", "Qwen3.5-9B-Q4_0.gguf"), 5_379_417_312,
        "17670346b4260ddcb0173965145155885024f3c9a4a24389a3370751edbcde24", Role.CODER, ChatFormat.QWEN),
    Model("4b-q4_0", "Qwen3.5 4B, made for the AI chip", "Coder · 2.6 GB. Baseline already tested.",
        "Qwen3.5-4B-Q4_0.gguf", hf("unsloth/Qwen3.5-4B-GGUF", "Qwen3.5-4B-Q4_0.gguf"), 2_583_221_408,
        "298fcb5fe7a77ccc79745ae24751560c5ac56874caff4bb39b1f2055bd72b8bb", Role.CODER, ChatFormat.QWEN),
)

/** Stands in for the model on the emulator: 40 MB of the letter A. */
val PRACTICE = Model("practice", "Practice file", "40 MB", "practice.bin", "http://10.0.2.2:8123/practice.bin", 40_000_000,
    "a02e0e0f5fea9e65c7694576f7c4b43c2b2802fbd63e6c21ee82071c486c8b55", Role.CODER, ChatFormat.QWEN)

enum class Chip(val title: String) { AI("AI chip"), GRAPHICS("Graphics chip"), PROCESSOR("Processor") }

/** One of llama.cpp's own tools, and the function that starts it. */
enum class Tool(val lib: String, val symbol: String) {
    BENCH("libllama-bench-impl.so", "_Z11llama_benchiPPc"),
    TOGETHER("libllama-batched-bench-impl.so", "_Z19llama_batched_benchiPPc"),
    TALK("libllama-completion-impl.so", "_Z16llama_completioniPPc"),
    SERVER("libllama-server-impl.so", "_Z12llama_serveriPPc"),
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

/** Speed and fallback steps for the all-in-one Step 1 model test. Isolates 16K reads so 512/4096 survive OOM. */
fun modelSpeedPlan(model: String, modelBytes: Long, promptPath: String, chips: Map<Chip, String>): List<Step> {
    val steps = mutableListOf<Step>()
    chips[Chip.AI]?.let { ai ->
        val aiBench = listOf("-m", model, "-dev", ai, "-t", "6", "-ngl", "99", "-o", "jsonl", "-r", "1", "-fa", "1", "-lm", "none")
        val ctx = if (modelBytes > 6_000_000_000L) "4096" else "8192"
        steps += Step("read-AI", "AI chip: reading (512 & 4K)", Chip.AI, Tool.BENCH,
            aiBench + listOf("-p", "512,$LONG_PROMPT", "-n", "0"), 300, Step.Kind.READ, AI_SETTINGS)
        steps += Step("read-AI-16k", "AI chip: reading (16K)", Chip.AI, Tool.BENCH,
            aiBench + listOf("-p", "16384", "-n", "0"), 300, Step.Kind.READ, AI_SETTINGS)
        steps += Step("write-AI", "AI chip: writing", Chip.AI, Tool.BENCH,
            aiBench + listOf("-p", "0", "-n", "64", "-d", "0,$LONG_PROMPT"), 300, Step.Kind.WRITE, AI_SETTINGS)
        steps += Step("together", "AI chip: 1, 2 and 4 agents at once", Chip.AI, Tool.TOGETHER,
            listOf("-m", model, "-dev", ai, "-ngl", "99", "-t", "6", "-fa", "on", "-c", ctx,
                "-npp", "512", "-ntg", "64", "-npl", "1,2,4", "--output-format", "jsonl"), 300, Step.Kind.TOGETHER, AI_SETTINGS)
    }
    chips[Chip.GRAPHICS]?.let { gpu ->
        val gpuBase = listOf("-m", model, "-dev", gpu, "-t", "6", "-ngl", "99")
        val gpuBench = gpuBase + listOf("-o", "jsonl", "-r", "1", "-fa", "1", "-lm", "none")
        steps += Step("answer-GRAPHICS", "Graphics chip: password check", Chip.GRAPHICS, Tool.TALK,
            gpuBase + listOf("-f", promptPath, "-n", "12", "--temp", "0", "-c", "4096", "-no-cnv", "--no-display-prompt", "--simple-io"),
            180, Step.Kind.ANSWER)
        steps += Step("read-GRAPHICS", "Graphics chip: reading", Chip.GRAPHICS, Tool.BENCH,
            gpuBench + listOf("-p", "512,$LONG_PROMPT", "-n", "0"), 300, Step.Kind.READ)
        steps += Step("write-GRAPHICS", "Graphics chip: writing", Chip.GRAPHICS, Tool.BENCH,
            gpuBench + listOf("-p", "0", "-n", "64", "-d", "0"), 300, Step.Kind.WRITE)
    }
    chips[Chip.PROCESSOR]?.let { cpu ->
        val cpuBench = listOf("-m", model, "-dev", cpu, "-t", "6", "-o", "jsonl", "-r", "1", "-fa", "1", "--no-warmup")
        steps += Step("read-PROCESSOR", "Processor: reading", Chip.PROCESSOR, Tool.BENCH,
            cpuBench + listOf("-p", "512", "-n", "0"), 180, Step.Kind.READ)
        steps += Step("write-PROCESSOR", "Processor: writing", Chip.PROCESSOR, Tool.BENCH,
            cpuBench + listOf("-p", "0", "-n", "64", "-d", "0"), 180, Step.Kind.WRITE)
    }
    return steps
}

/** Loads a talking model and parks it waiting on stdin so a coder can be benchmarked beside it. */
fun talkerHoldStep(model: String, chip: Chip, deviceName: String): Step = Step(
    "hold-talker-${chip.name.lowercase()}",
    "Loading talking model on ${chip.title.lowercase()}",
    chip,
    Tool.TALK,
    listOf("-m", model, "-dev", deviceName) +
        (if (chip == Chip.PROCESSOR) emptyList() else listOf("-ngl", "99")) +
        listOf("-t", "4", "-c", "4096", "-lm", "none", "-no-cnv", "-i", "--simple-io", "--no-display-prompt",
            "--in-prefix", "__SEMA_READY__\\n", "-p", "Hello", "-n", "4", "--temp", "0"),
    180,
    Step.Kind.ANSWER,
    if (chip == Chip.AI) AI_SETTINGS else emptyMap(),
)

/** Coder benchmark steps run solo (baseline) or while a talking model stays resident in :talker. */
fun pairCoderSteps(model: String, promptPath: String, aiName: String, tag: String, includeAnswer: Boolean): List<Step> {
    val base = listOf("-m", model, "-dev", aiName, "-t", "6", "-ngl", "99")
    val bench = base + listOf("-o", "jsonl", "-r", "1", "-fa", "1", "-lm", "none")
    val steps = mutableListOf(
        Step("read-$tag", "Coder reading ($tag)", Chip.AI, Tool.BENCH,
            bench + listOf("-p", "512,$LONG_PROMPT", "-n", "0"), 300, Step.Kind.READ, AI_SETTINGS),
        Step("write-$tag", "Coder writing ($tag)", Chip.AI, Tool.BENCH,
            bench + listOf("-p", "0", "-n", "64", "-d", "0,$LONG_PROMPT"), 300, Step.Kind.WRITE, AI_SETTINGS),
    )
    if (includeAnswer) {
        steps += Step("answer-$tag", "Coder password check ($tag)", Chip.AI, Tool.TALK,
            base + listOf("-f", promptPath, "-n", "12", "--temp", "0", "-c", "4096", "-no-cnv", "--no-display-prompt", "--simple-io"),
            180, Step.Kind.ANSWER, AI_SETTINGS)
    }
    return steps
}

/** Loads EmbeddingGemma 2 via llama-server --embeddings so Gemma 4 E2B can be tested beside it. */
fun embedderHoldStep(model: String, chip: Chip, deviceName: String, port: Int): Step = Step(
    "hold-embedder-${chip.name.lowercase()}",
    "Loading embedding model on ${chip.title.lowercase()}",
    chip,
    Tool.SERVER,
    listOf("-m", model, "-dev", deviceName) +
        (if (chip == Chip.PROCESSOR) emptyList() else listOf("-ngl", "99")) +
        listOf("--embeddings", "--host", "127.0.0.1", "--port", port.toString(),
            "-c", "2048", "-ub", "2048", "-np", "1", "-t", "4", "--no-webui", "--no-mmproj"),
    180,
    Step.Kind.ANSWER,
    if (chip == Chip.AI) AI_SETTINGS else emptyMap(),
)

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
