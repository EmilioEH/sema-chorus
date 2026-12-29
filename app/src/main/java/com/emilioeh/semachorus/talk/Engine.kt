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
}

/** What a talking model can do. The app has the real one, tests have one that says what they want to hear. */
interface Talker {
    /** How likely each letter is as the answer. */
    suspend fun choose(prompt: String, letters: String): List<Float>
    suspend fun say(prompt: String, most: Int = 170, heat: Float = .2f, seed: Int = 7): String
}

/** The message is for the user: what happened, in plain words. */
class TalkFailed(message: String, cause: Throwable? = null) : Exception(message, cause)

const val CONTEXT = 4096
/** The Fold 8 has 8 fast cores. The phone tests used 6, so the screen always has some to itself. More threads than cores is very slow. */
val THREADS = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 6)

class TalkService : Service() {
    private var at = 0L
    private var loaded: Pair<String, Boolean>? = null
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
                if (at != 0L) { if (loaded == path to chip) return; Native.close(at); at = 0 }
                at = try { Native.load(path.toByteArray(), applicationInfo.nativeLibraryDir.toByteArray(), context, threads, chip) } catch (e: LinkageError) { throw IllegalStateException("this phone can't run the engine") }
                loaded = path to chip
            }
        }
        override fun choose(call: Int, prompt: ByteArray, letters: ByteArray) = run(call) { Native.choose(at, prompt, letters) }
        override fun say(call: Int, prompt: ByteArray, most: Int, heat: Float, seed: Int) = run(call) { Native.say(at, prompt, most, heat, seed) }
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
 * Talks to the model in the other process. Loads it when it is needed, and lets it go after a few quiet minutes.
 * [model] is the one to talk with right now, and [chipFor] keeps what is known about the AI chip with that model.
 */
class PhoneTalker(private val context: Context, private val model: () -> Pair<File, ModelFile>?, private val chipFor: (ModelFile) -> Chip, private val scope: CoroutineScope, private val quiet: Long = 5 * 60_000L) : Talker {
    private val turn = Mutex()
    private var link: ServiceConnection? = null
    private var engine: ITalk? = null
    private var loaded: String? = null
    /** Null while the processor does the work. */
    private var chip: Chip? = null
    private var leaving: Job? = null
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

    /** Loads the model ahead of time, while you type. */
    fun wake() { scope.launch { runCatching { turn.withLock { awake(); rest() } } } }

    private suspend fun <T : Any> use(work: (ITalk, Int) -> T?): T = turn.withLock {
        try {
            // Android may close the model, or the chip may fail. Then it is loaded once more, and the processor gets a turn.
            try { ask(awake(), work) } catch (e: Exception) {
                if (e is CancellationException || e !is RemoteException && chip == null) throw e
                chip?.fell(); letGo(); ask(awake(careful = true), work)
            }.also { chip?.worked(); onChipNow.value = chip != null }
        } catch (e: RemoteException) {
            letGo()
            throw TalkFailed("My talking model was closed halfway, most likely because the phone ran low on memory. Close a few other apps and say it again.", e)
        } catch (e: IllegalStateException) {
            if (e is CancellationException) throw e
            letGo()
            throw TalkFailed("My talking model didn't work this time (${e.message}). Say it again, and if it keeps happening, delete the model in Settings and download it again.", e)
        } finally { rest() }
    }

    /** Waits for the answer. If the waiting is cancelled, the model stops too. A chip that hangs counts as closed. */
    private suspend fun <T : Any> ask(talk: ITalk, work: (ITalk, Int) -> T?): T {
        val call = ++calls
        val answer = CoroutineScope(Dispatchers.IO).async { runCatching { work(talk, call) } }
        try {
            val got = if (chip == null) answer.await() else withTimeoutOrNull(CHIP_PATIENCE) { answer.await() } ?: throw RemoteException("the AI chip hangs")
            return got.getOrThrow() ?: throw CancellationException("stopped")
        } catch (e: CancellationException) {
            runCatching { talk.stop(call) }
            withContext(NonCancellable) { withTimeoutOrNull(5_000) { answer.join() } ?: letGo() }
            throw e
        }
    }

    /** With [careful] the processor does it this time. */
    private suspend fun awake(careful: Boolean = false): ITalk {
        leaving?.cancel()
        val (file, what) = model() ?: error("it isn't on the phone anymore")
        engine?.let { if (it.asBinder().isBinderAlive && loaded == file.path) return it }
        wakingNow.value = true
        try {
            val may = chipFor(what)
            if (what.chip && !careful && may.why == null) loadOnChip(file, may)?.let { return it }
            chip = null
            return connect().also { withContext(Dispatchers.IO) { it.load(file.path, CONTEXT, THREADS, false) }; engine = it; loaded = file.path }
        } finally { wakingNow.value = false }
    }

    /** Null when the chip can't do it. Then a fresh process loads the model on the processor. */
    private suspend fun loadOnChip(file: File, may: Chip): ITalk? {
        try {
            chip = may
            val talk = connect()
            ask(talk) { it, _ -> it.load(file.path, CONTEXT, THREADS, true) }
            if (!may.tested) {
                val answers = Chip.questions.map { (prompt, _) -> ask(talk) { it, call -> it.choose(call, prompt.toByteArray(), "ABCD".toByteArray())?.toList() } }
                if (!Chip.right(answers)) { may.off("it got a test question wrong"); chip = null; return null }
                may.passed()
            }
            engine = talk; loaded = file.path
            return talk
        } catch (e: RemoteException) { may.fell()
        } catch (e: IllegalStateException) { if (e is CancellationException) { letGo(); throw e }; may.off("it didn't start (${e.message})") }
        chip = null
        return null
    }

    private suspend fun connect(): ITalk {
        val was = link != null
        letGo()
        if (was) delay(300) // the old process needs a moment to go, and to give its memory back
        val here = CompletableDeferred<ITalk>()
        val new = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) { here.complete(ITalk.Stub.asInterface(service)) }
            override fun onServiceDisconnected(name: ComponentName) { if (link === this) engine = null }
        }
        link = new
        check(context.bindService(Intent(context, TalkService::class.java), new, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)) { "it would not start" }
        return withTimeoutOrNull(15_000) { here.await() } ?: error("it took too long to start")
    }

    private fun rest() { leaving?.cancel(); leaving = scope.launch { delay(quiet); turn.withLock { letGo() } } }

    /** Gives the memory back. */
    fun letGo() { link?.let { runCatching { context.unbindService(it) } }; link = null; engine = null; loaded = null }

    private companion object { const val CHIP_PATIENCE = 90_000L }
}
