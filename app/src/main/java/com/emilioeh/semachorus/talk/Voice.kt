package com.emilioeh.semachorus.talk

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The model Sema talks with, as the screens see it. */
interface Voice {
    val model: ModelFile
    val state: StateFlow<ModelState>
    /** The model is being loaded into memory. */
    val waking: StateFlow<Boolean>
    fun download()
    fun delete()
    /** You started typing, so an answer will be needed soon. */
    fun wake()
    fun letGo()
}

class PhoneVoice(context: Context, scope: CoroutineScope) : Voice {
    private val store = ModelStore(context, GEMMA, scope)
    val talker = PhoneTalker(context, store.file, scope)
    override val model = GEMMA
    override val state = store.state
    override val waking = talker.waking
    val ready get() = state.value == ModelState.Ready
    override fun download() = store.download()
    override fun delete() { talker.letGo(); store.delete() }
    override fun wake() { if (ready) talker.wake() }
    override fun letGo() = talker.letGo()
}

/** Stands still. For pictures and tests. */
class StillVoice(state: ModelState = ModelState.Missing, waking: Boolean = false) : Voice {
    override val model = GEMMA
    override val state = MutableStateFlow(state)
    override val waking = MutableStateFlow(waking)
    override fun download() {}
    override fun delete() {}
    override fun wake() {}
    override fun letGo() {}
}
