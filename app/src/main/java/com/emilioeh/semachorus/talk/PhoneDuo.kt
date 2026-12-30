package com.emilioeh.semachorus.talk

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.PowerManager
import com.emilioeh.semachorus.BuildConfig
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Free memory and heat, looked at a few times a second while Sema thinks. */
class PhoneMeter(context: Context, private val scope: CoroutineScope) {
    private val memory = context.getSystemService(ActivityManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val seen = MutableStateFlow(Meter())
    val now: StateFlow<Meter> = seen
    init { look() }

    fun look() {
        val m = ActivityManager.MemoryInfo().also { memory.getMemoryInfo(it) }
        seen.value = Meter(m.availMem, if (seen.value.lowest == 0L) m.availMem else minOf(seen.value.lowest, m.availMem), m.totalMem, runCatching { power.currentThermalStatus }.getOrDefault(0))
    }

    suspend fun <T> watch(work: suspend () -> T): T {
        val looking = scope.launch(Dispatchers.Default) { while (true) { look(); delay(300) } }
        try { return work() } finally { looking.cancel(); look() }
    }
}

/**
 * Two voices on one phone. A writes on the AI chip. B decides on the processor when both are loaded, or takes its turn
 * on the chip after A was put away. Both together need about as much memory as the Fold has, so it is tried once, in
 * processes that Android closes before it closes the app, and what came out is kept.
 */
class PhoneDuo(
    private val context: Context,
    private val scope: CoroutineScope,
    private val main: EngineSlot,
    private val writes: ModelStore,
    private val checks: ModelStore,
    private val alone: PhoneTalker,
) : Duo {
    private val prefs = context.getSharedPreferences("duo", Context.MODE_PRIVATE)
    private val chips = context.getSharedPreferences("chip", Context.MODE_PRIVATE)
    private fun chip(name: String) = Chip("${BuildConfig.VERSION_CODE} $name", object : Chip.Notes {
        override fun get(key: String) = chips.getString(key, null)
        override fun set(key: String, value: String?) = chips.edit().putString(key, value).apply()
    })
    private val key = "both ${BuildConfig.VERSION_CODE}"
    val meter = PhoneMeter(context, scope)
    private val second = EngineSlot(context, scope, SecondTalkService::class.java)
    init { main.other = second; second.main = main }

    // Taking turns: one process, and A has it first.
    private val turnChip = chip(WRITER.file); private val pairChip = chip("beside ${WRITER.file}"); private val noChip = chip("beside ${GEMMA.file}")
    private fun file(store: ModelStore, as_: ModelFile) = if (store.state.value == ModelState.Ready) store.file to as_ else null
    private val writerAlone = PhoneTalker(context, { file(writes, WRITER) }, { turnChip }, scope, slot = main, chipPatienceMs = 120_000L, roleName = "writing")
    private val writerBeside = PhoneTalker(context, { file(writes, WRITER.copy(beside = true)) }, { pairChip }, scope, slot = second, chipPatienceMs = 90_000L, roleName = "writing", once = true)
    private val checkerBeside = PhoneTalker(context, { file(checks, GEMMA.copy(chip = false, beside = true)) }, { noChip }, scope, slot = main, roleName = "checking", once = true)

    /** One of the pair is being loaded. */
    val waking: Flow<Boolean> = combine(writerAlone.waking, writerBeside.waking, checkerBeside.waking) { a, b, c -> a || b || c }

    val chosen = MutableStateFlow(prefs.getBoolean("two", false))
    val pair = MutableStateFlow(when (val was = prefs.getString(key, null)) {
        null -> Both(); "fits" -> Both(true)
        // It was trying when the app went away. Trying again could end the same way.
        "trying" -> Both(false, "the phone closed the app while it tried").also { keep(it) }
        else -> Both(false, was)
    })
    private fun keep(p: Both) = prefs.edit().putString(key, if (p.fits == true) "fits" else p.why ?: "it didn't work").commit()

    override val on get() = chosen.value && writes.state.value == ModelState.Ready && checks.state.value == ModelState.Ready
    fun choose(on: Boolean) { prefs.edit().putBoolean("two", on).apply(); chosen.value = on; letGo(); alone.letGo() }
    fun tryAgain() { prefs.edit().remove(key).apply(); pairChip.tryAgain(); pair.value = Both(); letGo() }
    fun letGo() { writerAlone.letGo(); writerBeside.letGo(); checkerBeside.letGo() }

    override fun writer(together: Boolean): Talker = if (together) writerBeside else writerAlone
    override fun checker(together: Boolean): Talker = if (together) checkerBeside else alone

    /** You started typing. */
    fun wake() { scope.launch { runCatching { if (together()) { writerBeside.wake(); checkerBeside.wake() } else writerAlone.wake() } } }

    private val one = Mutex()
    override suspend fun together(): Boolean = if (main.heavy) false else pair.value.fits ?: one.withLock { pair.value.fits ?: attempt() }

    private suspend fun attempt(): Boolean {
        prefs.edit().putString(key, "trying").commit()
        pair.value = Both(trying = true)
        val from = System.currentTimeMillis()
        val done = try {
            meter.watch {
                withTimeoutOrNull(300_000) {
                    runCatching {
                        main.turn.withLock { main.letGo() }
                        val qwen = Drafts.qwen(QUESTION); val limit = 60_000L
                        // A first, because it needs the most. Then B, and then both once more, because the kill often comes a moment later.
                        check(right(writerBeside.choose(qwen, "ABCD"))) { "the writing model got a test question wrong" }
                        check(right(checkerBeside.choose(QUESTION, "ABCD"))) { "the checking model got a test question wrong" }
                        delay(2_000)
                        val t = System.nanoTime()
                        writerBeside.say(qwen, 12); checkerBeside.choose("$QUESTION ", "ABCD")
                        check((System.nanoTime() - t) / 1_000_000 < limit) { "both fit, but they got too slow" }
                    }
                } ?: Result.failure(IllegalStateException("it took longer than five minutes"))
            }
        } catch (e: CancellationException) { prefs.edit().remove(key).commit(); pair.value = Both(); throw e }
        val result = if (done.isSuccess) Both(true) else Both(false, killed(from) ?: done.exceptionOrNull()?.let { it.cause?.message ?: it.message } ?: "it didn't work")
        keep(result); pair.value = result
        if (result.fits != true) letGo()
        return result.fits == true
    }

    override suspend fun fellApart(why: String) {
        // The coder took the memory. That says nothing about the two voices.
        if (main.heavy) { writerBeside.letGo(); return }
        val p = Both(false, killed(System.currentTimeMillis() - 120_000) ?: why)
        keep(p); pair.value = p; letGo()
    }

    /** Android writes down why it closed a process. */
    private fun killed(since: Long): String? = runCatching {
        context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(context.packageName, 0, 8)
            .firstOrNull { it.timestamp >= since && (it.processName.endsWith(":talker") || it.processName.endsWith(":writer")) && it.reason == ApplicationExitInfo.REASON_LOW_MEMORY }
            ?.let { "Android closed one to free memory, with ${gb(meter.now.value.lowest)} left at the lowest" }
    }.getOrNull()

    private fun right(likely: List<Float>) = likely.size == 4 && likely.none { it.isNaN() } && likely.indices.maxBy { likely[it] } == 2
    private companion object { val QUESTION = Prompts.turn("user", "Which one is a fruit?\nA. A chair\nB. A river\nC. An apple\nD. A cloud\nAnswer with one letter.") + Prompts.ANSWER }
}
