package com.emilioeh.semachorus.talk

import android.content.Context
import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.ai.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.*

/** How the last answer was made, so you can see what your phone does with the model. */
data class Speed(val seconds: Double, val chip: Boolean)

/** The model Sema talks with, as the screens see it. */
interface Voice {
    /** The one the app wants. */
    val model: ModelFile
    val state: StateFlow<ModelState>
    /** The one that was here before [model], while its file is still on the phone. */
    val old: StateFlow<ModelFile?>
    /** The new model gave its first real answer, so the old one can go. False again when you want to keep it. */
    val offerToDelete: StateFlow<Boolean>
    /** The model is being loaded into memory. */
    val waking: StateFlow<Boolean>
    val speed: StateFlow<Speed?>
    /** Why the AI chip isn't used. Null when it is, or when nobody knows yet. */
    val noChip: StateFlow<String?>
    fun download()
    fun delete()
    fun deleteOld()
    fun keepOld()
    fun tryChip()
    /** You started typing, so an answer will be needed soon. */
    fun wake()
    fun letGo()

    // ---- two voices: A writes, B checks ----
    /** The one that writes when two voices share the talking. */
    val writer: ModelFile get() = WRITER
    val writerState: StateFlow<ModelState>
    /** You chose "A writes, B checks". Without both models Sema still talks with B alone. */
    val two: StateFlow<Boolean>
    /** What the phone said to keeping both loaded. */
    val pair: StateFlow<Both>
    val meter: StateFlow<Meter>
    fun setTwo(on: Boolean)
    fun downloadWriter()
    fun stopWriter()
    fun tryBothAgain()
}

/** Whether both models fit next to each other. Null until it was tried. */
data class Both(val fits: Boolean? = null, val why: String? = null, val trying: Boolean = false)

/** The phone while Sema thinks. Sizes in bytes. */
data class Meter(val free: Long = 0, val lowest: Long = 0, val total: Long = 0, /** 0 is cool, 3 and up is hot. */ val heat: Int = 0) {
    val heatSays get() = listOf("cool", "a little warm", "warm", "hot", "very hot", "far too hot", "about to switch off").getOrElse(heat) { "unknown" }
}

/** The model that answers right now: the new one, or else the one before it. */
fun Voice.talks(state: ModelState, old: ModelFile?) = if (state == ModelState.Ready) model else old

class PhoneVoice(context: Context, scope: CoroutineScope, slot: EngineSlot = EngineSlot(context, scope), private val writes: ModelStore = ModelStore(context, QWEN_9B, scope)) : Voice {
    private val store = ModelStore(context, GEMMA, scope)
    private val before = ModelStore(context, OLD_GEMMA, scope).also { if (it.state.value != ModelState.Ready) it.delete() } // nobody waits for the old one anymore
    private val prefs = context.getSharedPreferences("chip", Context.MODE_PRIVATE)
    private val chip = Chip("${BuildConfig.VERSION_CODE} ${GEMMA.file}", object : Chip.Notes {
        override fun get(key: String) = prefs.getString(key, null)
        override fun set(key: String, value: String?) = prefs.edit().putString(key, value).apply()
    })
    private fun now() = if (store.state.value == ModelState.Ready) store else before.takeIf { it.state.value == ModelState.Ready }
    val talker = PhoneTalker(context, { now()?.let { it.file to it.model } }, { chip }, scope, slot = slot)
    val duo = PhoneDuo(context, scope, slot, writes, store, talker)
    override val writerState = writes.state
    override val two = duo.chosen
    override val pair = duo.pair
    override val meter = duo.meter.now
    override fun setTwo(on: Boolean) = duo.choose(on)
    override fun downloadWriter() = writes.download()
    override fun stopWriter() = writes.delete()
    override fun tryBothAgain() = duo.tryAgain()
    override val model = GEMMA
    override val state = store.state
    override val old = MutableStateFlow(OLD_GEMMA.takeIf { before.state.value == ModelState.Ready })
    override val offerToDelete = MutableStateFlow(false)
    override val waking: StateFlow<Boolean> = combine(talker.waking, duo.waking) { a, b -> a || b }.stateIn(scope, SharingStarted.Eagerly, false)
    override val speed = MutableStateFlow<Speed?>(null)
    override val noChip = MutableStateFlow(chip.why)
    val ready get() = now() != null

    override fun download() = store.download()
    override fun delete() { duo.letGo(); talker.letGo(); store.delete() }
    override fun deleteOld() { if (now() === before) talker.letGo(); before.delete(); old.value = null; offerToDelete.value = false }
    override fun keepOld() { prefs.edit().putBoolean("keep old", true).apply(); offerToDelete.value = false }
    override fun tryChip() { chip.tryAgain(); noChip.value = null; talker.letGo() }
    override fun wake() { if (duo.on) duo.wake() else if (ready) talker.wake() }
    override fun letGo() { duo.letGo(); talker.letGo() }

    /** The same brain, with a stopwatch. Answers that needed no model don't count. */
    fun timed(brain: Brain): Brain = object : Brain by brain {
        override suspend fun reply(said: Msg, world: World): Reply {
            val calls = talker.calls; val began = System.nanoTime()
            return duo.meter.watch { brain.reply(said, world) }.also {
                noChip.value = chip.why
                if (talker.calls > calls) {
                    talker.onChip.value?.let { on -> speed.value = Speed((System.nanoTime() - began) / 1e9, on) }
                    if (old.value != null && now() === store && !prefs.getBoolean("keep old", false)) offerToDelete.value = true
                }
            }
        }
    }
}

/** Stands still. For pictures and tests. */
class StillVoice(state: ModelState = ModelState.Missing, waking: Boolean = false, old: Boolean = false, offer: Boolean = false, speed: Speed? = null, noChip: String? = null, two: Boolean = false, writer: ModelState = ModelState.Missing, pair: Both = Both(), meter: Meter = Meter()) : Voice {
    override val writerState = MutableStateFlow(writer)
    override val two = MutableStateFlow(two)
    override val pair = MutableStateFlow(pair)
    override val meter = MutableStateFlow(meter)
    override fun setTwo(on: Boolean) { two.value = on }
    override fun downloadWriter() {}
    override fun stopWriter() {}
    override fun tryBothAgain() {}
    override val model = GEMMA
    override val state = MutableStateFlow(state)
    override val old = MutableStateFlow(OLD_GEMMA.takeIf { old })
    override val offerToDelete = MutableStateFlow(offer)
    override val waking = MutableStateFlow(waking)
    override val speed = MutableStateFlow(speed)
    override val noChip = MutableStateFlow(noChip)
    override fun download() {}
    override fun delete() {}
    override fun deleteOld() {}
    override fun keepOld() {}
    override fun tryChip() {}
    override fun wake() {}
    override fun letGo() {}
}
