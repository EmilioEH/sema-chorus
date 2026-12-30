package com.emilioeh.semachorus.talk

import android.app.ActivityManager
import android.content.Context
import android.os.PowerManager
import com.emilioeh.semachorus.BuildConfig
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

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
 * A writes on the AI chip. When B has to check something, A is put away and B takes its turn. Both together leave the
 * Fold almost no memory: they fit, with 0.5 GB to spare, and then one answer took 150 seconds.
 */
class PhoneDuo(
    context: Context,
    scope: CoroutineScope,
    main: EngineSlot,
    private val writes: ModelStore,
    private val checks: ModelStore,
    private val alone: PhoneTalker,
) : Duo {
    private val prefs = context.getSharedPreferences("duo", Context.MODE_PRIVATE)
    private val chips = context.getSharedPreferences("chip", Context.MODE_PRIVATE)
    private val chip = Chip("${BuildConfig.VERSION_CODE} ${WRITER.file}", object : Chip.Notes {
        override fun get(key: String) = chips.getString(key, null)
        override fun set(key: String, value: String?) = chips.edit().putString(key, value).apply()
    })
    val meter = PhoneMeter(context, scope)
    override val writer = PhoneTalker(context, { if (writes.state.value == ModelState.Ready) writes.file to WRITER else null }, { chip }, scope, slot = main, chipPatienceMs = 120_000L, roleName = "writing")
    val waking: StateFlow<Boolean> = writer.waking

    val chosen = MutableStateFlow(prefs.getBoolean("two", false))
    override val on get() = chosen.value && writes.state.value == ModelState.Ready && checks.state.value == ModelState.Ready
    fun choose(on: Boolean) { prefs.edit().putBoolean("two", on).apply(); chosen.value = on; letGo(); alone.letGo() }
    fun letGo() = writer.letGo()
}
