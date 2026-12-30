package com.emilioeh.semachorus

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.emilioeh.semachorus.ai.Brain
import com.emilioeh.semachorus.ai.CoderBrain
import com.emilioeh.semachorus.ai.GemmaBrain
import com.emilioeh.semachorus.ai.SampleBrain
import com.emilioeh.semachorus.ai.SampleWorld
import com.emilioeh.semachorus.talk.EngineSlot
import com.emilioeh.semachorus.talk.PhoneVoice
import com.emilioeh.semachorus.talk.Voice
import com.emilioeh.semachorus.work.Coder
import com.emilioeh.semachorus.work.GitHubClient
import com.emilioeh.semachorus.work.GitHubRepo
import com.emilioeh.semachorus.work.KeystoreTokenStore
import com.emilioeh.semachorus.work.MemoryTokenStore
import com.emilioeh.semachorus.work.MergeResult
import com.emilioeh.semachorus.work.PhoneCoder
import com.emilioeh.semachorus.work.PhoneHealth
import com.emilioeh.semachorus.work.SecretScrubber
import com.emilioeh.semachorus.work.StillCoder
import com.emilioeh.semachorus.work.TokenStore
import com.emilioeh.semachorus.work.WorkService
import com.emilioeh.semachorus.work.Workspace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

sealed interface GitHubState {
    data object Disconnected : GitHubState
    data object Checking : GitHubState
    data class Connected(val login: String, val repos: List<GitHubRepo>) : GitHubState
    data class Error(val message: String) : GitHubState
}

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

class ChorusModel(
    app: Application,
    brain: Brain?,
    start: World?,
    private val file: File?,
    still: Voice? = null,
    tokenStoreOverride: TokenStore? = null,
    githubClientOverride: GitHubClient? = null,
    coderOverride: Coder? = null,
) : AndroidViewModel(app) {
    constructor(app: Application) : this(app, null, null, File(app.filesDir, "sema.json"))

    private val engineSlot = if (still == null) EngineSlot(app, viewModelScope) else null
    private val phone = if (still == null) PhoneVoice(app, viewModelScope, engineSlot!!) else null
    val voice: Voice = still ?: phone!!
    private val phoneCoder = if (still == null && coderOverride == null) PhoneCoder(app, viewModelScope, engineSlot!!) else null
    val coder: Coder = coderOverride ?: phoneCoder ?: StillCoder()

    private val tokenStore: TokenStore = tokenStoreOverride
        ?: if (file != null && still == null) runCatching { KeystoreTokenStore(app) }.getOrElse { MemoryTokenStore() }
        else MemoryTokenStore()
    val github = githubClientOverride ?: GitHubClient(tokenProvider = { tokenStore.get() })
    val workspacesDir = File(app.filesDir, "workspaces")
    private val githubState = MutableStateFlow<GitHubState>(GitHubState.Disconnected)
    val gitHubState: StateFlow<GitHubState> = githubState

    private val phoneHealth = if (file != null && still == null) PhoneHealth(app) else null
    private val json = Json { ignoreUnknownKeys = true }
    private val saved = file?.takeIf { it.exists() }?.let { runCatching { json.decodeFromString<Saved>(it.readText()) }.getOrNull() }

    private val wiredBrain: Brain = brain ?: run {
        val sample = SampleBrain()
        val codingDelegate: Brain = if (phoneCoder != null) {
            CoderBrain(
                talker = phoneCoder.talker,
                workspacesDir = workspacesDir,
                github = github,
                hasGitHubToken = { tokenStore.hasToken() },
                defaultBranchOf = { repoFull ->
                    (githubState.value as? GitHubState.Connected)?.repos?.firstOrNull { it.fullName == repoFull }?.defaultBranch ?: "main"
                },
                ready = { phoneCoder.ready },
                fallback = sample,
                onSpeed = { phoneCoder.recordSpeed(it) },
            )
        } else {
            sample
        }
        phone?.let {
            it.timed(GemmaBrain(it.talker, codingDelegate, { it.ready }, realCoding = { phoneCoder?.ready == true }))
        } ?: codingDelegate
    }

    val director = Director(viewModelScope, wiredBrain, start ?: saved?.world ?: World())
    val world = director.world
    val effectiveTrouble: StateFlow<Trouble> = if (phoneHealth != null) {
        combine(world, phoneHealth.trouble) { w, real ->
            Trouble(
                hot = w.trouble.hot || real.hot,
                lowBattery = w.trouble.lowBattery || real.lowBattery,
                offline = w.trouble.offline || real.offline,
                stickNext = w.trouble.stickNext,
            )
        }.stateIn(viewModelScope, SharingStarted.Eagerly, world.value.trouble)
    } else {
        combine(world, MutableStateFlow(Trouble())) { w, _ -> w.trouble }
            .stateIn(viewModelScope, SharingStarted.Eagerly, world.value.trouble)
    }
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
        if (phoneHealth != null) {
            phoneHealth.start()
            WorkService.onTimeoutCallback = {
                director.world.value.jobs.filter { it.working && !it.paused }.forEach { director.pause(it.id, true) }
            }
            viewModelScope.launch {
                director.busy.collectLatest { busy ->
                    val active = director.world.value.jobs.firstOrNull { it.working && !it.paused }
                    WorkService.sync(
                        app,
                        working = busy == Busy.WORKING,
                        title = active?.title ?: "Sema is working",
                        detail = "Running on this phone",
                    )
                }
            }
        }
        if (still == null && tokenStore.hasToken()) refreshGitHubRepos()
    }

    override fun onCleared() {
        phoneHealth?.stop()
        WorkService.onTimeoutCallback = null
        coder.letGo()
        voice.letGo()
    }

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

    // ---- GitHub ----

    fun connectGitHub(token: String) {
        val clean = token.trim()
        if (clean.isEmpty()) {
            githubState.value = GitHubState.Error("Paste a GitHub token first.")
            return
        }
        githubState.value = GitHubState.Checking
        viewModelScope.launch {
            runCatching {
                tokenStore.set(clean)
                val user = github.me()
                val repos = github.repos(50)
                GitHubState.Connected(user.login, repos)
            }.onSuccess {
                githubState.value = it
            }.onFailure { err ->
                tokenStore.set(null)
                githubState.value = GitHubState.Error(SecretScrubber.scrub(err.message ?: "Could not connect to GitHub.", clean))
            }
        }
    }

    fun refreshGitHubRepos() {
        if (!tokenStore.hasToken()) {
            githubState.value = GitHubState.Disconnected
            return
        }
        githubState.value = GitHubState.Checking
        viewModelScope.launch {
            runCatching {
                val user = github.me()
                val repos = github.repos(50)
                GitHubState.Connected(user.login, repos)
            }.onSuccess {
                githubState.value = it
            }.onFailure { err ->
                githubState.value = GitHubState.Error(SecretScrubber.scrub(err.message ?: "Could not reach GitHub.", tokenStore.get()))
            }
        }
    }

    fun disconnectGitHub() {
        tokenStore.set(null)
        githubState.value = GitHubState.Disconnected
    }

    /** Merges a real GitHub PR (or publishes a new local web app) when keeping a real build; delegates directly for samples. */
    fun keepBuild(itemId: Int, onDone: (String?) -> Unit = {}) {
        val item = world.value.item(itemId) ?: return
        val job = world.value.job(item.jobId) ?: return
        val project = world.value.project(item.projectId)
        if (!item.realBuild || !tokenStore.hasToken()) {
            director.keep(itemId)
            onDone(null)
            return
        }
        val repoFull = project?.repo
        val branch = job.branch
        val baseSha = job.baseSha
        val prNumber = job.prNumber
        if (repoFull == null || branch == null || baseSha == null || prNumber == null) {
            director.keep(itemId)
            job.workspaceId?.let { runCatching { Workspace(File(workspacesDir, it)).clean() } }
            onDone(null)
            return
        }
        val owner = repoFull.substringBefore('/')
        val repo = repoFull.substringAfter('/')
        val defaultBranch = (gitHubState.value as? GitHubState.Connected)?.repos?.firstOrNull { it.fullName == repoFull }?.defaultBranch ?: "main"
        viewModelScope.launch {
            when (val res = github.squashMerge(owner, repo, prNumber, baseSha, defaultBranch, branch, job.title)) {
                is MergeResult.Merged -> {
                    director.keep(itemId)
                    job.workspaceId?.let { runCatching { Workspace(File(workspacesDir, it)).clean() } }
                    onDone(null)
                }
                MergeResult.MainMoved -> onDone("Main moved on GitHub while this ran. Pull the latest version and try again.")
                is MergeResult.Failed -> onDone("Could not merge on GitHub: ${SecretScrubber.scrub(res.reason, tokenStore.get())}")
            }
        }
    }

    /** Deletes any chorus/ branch and local workspace when throwing away a real build; delegates directly for samples. */
    fun dropBuild(itemId: Int) {
        val item = world.value.item(itemId) ?: return
        val job = world.value.job(item.jobId) ?: return
        val project = world.value.project(item.projectId)
        director.drop(itemId)
        if (item.realBuild) {
            job.workspaceId?.let { wsId -> viewModelScope.launch(Dispatchers.IO) { runCatching { Workspace(File(workspacesDir, wsId)).clean() } } }
            val repoFull = project?.repo
            val branch = job.branch
            if (repoFull != null && branch != null && branch.startsWith("chorus/") && tokenStore.hasToken()) {
                val owner = repoFull.substringBefore('/')
                val repo = repoFull.substringAfter('/')
                viewModelScope.launch { runCatching { github.deleteBranch(owner, repo, branch) } }
            }
        }
    }

    // ---- starting ----

    fun startWithSamples() { settle(); director.replace(SampleWorld.make(System.currentTimeMillis()).copy(settings = world.value.settings)); here = Here() }
    fun startEmpty() { settle(); director.replace(World(welcomed = true, settings = world.value.settings)); here = Here() }
    fun startOver() { settle(); director.replace(World(settings = world.value.settings)); here = Here() }
}
