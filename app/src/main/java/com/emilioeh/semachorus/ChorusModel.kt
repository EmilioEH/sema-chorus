package com.emilioeh.semachorus

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.emilioeh.semachorus.ai.Brain
import com.emilioeh.semachorus.ai.GemmaBrain
import com.emilioeh.semachorus.ai.SampleBrain
import com.emilioeh.semachorus.ai.SampleWorld
import com.emilioeh.semachorus.talk.PhoneVoice
import com.emilioeh.semachorus.talk.Voice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
enum class Tab(val label: String) { NOW("Now"), PLAN("Plan"), NOTES("Notes") }

/** Where you are. The first place is one of the three pages; anything opened on top of it follows. */
@Serializable
sealed interface Place {
    @Serializable data object Sema : Place
    @Serializable data object Inbox : Place
    @Serializable data object Projects : Place
    @Serializable data class InProject(val id: String, val tab: Tab = Tab.NOW) : Place
    @Serializable data class Review(val itemId: Int) : Place
    @Serializable data class TryBuild(val itemId: Int) : Place
    @Serializable data object NewProject : Place
    @Serializable data object Options : Place
}

/** Your place and anything half typed. It lives outside the screens, so folding the phone can't lose it. */
@Serializable
data class Here(
    val places: List<Place> = listOf(Place.Sema),
    val chat: Boolean = false,
    val chatTall: Boolean = false,
    val drafts: Map<String, String> = emptyMap(),
) {
    val top get() = places.last()
    val base get() = places.first()
    /** The chat slides up over a build or a project. The Sema page is the chat itself. */
    val hasChat get() = top is Place.InProject || top is Place.Review
}

@Serializable
private data class Saved(val world: World, val here: Here)

class ChorusModel(app: Application, brain: Brain?, start: World?, private val file: File?, still: Voice? = null) : AndroidViewModel(app) {
    constructor(app: Application) : this(app, null, null, File(app.filesDir, "sema.json"))

    private val phone = if (still == null) PhoneVoice(app, viewModelScope) else null
    val voice: Voice = still ?: phone!!

    private val json = Json { ignoreUnknownKeys = true }
    private val saved = file?.takeIf { it.exists() }?.let { runCatching { json.decodeFromString<Saved>(it.readText()) }.getOrNull() }

    val director = Director(viewModelScope, brain ?: phone?.let { it.timed(GemmaBrain(it.talker, SampleBrain(), { it.ready })) } ?: SampleBrain(), start ?: saved?.world ?: World())
    val world = director.world
    var here by mutableStateOf(saved?.here ?: Here())

    /** The last thing you did, for a few seconds. */
    var undo by mutableStateOf<Pair<String, World>?>(null)
        private set
    private var forget: Job? = null

    init {
        if (file != null) viewModelScope.launch {
            combine(world, snapshotFlow { here }) { w, h -> Saved(w, h) }.collectLatest {
                delay(250)
                withContext(Dispatchers.IO) {
                    val fresh = File(file.path + ".new")
                    fresh.writeText(json.encodeToString(Saved.serializer(), it))
                    fresh.renameTo(file)
                }
            }
        }
    }

    override fun onCleared() { voice.letGo() }

    // ---- places ----

    fun open(place: Place) {
        here = when (place) {
            Place.Sema, Place.Inbox, Place.Projects -> here.copy(places = listOf(place), chat = false, chatTall = false)
            is Place.InProject -> here.copy(places = listOf(Place.Projects, place))
            else -> here.copy(places = here.places.filter { it::class != place::class } + place)
        }
    }

    /** From an Inbox row on the open screen: swaps the review beside the list. */
    fun review(itemId: Int) = open(Place.Review(itemId))

    val canGoBack get() = here.places.size > 1 || here.base != Place.Sema
    fun back() {
        here = when {
            here.chat && here.hasChat -> here.copy(chat = false, chatTall = false)
            here.places.size > 1 -> here.copy(places = here.places.dropLast(1))
            else -> here.copy(places = listOf(Place.Sema))
        }
    }

    // ---- the bar ----

    val openItem get() = here.places.filterIsInstance<Place.Review>().lastOrNull()?.itemId
    val chatProject get() = world.value.item(openItem)?.projectId ?: here.places.filterIsInstance<Place.InProject>().lastOrNull()?.id

    fun draft(key: String) = here.drafts[key] ?: ""
    fun type(key: String, text: String) {
        // Loading the model takes a few seconds, so it starts with your first letter.
        if (text.isNotEmpty() && draft(key).isEmpty() && !key.startsWith("new.") && director.busy.value != Busy.WORKING) voice.wake()
        here = here.copy(drafts = if (text.isEmpty()) here.drafts - key else here.drafts + (key to text)) }

    fun showChat(on: Boolean, tall: Boolean = false) { here = here.copy(chat = on, chatTall = on && tall) }

    fun send(key: String) {
        val text = draft(key)
        if (text.isBlank()) return
        type(key, "")
        settle()
        director.say(text, chatProject, openItem)
        if (here.hasChat) showChat(true, here.chatTall)
    }

    fun chip(msg: Msg, text: String) { settle(); director.say(text, msg.projectId, openItem, msg.id) }

    // ---- things you can take back ----

    fun act(says: String, action: () -> Unit) {
        val before = world.value
        action()
        undo = says to before
        forget?.cancel()
        forget = viewModelScope.launch { delay(10_000); undo = null }
    }
    fun takeBack() { undo?.let { director.replace(it.second) }; settle() }
    private fun settle() { forget?.cancel(); undo = null }

    // ---- starting ----

    fun startWithSamples() { settle(); director.replace(SampleWorld.make(System.currentTimeMillis()).copy(settings = world.value.settings)); here = Here() }
    fun startEmpty() { settle(); director.replace(World(welcomed = true, settings = world.value.settings)); here = Here() }
    fun startOver() { settle(); director.replace(World(settings = world.value.settings)); here = Here() }
}
