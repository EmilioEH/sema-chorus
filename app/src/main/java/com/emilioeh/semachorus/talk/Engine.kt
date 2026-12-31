package com.emilioeh.semachorus.talk

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Process
import android.os.RemoteException
import android.system.Os
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/** talk.cpp. Text goes over as bytes, because Java's own way of passing text breaks emoji. */
object Native {
    init { System.loadLibrary("sematalk") }
    external fun load(path: ByteArray, parts: ByteArray, context: Int, threads: Int, chip: Boolean): Long
    external fun close(at: Long)
    external fun stop(at: Long)
    external fun ready(at: Long)
    external fun count(at: Long, text: ByteArray): Int
    external fun choose(at: Long, prompt: ByteArray, letters: ByteArray): FloatArray?
    external fun say(at: Long, prompt: ByteArray, most: Int, heat: Float, seed: Int): ByteArray?
    /** What [say] has written so far. May be asked from any thread. */
    external fun heard(at: Long): ByteArray
}

/** What a talking model can do. The app has the real one, tests have one that says what they want to hear. */
interface Talker {
    /** How likely each letter is as the answer. */
    suspend fun choose(prompt: String, letters: String): List<Float>
    suspend fun say(prompt: String, most: Int = 170, heat: Float = .2f, seed: Int = 7): String
    /** The same as [say], and [heard] gets everything written so far, a few times a second. */
    suspend fun tell(prompt: String, most: Int, heat: Float, seed: Int, heard: (String) -> Unit): String = say(prompt, most, heat, seed).also(heard)
    /** The same as [say], but it ends as soon as [enough] is there. A small model that writes code often has what it needs and rambles on for minutes. */
    suspend fun until(prompt: String, most: Int, heat: Float, seed: Int, enough: (String) -> Boolean): String = say(prompt, most, heat, seed)
    /** Reads this ahead of time, so an answer that starts the same way comes sooner. Nobody waits for it. */
    fun warm(prompt: String) {}
    /** All the time it ever spent on getting loaded, in billionths of a second. */
    val loading: Long get() = 0
}

/** What is in memory: the file, its room, and whether the chip has it. */
data class Loaded(val path: String, val context: Int, val chip: Boolean)

/** The message is for the user: what happened, in plain words. */
class TalkFailed(message: String, cause: Throwable? = null) : Exception(message, cause)

const val CONTEXT = 4096
/** The Fold 8 has 8 fast cores. The phone tests used 6, so the screen always has some to itself. More threads than cores is very slow. */
val THREADS = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 6)

open class TalkService : Service() {
    private var at = 0L
    private var loaded: Loaded? = null
    private val one = Any()
    @Volatile private var now = 0
    @Volatile private var stopped = 0

    private fun <T> run(call: Int, work: () -> T?): T? = synchronized(one) {
        check(at != 0L) { "no model is loaded" }
        now = call
        Native.ready(at)
        if (stopped == call) null else work()
    }

    private val binder = object : ITalk.Stub() {
        override fun load(path: String, context: Int, threads: Int, chip: Boolean) {
            synchronized(one) {
                val want = Loaded(path, context, chip)
                if (at != 0L) { if (loaded == want) return; Native.close(at); at = 0 }
                at = try { Native.load(path.toByteArray(), applicationInfo.nativeLibraryDir.toByteArray(), context, threads, chip) } catch (e: LinkageError) { throw IllegalStateException("this phone can't run the engine") }
                loaded = want
            }
        }
        override fun choose(call: Int, prompt: ByteArray, letters: ByteArray) = run(call) { Native.choose(at, prompt, letters) }
        override fun say(call: Int, prompt: ByteArray, most: Int, heat: Float, seed: Int) = run(call) { Native.say(at, prompt, most, heat, seed) }
        // Never waits for the one who writes, or it would only hear the end. The number is taken once, because a new load may come in between.
        override fun heard(call: Int): ByteArray = if (now == call && at != 0L && stopped != call) Native.heard(at) else ByteArray(0)
        override fun stop(call: Int) { stopped = call; if (now == call && at != 0L) Native.stop(at) }
    }

    /** The AI chip looks for its half of the engine here. HOSTBUF off: with shared memory it gave wrong answers in the phone tests. */
    override fun onCreate() {
        super.onCreate()
        val libs = applicationInfo.nativeLibraryDir
        for (name in listOf("ADSP_LIBRARY_PATH", "DSP_LIBRARY_PATH", "CDSP_LIBRARY_PATH")) Os.setenv(name, libs, true)
        Os.setenv("GGML_HEXAGON_HOSTBUF", "0", true)
    }

    override fun onBind(intent: Intent): IBinder = binder
    /** The whole process goes, so all of the memory comes back. */
    override fun onDestroy() { super.onDestroy(); Process.killProcess(Process.myPid()) }
}

/**
 * Owns the single `:talker` model process so a talking model and a 9B coding model never coexist in RAM.
 * Switching models unbinds and kills the process before binding a fresh one.
 */
class EngineSlot(private val context: Context, private val scope: CoroutineScope) {
    val turn = Mutex()
    var link: ServiceConnection? = null
    var engine: ITalk? = null
    var loaded: Loaded? = null
    var owner: PhoneTalker? = null
    var leaving: Job? = null
    /** Set while llama-server is loaded instead. One of the two at a time, or the phone runs out of memory. */
    var server: Server? = null

    suspend fun connect(): ITalk {
        val was = link != null || server != null
        letGo()
        if (was) delay(350) // the old process needs a moment to exit and return its DSP/native RAM
        val here = CompletableDeferred<ITalk>()
        val new = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) { here.complete(ITalk.Stub.asInterface(service)) }
            override fun onServiceDisconnected(name: ComponentName) { if (link === this) engine = null }
        }
        link = new
        check(context.bindService(Intent(context, TalkService::class.java), new, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)) { "it would not start" }
        return withTimeoutOrNull(15_000) { here.await() } ?: error("it took too long to start")
    }

    fun letGo() {
        leaving?.cancel()
        leaving = null
        server?.stop(); server = null
        link?.let { runCatching { context.unbindService(it) } }
        link = null
        engine = null
        loaded = null
        owner = null
    }

    fun scheduleRest(quiet: Long, who: PhoneTalker) {
        leaving?.cancel()
        leaving = scope.launch {
            delay(quiet)
            turn.withLock { if (owner === who) letGo() }
        }
    }
}

/**
 * Talks to a model in the `:talker` process. Loads it when needed, and lets it go after a few quiet minutes.
 * [model] is the one to use right now, and [chipFor] keeps what is known about the AI chip with that model.
 */
class PhoneTalker(
    private val context: Context,
    private val model: () -> Pair<File, ModelFile>?,
    private val chipFor: (ModelFile) -> Chip,
    private val scope: CoroutineScope,
    private val quiet: Long = 5 * 60_000L,
    private val slot: EngineSlot = EngineSlot(context, scope),
    private val chipPatienceMs: Long = 90_000L,
    private val roleName: String = "talking",
) : Talker {
    @Volatile override var loading = 0L
        private set
    /** Null while the processor does the work. */
    private var chip: Chip? = null
    var calls = 0
        private set
    private val wakingNow = MutableStateFlow(false)
    /** The model is being loaded. */
    val waking: StateFlow<Boolean> = wakingNow
    private val onChipNow = MutableStateFlow<Boolean?>(null)
    /** Whether the AI chip did the last work. Null before there was any. */
    val onChip: StateFlow<Boolean?> = onChipNow

    override suspend fun choose(prompt: String, letters: String) = use { talk, call -> talk.choose(call, prompt.toByteArray(), letters.toByteArray())?.toList() }
    override suspend fun say(prompt: String, most: Int, heat: Float, seed: Int) = use { talk, call -> talk.say(call, prompt.toByteArray(), most, heat, seed)?.toString(Charsets.UTF_8) }

    override suspend fun tell(prompt: String, most: Int, heat: Float, seed: Int, heard: (String) -> Unit): String = use { talk, call ->
        val over = java.util.concurrent.atomic.AtomicBoolean()
        val hearing = kotlin.concurrent.thread(name = "hearing") {
            var last = 0
            while (!over.get()) {
                Thread.sleep(70)
                val now = runCatching { talk.heard(call) }.getOrNull() ?: break
                if (now.size > last && !over.get()) { last = now.size; heard(now.toString(Charsets.UTF_8)) }
            }
        }
        try { talk.say(call, prompt.toByteArray(), most, heat, seed)?.toString(Charsets.UTF_8) } finally { over.set(true); hearing.join() }
    }

    override suspend fun until(prompt: String, most: Int, heat: Float, seed: Int, enough: (String) -> Boolean): String = use { talk, call ->
        val over = java.util.concurrent.atomic.AtomicBoolean(); val cut = java.util.concurrent.atomic.AtomicReference<String?>()
        val hearing = kotlin.concurrent.thread(name = "hearing") {
            while (!over.get()) {
                Thread.sleep(250)
                val now = runCatching { talk.heard(call) }.getOrNull()?.toString(Charsets.UTF_8) ?: break
                if (!over.get() && enough(now)) { cut.set(now); runCatching { talk.stop(call) }; break }
            }
        }
        val all = try { talk.say(call, prompt.toByteArray(), most, heat, seed)?.toString(Charsets.UTF_8) } finally { over.set(true); hearing.join() }
        cut.get() ?: all
    }

    /** Loads the model ahead of time, while you type, and lets it read what every answer starts with. */
    fun wake(start: String? = null) { scope.launch { runCatching { slot.turn.withLock { awake(); rest() }; if (start != null) choose(start, "A") } } }

    // Only while this model is still the one that is loaded.
    override fun warm(prompt: String) { scope.launch { runCatching { if (slot.owner === this@PhoneTalker && !slot.turn.isLocked) choose(prompt, "A") } } }

    private suspend fun <T : Any> use(work: (ITalk, Int) -> T?): T = slot.turn.withLock {
        try {
            // Android may close the model, or the chip may fail. Then it is loaded once more, and the processor gets a turn.
            try { ask(awake(), work) } catch (e: Exception) {
                if (e is CancellationException || e !is RemoteException && chip == null) throw e
                chip?.fell(); slot.letGo(); ask(awake(careful = true), work)
            }.also { chip?.worked(); onChipNow.value = chip != null }
        } catch (e: RemoteException) {
            slot.letGo()
            throw TalkFailed("My $roleName model was closed halfway, most likely because the phone ran low on memory. Close a few other apps and try again.", e)
        } catch (e: IllegalStateException) {
            if (e is CancellationException) throw e
            slot.letGo()
            throw TalkFailed("My $roleName model didn't work this time (${e.message}). Try again, and if it keeps happening, delete the model in Settings and download it again.", e)
        } finally { rest() }
    }

    /** Waits for the answer. If the waiting is cancelled, the model stops too. A chip that hangs counts as closed. */
    private suspend fun <T : Any> ask(talk: ITalk, work: (ITalk, Int) -> T?): T {
        val call = ++calls
        val answer = CoroutineScope(Dispatchers.IO).async { runCatching { work(talk, call) } }
        try {
            val got = if (chip == null) answer.await() else withTimeoutOrNull(chipPatienceMs) { answer.await() } ?: throw RemoteException("the AI chip hangs")
            return got.getOrThrow() ?: throw CancellationException("stopped")
        } catch (e: CancellationException) {
            runCatching { talk.stop(call) }
            withContext(NonCancellable) { withTimeoutOrNull(5_000) { answer.join() } ?: slot.letGo() }
            throw e
        }
    }

    /** With [careful] the processor does it this time. */
    private suspend fun awake(careful: Boolean = false): ITalk {
        slot.leaving?.cancel()
        slot.leaving = null
        val (file, what) = model() ?: error("it isn't on the phone anymore")
        val current = slot.loaded
        slot.engine?.let {
            if (it.asBinder().isBinderAlive && current != null && current.path == file.path && current.context == what.context && (!careful || !current.chip)) {
                chip = if (current.chip) chipFor(what) else null
                slot.owner = this
                return it
            }
        }
        wakingNow.value = true; val from = System.nanoTime()
        try {
            val may = chipFor(what)
            if (what.chip && !careful && may.why == null) loadOnChip(file, what, may)?.let { return it }
            chip = null
            return slot.connect().also {
                withContext(Dispatchers.IO) { it.load(file.path, what.context, THREADS, false) }
                slot.engine = it
                slot.loaded = Loaded(file.path, what.context, false)
                slot.owner = this
            }
        } finally { wakingNow.value = false; loading += System.nanoTime() - from }
    }

    /** Null when the chip can't do it. Then a fresh process loads the model on the processor. */
    private suspend fun loadOnChip(file: File, what: ModelFile, may: Chip): ITalk? {
        try {
            chip = may
            val talk = slot.connect()
            ask(talk) { it, _ -> it.load(file.path, what.context, THREADS, true) }
            if (!may.tested) {
                val qs = Chip.questionsFor(what.style)
                val answers = qs.map { (prompt, _) -> ask(talk) { it, call -> it.choose(call, prompt.toByteArray(), "ABCD".toByteArray())?.toList() } }
                if (!Chip.right(answers, qs)) { may.off("it got a test question wrong"); chip = null; return null }
                may.passed()
            }
            slot.engine = talk
            slot.loaded = Loaded(file.path, what.context, true)
            slot.owner = this
            return talk
        } catch (e: RemoteException) { may.fell()
        } catch (e: IllegalStateException) { if (e is CancellationException) { slot.letGo(); throw e }; may.off("it didn't start (${e.message})") }
        chip = null
        return null
    }

    private fun rest() { slot.scheduleRest(quiet, this) }

    /** Gives the memory back if this talker owns the active process. */
    fun letGo() { if (slot.owner === this || slot.owner == null && slot.server == null) slot.letGo() }
}
