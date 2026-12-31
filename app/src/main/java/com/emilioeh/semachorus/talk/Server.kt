package com.emilioeh.semachorus.talk

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.system.Os
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URI
import java.security.SecureRandom

/** engine.c: starts one of llama.cpp's own programs inside this process, because only the app itself may use the AI chip. */
object Runner {
    init { System.loadLibrary("semaserver") }
    external fun run(dir: String, lib: String, symbol: String, out: String, err: String, args: Array<String>): Int
}

/** Lives in its own process, runs the server until it's killed, and takes the process with it. */
class ServerService : Service() {
    private var started = false
    private val inbox = Messenger(Handler(Looper.getMainLooper()) { m -> if (!started) { started = true; start(m.data) }; true })
    override fun onBind(intent: Intent): IBinder = inbox.binder
    private fun start(b: Bundle) {
        File(b.getString("pid")!!).writeText(Process.myPid().toString())
        Thread(null, {
            try {
                Os.setenv("GGML_HEXAGON_HOSTBUF", "0", true) // with shared memory the chip gave wrong answers in the phone tests
                // An emulator's engine has its processor part in several versions, and the server doesn't look for them inside an app.
                File(applicationInfo.nativeLibraryDir).takeIf { !File(it, "libggml-cpu.so").exists() }?.let { File(it, "libggml-cpu-sse42.so") }?.takeIf { it.exists() }?.let { Os.setenv("GGML_BACKEND_PATH", it.path, true) }
                Runner.run(applicationInfo.nativeLibraryDir, "libllama-server-impl.so", "_Z12llama_serveriPPc", b.getString("out")!!, b.getString("err")!!, b.getStringArray("args")!!)
            } catch (e: Throwable) { File(b.getString("err")!!).appendText("SEMA: $e\n") }
            Process.killProcess(Process.myPid())
        }, "server", 16L * 1024 * 1024).start()
    }
    override fun onDestroy() { super.onDestroy(); Process.killProcess(Process.myPid()) }
}

/** One running llama-server with one model in it. */
class Server(private val context: Context, val file: File, val what: ModelFile, val chip: Boolean) {
    private val folder = File(context.cacheDir, "server").apply { mkdirs() }
    private val err = File(folder, "err"); private val pid = File(folder, "pid")
    private val port = ServerSocket(0).use { it.localPort }
    /** Other apps on the phone can reach this port too. Without the key they get nothing. */
    private val key = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    private var link: ServiceConnection? = null
    @Volatile private var gone = false
    @Volatile private var trouble = ""
    val alive get() = link != null && !gone

    /** Loads the model. Throws with the engine's own words when it doesn't start. */
    suspend fun start() {
        listOf(err, pid, File(folder, "out")).forEach { it.delete() }
        val new = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                val b = Bundle().apply { putString("out", File(folder, "out").path); putString("err", err.path); putString("pid", pid.path); putStringArray("args", args(file.path, what, port, key, chip).toTypedArray()) }
                runCatching { Messenger(service).send(Message.obtain().apply { data = b }) }.onFailure { gone = true }
            }
            override fun onServiceDisconnected(name: ComponentName) { gone = true }
        }
        link = new
        check(context.bindService(Intent(context, ServerService::class.java), new, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)) { "it would not start" }
        val ready = withTimeoutOrNull(180_000) { while (!gone) { if (healthy()) return@withTimeoutOrNull true; delay(500) }; false }
        if (ready != true) { stop(); throw IllegalStateException(why() ?: if (ready == null) "it took too long to start ($trouble)" else "it closed while it was starting") }
    }

    private suspend fun healthy() = withContext(Dispatchers.IO) { runCatching { open("/health").let { c -> try { c.responseCode == 200 } finally { c.disconnect() } } }.onFailure { trouble = "$it" }.getOrDefault(false) }
    private fun open(path: String) = (URI("http://127.0.0.1:$port$path").toURL().openConnection() as HttpURLConnection).apply { connectTimeout = 2_000; readTimeout = 2_000; setRequestProperty("Authorization", "Bearer $key") }

    /** One question in the server's own form, and its answer as it came. The waiting can be cancelled, and then the server stops writing too. */
    suspend fun ask(body: String): String = coroutineScope {
        val c = open("/v1/chat/completions").apply { requestMethod = "POST"; doOutput = true; readTimeout = 0; setRequestProperty("Content-Type", "application/json") }
        val answer = async(Dispatchers.IO) { runCatching {
            c.outputStream.use { it.write(body.toByteArray()) }
            if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else throw Refused(c.responseCode, c.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty().take(600))
        } }
        try { answer.await().getOrElse { if (it is IOException && !alive) throw IOException("the model was closed while it was thinking") else throw it } } catch (e: CancellationException) { c.disconnect(); throw e }
    }
    /** The server didn't take the question: too long, or not in its form. Asking again wouldn't help. */
    class Refused(val code: Int, message: String) : IOException(message)

    private fun why(): String? = runCatching { err.readLines() }.getOrNull()?.lastOrNull { l -> listOf("SEMA:", "error", "failed", "unable").any { l.contains(it, true) } }?.trim()?.take(200)

    fun stop() {
        link?.let { runCatching { context.unbindService(it) } }; link = null; gone = true
        pid.takeIf { it.exists() }?.readText()?.toIntOrNull()?.let { if (it != Process.myPid()) Process.killProcess(it) }; pid.delete()
    }

    companion object {
        /** The same settings as in the tests on a computer (trial/night/shift.py), plus the chip and the key. */
        fun args(path: String, what: ModelFile, port: Int, key: String, chip: Boolean) = listOf("-m", path, "--host", "127.0.0.1", "--port", "$port", "--api-key", key, "-c", "${what.context}", "-np", "1", "-t", "$THREADS", "-fa", "on",
            "--jinja", "--reasoning-format", "deepseek", "--no-mmproj", "--no-webui", "--cache-ram", "0", "--ctx-checkpoints", "4") + if (chip) listOf("-dev", "HTP0", "-ngl", "99", "-lm", "none") else emptyList()
    }
}

/**
 * Answers questions that come in llama-server's own form, with the model that each one names. The night shift was scored
 * with this program, so the phone uses the same one. It shares the one place in memory with the talking model.
 */
class Thinker(private val context: Context, private val scope: CoroutineScope, private val slot: EngineSlot, private val find: (String) -> Pair<File, ModelFile>?, private val chipFor: (ModelFile) -> Chip, private val quiet: Long = 2 * 60_000L) {
    private val loadingNow = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = loadingNow
    private var rest: Job? = null
    /** The file name of the model that is loaded right now. */
    val holds: String? get() = slot.server?.takeIf { it.alive }?.file?.name

    /** [model] is the name of its file. */
    suspend fun answer(model: String, body: String): String {
        val (file, what) = find(model) ?: throw TalkFailed("I need the model $model for this, and it isn't on your phone.")
        return slot.turn.withLock {
            rest?.cancel()
            try { server(file, what).ask(body) } catch (e: Server.Refused) { throw e } catch (e: IOException) {
                // Android may have closed it, or the chip failed. Then once more in a fresh one.
                slot.server?.takeIf { it.chip }?.let { chipFor(what).fell() }; slot.letGo(); server(file, what).ask(body)
            }.also { slot.server?.takeIf { it.chip }?.let { chipFor(what).worked() } }.also { rest = scope.launch { delay(quiet); slot.turn.withLock { if (slot.server != null) slot.letGo() } } }
        }
    }

    private suspend fun server(file: File, what: ModelFile): Server {
        slot.server?.takeIf { it.alive && it.file == file }?.let { return it }
        val was = slot.link != null || slot.server != null; slot.letGo(); if (was) delay(500) // the old process gives its memory back
        loadingNow.value = true
        try {
            val may = chipFor(what)
            if (what.chip && may.why == null) try {
                val s = Server(context, file, what, true); slot.server = s; s.start()
                if (may.tested || knows(s, what)) { may.passed(); return s }
                may.off("it got a test question wrong"); slot.letGo(); delay(500)
            } catch (e: IllegalStateException) { if (e is CancellationException) throw e; may.off("it didn't start (${e.message})"); slot.letGo(); delay(500) }
            return Server(context, file, what, false).also { slot.server = it; it.start() }
        } finally { loadingNow.value = false }
    }

    /** The same questions that the talking model has to get right before the chip may be used. */
    private suspend fun knows(s: Server, what: ModelFile): Boolean = Chip.plain.all { (q, right) -> letter(s.ask(asks(q))) == right }

    companion object {
        fun asks(question: String) = buildJsonObject { putJsonArray("messages") { addJsonObject { put("role", "user"); put("content", question) } }; put("max_tokens", 4); put("temperature", 0); putJsonObject("chat_template_kwargs") { put("enable_thinking", false) } }.toString()
        fun letter(answer: String): Char? = runCatching { Json.parseToJsonElement(answer).jsonObject["choices"]!!.jsonArray[0].jsonObject["message"]!!.jsonObject["content"]!!.jsonPrimitive.content }.getOrNull()?.firstOrNull { it in "ABCD" }
    }
}
