package com.emilioeh.semachorus.work

import android.content.Context
import com.emilioeh.semachorus.BuildConfig
import com.emilioeh.semachorus.talk.CODER_MODELS
import com.emilioeh.semachorus.talk.Chip
import com.emilioeh.semachorus.talk.EngineSlot
import com.emilioeh.semachorus.talk.ModelFile
import com.emilioeh.semachorus.talk.ModelState
import com.emilioeh.semachorus.talk.ModelStore
import com.emilioeh.semachorus.talk.PhoneTalker
import com.emilioeh.semachorus.talk.QWEN_9B
import com.emilioeh.semachorus.talk.BENCH_MODELS
import com.emilioeh.semachorus.talk.SPARK
import com.emilioeh.semachorus.talk.Server
import com.emilioeh.semachorus.talk.Speed
import com.emilioeh.semachorus.talk.Thinker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** The on-device coding model, as Settings sees it. */
interface Coder {
    val catalog: List<ModelFile>
    val selected: StateFlow<ModelFile>
    val state: StateFlow<ModelState>
    val waking: StateFlow<Boolean>
    val speed: StateFlow<Speed?>
    val noChip: StateFlow<String?>
    val ready: Boolean
    fun select(model: ModelFile)
    fun download()
    fun delete()
    fun tryChip()
    fun recordSpeed(seconds: Double)
    fun letGo()
    /** The second model that changing a real app needs. Its own download, because small new apps do without it. */
    val second: ModelFile get() = SPARK
    val secondState: StateFlow<ModelState>
    fun downloadSecond()
    fun deleteSecond()
}

/** Manages the selectable coding model files and shares the single `:talker` EngineSlot with PhoneVoice. */
class PhoneCoder(
    private val context: Context,
    private val scope: CoroutineScope,
    private val slotOf: EngineSlot,
) : Coder {
    override val catalog: List<ModelFile> = CODER_MODELS
    private val prefs = context.getSharedPreferences("coder", Context.MODE_PRIVATE)
    private val chipPrefs = context.getSharedPreferences("chip", Context.MODE_PRIVATE)
    private fun chip(key: String) = Chip("${BuildConfig.VERSION_CODE} $key", object : Chip.Notes {
        override fun get(key: String) = chipPrefs.getString(key, null)
        override fun set(key: String, value: String?) = chipPrefs.edit().putString(key, value).apply()
    })
    /** The server is another program than the talker, so what is known about the chip is kept apart. */
    private val serverChips = BENCH_MODELS.associateBy({ it.file }, { chip("server ${it.file}") })
    private val stores = (catalog + SPARK).associateBy({ it.file }, { ModelStore(context, it, scope) })
    private val chips = (catalog + SPARK).associateBy({ it.file }, { chip(it.file) })

    private val initial = catalog.firstOrNull { it.file == prefs.getString("selected", null) } ?: QWEN_9B
    private val selectedFlow = MutableStateFlow(initial)
    override val selected: StateFlow<ModelFile> = selectedFlow

    private val stateFlow = MutableStateFlow<ModelState>(stores.getValue(initial.file).state.value)
    override val state: StateFlow<ModelState> = stateFlow
    private var stateWatch: Job? = null

    /** The 9B can also write what Sema says, so one download serves both. */
    fun store(model: ModelFile): ModelStore = stores.getValue(model.file)

    private fun currentStore(): ModelStore = stores.getValue(selectedFlow.value.file)
    private fun currentChip(): Chip = chips.getValue(selectedFlow.value.file)
    private fun currentReadyStore(): ModelStore? = currentStore().takeIf { it.state.value == ModelState.Ready }

    val talker = PhoneTalker(
        context = context,
        model = { currentReadyStore()?.let { it.file to it.model } },
        chipFor = { chips.getValue(it.file) },
        scope = scope,
        quiet = 2 * 60_000L,
        slot = slotOf,
        chipPatienceMs = 300_000L,
        roleName = "coding",
    )

    /** Answers the bench. Same chips, same place in memory, but with llama-server, because that is what the night shift was scored with. */
    val thinker = Thinker(context, scope, slotOf, { name -> stores[name]?.takeIf { it.state.value == ModelState.Ready }?.let { it.file to it.model } }, { serverChips.getValue(it.file) })
    /** The names of the models that a change to a real app still needs. */
    fun missingForBench() = BENCH_MODELS.filter { stores.getValue(it.file).state.value != ModelState.Ready }.map { it.name }
    override val secondState get() = stores.getValue(SPARK.file).state
    override fun downloadSecond() = stores.getValue(SPARK.file).download()
    override fun deleteSecond() { slotOf.letGo(); stores.getValue(SPARK.file).delete() }

    override val waking: StateFlow<Boolean> = talker.waking
    override val speed = MutableStateFlow<Speed?>(null)
    override val noChip = MutableStateFlow(currentChip().why)
    override val ready: Boolean get() = currentReadyStore() != null

    init {
        watchSelected()
    }

    private fun watchSelected() {
        stateWatch?.cancel()
        val s = currentStore()
        stateFlow.value = s.state.value
        noChip.value = currentChip().why
        stateWatch = scope.launch {
            s.state.collect { stateFlow.value = it }
        }
    }

    override fun select(model: ModelFile) {
        if (model !in catalog || model.file == selectedFlow.value.file) return
        talker.letGo()
        prefs.edit().putString("selected", model.file).apply()
        selectedFlow.value = model
        watchSelected()
    }

    override fun download() = currentStore().download()

    override fun delete() {
        talker.letGo()
        currentStore().delete()
    }

    override fun tryChip() {
        currentChip().tryAgain(); serverChips.values.forEach { it.tryAgain() }
        noChip.value = null
        talker.letGo()
    }

    override fun recordSpeed(seconds: Double) {
        noChip.value = currentChip().why
        talker.onChip.value?.let { on -> speed.value = Speed(seconds, on) }
    }

    override fun letGo() = talker.letGo()
}

/** Inert stub for Robolectric pictures and unit tests. */
class StillCoder(
    state: ModelState = ModelState.Missing,
    selected: ModelFile = QWEN_9B,
    speed: Speed? = null,
    noChip: String? = null,
) : Coder {
    override val catalog: List<ModelFile> = CODER_MODELS
    override val selected = MutableStateFlow(selected)
    override val state = MutableStateFlow(state)
    override val waking = MutableStateFlow(false)
    override val speed = MutableStateFlow(speed)
    override val noChip = MutableStateFlow(noChip)
    override val ready: Boolean get() = state.value == ModelState.Ready
    override fun select(model: ModelFile) { this.selected.value = model }
    override fun download() {}
    override fun delete() {}
    override fun tryChip() {}
    override fun recordSpeed(seconds: Double) {}
    override val secondState = MutableStateFlow<ModelState>(ModelState.Missing)
    override fun downloadSecond() {}
    override fun deleteSecond() {}
    override fun letGo() {}
}
