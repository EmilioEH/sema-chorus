package com.emilioeh.semachorus

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.emilioeh.semachorus.ai.BenchBrain
import com.emilioeh.semachorus.ai.BenchPlace
import com.emilioeh.semachorus.ai.Brain
import com.emilioeh.semachorus.ai.CoderBrain
import com.emilioeh.semachorus.ai.GemmaBrain
import com.emilioeh.semachorus.ai.SampleBrain
import com.emilioeh.semachorus.ai.SampleWorld
import com.emilioeh.semachorus.talk.EngineSlot
import com.emilioeh.semachorus.talk.OpenMeteo
import com.emilioeh.semachorus.talk.LiveGitHubStatus
import com.emilioeh.semachorus.talk.Looks
import com.emilioeh.semachorus.talk.ModelState
import com.emilioeh.semachorus.talk.PhoneVoice
import com.emilioeh.semachorus.talk.QWEN_9B
import com.emilioeh.semachorus.talk.Transcript
import com.emilioeh.semachorus.talk.Voice
import com.emilioeh.semachorus.work.BenchJob
import com.emilioeh.semachorus.work.Coder
import com.emilioeh.semachorus.work.FileChange
import com.emilioeh.semachorus.work.GitHubDoor
import com.emilioeh.semachorus.work.GitHubClient
import com.emilioeh.semachorus.work.GitHubRepo
import com.emilioeh.semachorus.work.KeystoreTokenStore
import com.emilioeh.semachorus.work.MemoryTokenStore
import com.emilioeh.semachorus.work.MergeResult
import com.emilioeh.semachorus.work.PhoneCoder
import com.emilioeh.semachorus.work.PhoneHealth
import com.emilioeh.semachorus.work.PhonePageCheck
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
    /** What Sema looked into for you, or an answer you saved. */
    @Serializable data class Notes(val id: Int) : Place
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
    private val phoneCoder = if (still == null && coderOverride == null) PhoneCoder(app, viewModelScope, engineSlot!!) else null
    private val phone = if (still == null) (phoneCoder?.let { PhoneVoice(app, viewModelScope, engineSlot!!, it.store(QWEN_9B)) } ?: PhoneVoice(app, viewModelScope, engineSlot!!)) else null
    val voice: Voice = still ?: phone!!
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

    /** It asks before the first search, so only a no counts as a no. */
    private fun online() = director.world.value.settings.online != false
    /** The words Sema is searching for right now. */
    val lookingUp = MutableStateFlow<String?>(null)
    /** The answer so far, while Sema writes it. */
    val saying = MutableStateFlow<String?>(null)
    /** What Sema is doing for this answer, step by step. */
    val doing = MutableStateFlow<List<Did>>(emptyList())

    /** What GitHub's computer is doing for a change to one of your apps, or null when none is under way. */
    val bench = MutableStateFlow<com.emilioeh.semachorus.work.BenchNews?>(null)
    /** The bench is a repository of yours with this name. It only works for the apps that it lists. */
    private suspend fun benchFor(app: String, branch: String): BenchPlace? {
        if (!tokenStore.hasToken()) return null
        val owner = (githubState.value as? GitHubState.Connected)?.login ?: github.me().login
        val door = GitHubDoor(github, owner, BENCH_REPO, branch)
        return try { if (!door.knows(app, "main")) null else object : BenchPlace { override val door = door; override suspend fun open(job: BenchJob) = door.open(job, "main") } }
        catch (e: com.emilioeh.semachorus.work.GitHubException) { if (e.statusCode == 404) null else throw e }
    }

    /** Without a bench there is nothing to set up for changing your own apps, so Settings doesn't bring it up. */
    val hasBench = MutableStateFlow(false)
    init { viewModelScope.launch { githubState.collect { on -> if (on is GitHubState.Connected) hasBench.value = on.repos.any { it.fullName.equals("${on.login}/$BENCH_REPO", true) } else if (on is GitHubState.Disconnected) hasBench.value = false } } }

    private var looked = 0L
    /** You opened the app again, maybe because a plan is ready. */
    fun cameBack() {
        val on = githubState.value as? GitHubState.Connected ?: return
        if (System.currentTimeMillis() - looked > 60_000) viewModelScope.launch { lookForPlans(on.login, on.repos) }
    }

    /** Looks for plans that another AI left for Sema. No bench, no plans, and nothing to say about it. */
    private suspend fun lookForPlans(owner: String, repos: List<GitHubRepo>) {
        if (repos.none { it.fullName.equals("$owner/$BENCH_REPO", true) }) return
        looked = System.currentTimeMillis()
        runCatching { GitHubDoor(github, owner, BENCH_REPO, "chorus/bench-look").handed("main", world.value.jobs.mapNotNull { it.handedAs }.toSet()) }.getOrNull()?.filter { p -> repos.any { it.fullName.equals(p.app, true) } }?.forEach { director.handed(it) }
    }

    private fun able() = Able(phoneCoder?.ready == true, tokenStore.hasToken(), online = online())

    private val wiredBrain: Brain = brain ?: run {
        val sample = SampleBrain()
        val codingDelegate: Brain = if (phoneCoder != null) {
            val small = CoderBrain(
                talker = phoneCoder.talker,
                workspacesDir = workspacesDir,
                github = github,
                hasGitHubToken = { tokenStore.hasToken() },
                defaultBranchOf = ::defaultBranch,
                ready = { phoneCoder.ready },
                fallback = sample,
                onSpeed = { phoneCoder.recordSpeed(it) },
                pageCheck = PhonePageCheck(app),
            )
            BenchBrain(small, ::benchFor, phoneCoder::missingForBench, com.emilioeh.semachorus.talk.BENCH_MODELS.map { it.file }, phoneCoder.thinker::answer, { phoneCoder.thinker.holds }, { phoneHealth?.trouble?.value ?: Trouble() },
                { e -> (e as? com.emilioeh.semachorus.talk.Server.Refused)?.let { if (it.code == 400 && "context" in it.message.orEmpty()) "too long" else "the model turned it down (${it.code}): ${it.message}" } }, workspacesDir, news = { bench.value = it })
        } else {
            sample
        }
        phone?.let {
            it.timed(GemmaBrain(it.talker, codingDelegate, { it.ready }, can = ::able, look = Looks(), looking = { lookingUp.value = it }, githubStatus = LiveGitHubStatus(github), duo = it.duo, clocks = true, saying = { s -> saying.value = s }, doing = { d -> doing.value = d }, skies = OpenMeteo()))
        } ?: codingDelegate
    }

    val director = Director(viewModelScope, wiredBrain, start ?: saved?.world?.let { if (phoneCoder != null) it.forReal() else it } ?: World())
    val world = director.world
    // Once the message is there, the bubble that grew has done its part.
    init { viewModelScope.launch { world.map { it.chat.lastOrNull()?.id }.distinctUntilChanged().collect { saying.value = null; doing.value = emptyList() } } }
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
    /** Set when the app closed by itself last time. Reading that takes a moment, so not while the first screen is drawn. */
    var ended by mutableStateOf<com.emilioeh.semachorus.work.Ended?>(null)
    init { if (phoneHealth != null) viewModelScope.launch { ended = withContext(Dispatchers.IO) { com.emilioeh.semachorus.work.Endings.last(app) } } }
    init { if (phoneCoder != null) director.canBuild = { phoneCoder.ready } }
    // While GitHub builds, the phone has nothing to do. Then you get your answer, and the work goes on where it was.
    init { viewModelScope.launch { combine(bench, world) { b, w -> b != null && !b.thinking && w.chat.any { it.waiting } }.distinctUntilChanged().collect { if (it) director.answerNow() } } }
    init { director.onBroken = { ended = com.emilioeh.semachorus.work.Endings.caught(getApplication(), it) } }
    fun knowsWhy() { ended?.let { com.emilioeh.semachorus.work.Endings.known(getApplication(), it) }; ended = null }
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
            viewModelScope.launch { phoneHealth.trouble.collect { director.phone(it) } }
            viewModelScope.launch {
                // Looking into something takes a minute or more, and you may put the phone away while it does.
                combine(director.busy, doing.map { d -> d.any { it.what == What.SPLIT } }) { b, long -> b to (long && b == Busy.TALKING) }.distinctUntilChanged().collectLatest { (busy, looking) ->
                    // Between two steps nothing runs for a moment. That isn't the end of the work.
                    if (busy != Busy.WORKING && !looking) delay(4_000)
                    val active = director.world.value.jobs.firstOrNull { it.working && !it.paused }
                    WorkService.sync(
                        app,
                        // An answer in between doesn't end the work. If it did, it couldn't start again once you put the phone away.
                        working = busy == Busy.WORKING || looking || busy == Busy.TALKING && active != null && active.phase == Phase.WORKING,
                        title = if (looking) "Looking into it" else active?.title ?: "Sema is working",
                        detail = "Running on this phone",
                    )
                }
            }
        }
        if (still == null && tokenStore.hasToken()) refreshGitHubRepos()
        if (phoneCoder != null) {
            viewModelScope.launch { combine(coder.state, coder.secondState) { a, b -> a to b }.collectLatest { if (it.first == ModelState.Ready || it.second == ModelState.Ready) director.arrived(Missing.CODER) } }
            viewModelScope.launch { githubState.collectLatest { if (it is GitHubState.Connected) director.arrived(Missing.GITHUB) } }
            // Folders that no job belongs to any more, after "Start over".
            viewModelScope.launch(Dispatchers.IO) { val used = world.value.jobs.mapNotNull { it.workspaceId }.toSet(); workspacesDir.listFiles()?.filter { it.name !in used }?.forEach { it.deleteRecursively() } }
        }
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
            is Place.Notes -> here.copy(places = here.places.filter { it !is Place.Notes } + place, chat = false, chatTall = false)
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
        if (text.isNotEmpty() && draft(key).isEmpty() && !key.startsWith("new.") && director.busy.value != Busy.WORKING) voice.wake(director.world.value.let { w -> com.emilioeh.semachorus.talk.Conversation.start(chatProject, openItem, w, System.currentTimeMillis(), able()) })
        here = here.copy(drafts = if (text.isEmpty()) here.drafts - key else here.drafts + (key to text)) }

    fun showChat(on: Boolean, tall: Boolean = false) { here = here.copy(chat = on, chatTall = on && tall) }

    fun send(key: String) {
        val text = draft(key)
        if (text.isBlank()) return
        type(key, "")
        settle()
        director.say(text, chatProject, openItem, quotes = quoting); quoting = null
        if (here.hasChat) showChat(true, here.chatTall)
    }

    /** The message of Sema's that your next words are about. */
    var quoting by mutableStateOf<Int?>(null)
    /** The list of your conversations is open. */
    var chats by mutableStateOf(false)

    fun chip(msg: Msg, text: String) { settle(); director.say(text, msg.projectId, openItem, msg.id) }

    // ---- things you can take back ----

    fun act(says: String, action: () -> Unit) {
        val before = world.value
        action()
        undo = says to before
        forget?.cancel()
        forget = viewModelScope.launch { delay(10_000); undo = null }
    }
    init { viewModelScope.launch { director.drops.collect { before -> undo = "Dropped it" to before; forget?.cancel(); forget = viewModelScope.launch { delay(10_000); undo = null } } } }
    fun takeBack() { undo?.let { director.replace(it.second) }; settle() }
    private fun settle() { forget?.cancel(); undo = null }

    // ---- GitHub ----

    /** This chat as text. The GitHub token never gets into it, not even when you typed it here. */
    fun transcript(chat: List<Msg>): String = Transcript.of(world.value, chat, Transcript.About(
        "Sema Chorus " + runCatching { getApplication<Application>().let { it.packageManager.getPackageInfo(it.packageName, 0).versionName } }.getOrNull().orEmpty(), "${android.os.Build.MODEL}, Android ${android.os.Build.VERSION.RELEASE}",
        if (voice.two.value) "${com.emilioeh.semachorus.talk.WRITER.name} (A) writes, ${voice.model.name} (B) checks" else voice.model.name), System.currentTimeMillis()) { SecretScrubber.scrub(it, tokenStore.get()) }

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
                lookForPlans(it.login, it.repos)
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
                lookForPlans(it.login, it.repos)
            }.onFailure { err ->
                githubState.value = GitHubState.Error(SecretScrubber.scrub(err.message ?: "Could not reach GitHub.", tokenStore.get()))
            }
        }
    }

    fun disconnectGitHub() {
        tokenStore.set(null)
        githubState.value = GitHubState.Disconnected
    }

    /**
     * Puts a build that is on GitHub into the main version there. [onDone] gets the reason when that didn't happen.
     * A build that lives on this phone needs none of this: see [Director.keep].
     */
    fun keepOnGitHub(itemId: Int, onDone: (String?) -> Unit) {
        val item = world.value.item(itemId) ?: return
        val job = world.value.job(item.jobId) ?: return
        val name = world.value.project(item.projectId)?.repo
        val number = job.prNumber; val branch = job.branch; val base = job.baseSha; val head = job.headSha
        if (!item.open || name == null || number == null || branch == null || base == null || head == null) { onDone("I can't find this change on GitHub any more."); return }
        if (!tokenStore.hasToken()) { onDone("GitHub isn't connected. Connect it in Settings, then press Keep it again."); return }
        val owner = name.substringBefore('/'); val repo = name.substringAfter('/')
        viewModelScope.launch {
            onDone(when (val res = github.squashMerge(owner, repo, number, base, head, defaultBranch(name), branch, job.title)) {
                is MergeResult.Merged -> { director.keep(itemId); clean(job.workspaceId); null }
                is MergeResult.CaughtUp -> {
                    // The files here are from before that. A fix has to start from what is on GitHub now.
                    job.workspaceId?.let { id -> withContext(Dispatchers.IO) { Workspace(File(workspacesDir, id)).empty() } }
                    director.caughtUp(job.id, res.baseSha, res.headSha)
                    "The project changed on GitHub since I made this, so I put both together. GitHub is checking that now. Press Keep it again in a few minutes."
                }
                MergeResult.Clash -> "The project changed on GitHub in the same places, so I can't put them together. Throw this one away and ask me again, and I'll start from the newest version."
                MergeResult.StillChecking -> "GitHub is still checking it. Try again in a few minutes."
                is MergeResult.CheckFailed -> "GitHub's check “${res.name}” failed, so I'm not putting it in the main version. Ask for a fix first."
                is MergeResult.Failed -> "GitHub didn't take it: ${SecretScrubber.scrub(res.reason, tokenStore.get())}"
            })
        }
    }

    /** Whether keeping this build means that the change goes to the app on GitHub, as a pull request. */
    fun fromBench(item: Item) = item.realBuild && item.prUrl == null && world.value.job(item.jobId)?.let { j -> j.prNumber == null && j.steps.any { it.instructions == BenchBrain.BENCH } } == true

    /** Puts a change that the bench made into the app on GitHub: on a branch of its own, as a pull request. The main version stays as it is. */
    fun keepFromBench(itemId: Int, onDone: (String?) -> Unit) {
        val item = world.value.item(itemId) ?: return
        val job = world.value.job(item.jobId) ?: return
        val name = world.value.project(item.projectId)?.repo
        val result = job.workspaceId?.let { BenchBrain.result(workspacesDir, it) }
        if (!item.open || name == null || result == null || result.files.isEmpty() || result.base.isBlank()) { onDone("I can't find the finished change any more. Ask me for it again."); return }
        if (!tokenStore.hasToken()) { onDone("GitHub isn't connected. Connect it in Settings, then press Keep it again."); return }
        val owner = name.substringBefore('/'); val repo = name.substringAfter('/')
        viewModelScope.launch {
            onDone(try {
                val branch = "chorus/job-${job.id}-${job.title.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(32).ifEmpty { "change" }}"
                github.pushBranch(owner, repo, branch, result.base, result.files.map { FileChange(it.path, it.text) }, job.title)
                val pr = github.ensurePullRequest(owner, repo, branch, defaultBranch(name), job.title, "Made by Sema, on a phone.\n\n" + (result.says + result.checked).joinToString("\n") { "- $it" })
                director.keptOnGitHub(itemId, pr.htmlUrl); null
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { "GitHub didn't take it: ${SecretScrubber.scrub(e.message ?: "no reason given", tokenStore.get())}. Nothing in $name has changed." })
        }
    }

    /** Throws a build away and takes its branch off GitHub. The main version was never touched. */
    fun dropOnGitHub(itemId: Int) {
        val item = world.value.item(itemId) ?: return
        val job = world.value.job(item.jobId) ?: return
        val name = world.value.project(item.projectId)?.repo
        director.drop(itemId)
        clean(job.workspaceId)
        val branch = job.branch
        if (name != null && branch != null && tokenStore.hasToken()) viewModelScope.launch { runCatching { github.deleteBranch(name.substringBefore('/'), name.substringAfter('/'), branch) } }
    }

    private fun clean(id: String?) { if (id != null) viewModelScope.launch(Dispatchers.IO) { runCatching { Workspace(File(workspacesDir, id)).clean() } } }
    private fun defaultBranch(repo: String) = (githubState.value as? GitHubState.Connected)?.repos?.firstOrNull { it.fullName == repo }?.defaultBranch ?: "main"

    // ---- starting ----

    fun startWithSamples() { settle(); director.replace(SampleWorld.make(System.currentTimeMillis()).copy(settings = world.value.settings)); here = Here() }
    fun startEmpty() { settle(); director.replace(World(welcomed = true, settings = world.value.settings)); here = Here() }
    fun startOver() { settle(); director.replace(World(settings = world.value.settings)); here = Here() }

    private companion object { const val BENCH_REPO = "sema-bench" }
}
