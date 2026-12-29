package com.emilioeh.semachorus.speedtest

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
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object Native {
    init { System.loadLibrary("semaengine") }
    external fun run(dir: String, lib: String, symbol: String, out: String, err: String, args: Array<String>, holdStdin: Boolean = false): Int
}

/** Lives in its own process. Runs one tool, writes down how it ended, and ends the process. */
open class EngineService : Service() {
    private var started = false

    private val inbox = Messenger(Handler(Looper.getMainLooper()) { m ->
        if (!started) { started = true; start(m.data) }
        true
    })

    override fun onBind(intent: Intent): IBinder = inbox.binder

    private fun start(b: Bundle) {
        val done = File(b.getString("done")!!)
        File(b.getString("pid")!!).writeText(Process.myPid().toString())
        Thread(null, {
            val code = try {
                // The engine reads its settings when it loads, so they have to be there first.
                val names = b.getStringArray("envNames")!!
                val values = b.getStringArray("envValues")!!
                for (i in names.indices) Os.setenv(names[i], values[i], true)
                Native.run(applicationInfo.nativeLibraryDir, b.getString("lib")!!, b.getString("symbol")!!,
                    b.getString("out")!!, b.getString("err")!!, b.getStringArray("args")!!,
                    b.getBoolean("holdStdin", false))
            } catch (e: Throwable) {
                File(b.getString("err")!!).appendText("SEMA: $e\n")
                123
            }
            done.writeText(code.toString())
            Process.killProcess(Process.myPid())
        }, "engine", 16L * 1024 * 1024).start()
    }
}

/** Second isolated process used to keep a talking model loaded while the coder runs in :engine. */
class TalkerService : EngineService()

/** How a run ended. `code` is null when the engine crashed, and `timedOut` when it was stopped. */
data class Ended(val out: String, val err: String, val code: Int?, val timedOut: Boolean) {
    val ok get() = code == 0
}

/** Called from a background thread. Runs one step in a fresh engine process. */
class Engine(private val context: Context) {
    @Volatile private var cancelled = false
    private val folder = File(context.cacheDir, "run")

    fun cancel() { cancelled = true; kill() }
    fun reset() { cancelled = false }

    fun run(step: Step, everySecond: () -> Unit): Ended {
        kill()
        folder.mkdirs()
        val files = listOf("out", "err", "done", "pid").associateWith { File(folder, it).apply { delete() } }
        val gone = CountDownLatch(1)
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                val b = Bundle().apply {
                    putString("lib", step.tool.lib); putString("symbol", step.tool.symbol)
                    for ((k, f) in files) putString(k, f.path)
                    putStringArray("args", step.args.toTypedArray())
                    putStringArray("envNames", step.env.keys.toTypedArray())
                    putStringArray("envValues", step.env.values.toTypedArray())
                    putBoolean("holdStdin", false)
                }
                runCatching { Messenger(service).send(Message.obtain().apply { data = b }) }.onFailure { gone.countDown() }
            }
            override fun onServiceDisconnected(name: ComponentName) = gone.countDown()
        }
        val bound = context.bindService(Intent(context, EngineService::class.java), connection, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)
        var timedOut = false
        if (bound) {
            var seconds = 0
            while (!gone.await(1, TimeUnit.SECONDS)) {
                everySecond()
                if (cancelled || files["done"]!!.length() > 0) break
                if (++seconds >= step.limitSeconds) { timedOut = true; break }
            }
            gone.await(300, TimeUnit.MILLISECONDS)
        }
        runCatching { context.unbindService(connection) }
        kill()
        fun text(k: String) = files[k]!!.let { if (it.exists()) it.readText() else "" }
        return Ended(text("out"), text("err"), text("done").toIntOrNull(), timedOut)
    }

    private fun kill() {
        val pid = File(folder, "pid").takeIf { it.exists() }?.readText()?.toIntOrNull() ?: return
        File(folder, "pid").delete()
        if (pid != Process.myPid()) Process.killProcess(pid)
        Thread.sleep(500)
    }
}

sealed class TalkerStart {
    data class Loaded(val seconds: Double) : TalkerStart()
    data class Failed(val why: String) : TalkerStart()
    object Cancelled : TalkerStart()
}

/** Keeps a talking model resident in the :talker process while :engine benchmarks a coder model. */
class TalkerHolder(private val context: Context) {
    @Volatile private var cancelled = false
    @Volatile private var disconnected = false
    private var connection: ServiceConnection? = null
    private val folder = File(context.cacheDir, "talker")

    fun reset() { cancelled = false }
    fun cancel() { cancelled = true; stop() }

    fun start(step: Step, readyMarker: String = "__SEMA_READY__", everySecond: () -> Unit): TalkerStart {
        stop()
        disconnected = false
        folder.mkdirs()
        val files = listOf("out", "err", "done", "pid").associateWith { File(folder, it).apply { delete() } }
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                val b = Bundle().apply {
                    putString("lib", step.tool.lib); putString("symbol", step.tool.symbol)
                    for ((k, f) in files) putString(k, f.path)
                    putStringArray("args", step.args.toTypedArray())
                    putStringArray("envNames", step.env.keys.toTypedArray())
                    putStringArray("envValues", step.env.values.toTypedArray())
                    putBoolean("holdStdin", true)
                }
                runCatching { Messenger(service).send(Message.obtain().apply { data = b }) }.onFailure { disconnected = true }
            }
            override fun onServiceDisconnected(name: ComponentName) { disconnected = true }
        }
        val bound = context.bindService(Intent(context, TalkerService::class.java), conn, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)
        if (!bound) return TalkerStart.Failed("Could not start the talking model process.")
        connection = conn
        val began = System.nanoTime()
        var ticks = 0
        while (true) {
            Thread.sleep(500)
            ticks++
            if (ticks % 2 == 0) everySecond()
            if (cancelled) {
                stop()
                return TalkerStart.Cancelled
            }
            val outText = files["out"]!!.let { if (it.exists()) runCatching { it.readText() }.getOrDefault("") else "" }
            if (readyMarker in outText && !disconnected && files["done"]!!.length() == 0L) {
                val secs = (System.nanoTime() - began) / 1_000_000_000.0
                return TalkerStart.Loaded(secs)
            }
            val doneExists = files["done"]!!.length() > 0L
            val timedOut = ticks / 2 >= step.limitSeconds
            if (doneExists || disconnected || timedOut) {
                val errText = files["err"]!!.let { if (it.exists()) runCatching { it.readText() }.getOrDefault("") else "" }
                val code = files["done"]!!.let { if (it.exists()) runCatching { it.readText().trim().toIntOrNull() }.getOrNull() else null }
                stop()
                return TalkerStart.Failed(whyFailed(Ended(outText, errText, code, timedOut)))
            }
        }
    }

    fun startServer(step: Step, port: Int, everySecond: () -> Unit): TalkerStart {
        stop()
        disconnected = false
        folder.mkdirs()
        val files = listOf("out", "err", "done", "pid").associateWith { File(folder, it).apply { delete() } }
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                val b = Bundle().apply {
                    putString("lib", step.tool.lib); putString("symbol", step.tool.symbol)
                    for ((k, f) in files) putString(k, f.path)
                    putStringArray("args", step.args.toTypedArray())
                    putStringArray("envNames", step.env.keys.toTypedArray())
                    putStringArray("envValues", step.env.values.toTypedArray())
                    putBoolean("holdStdin", false)
                }
                runCatching { Messenger(service).send(Message.obtain().apply { data = b }) }.onFailure { disconnected = true }
            }
            override fun onServiceDisconnected(name: ComponentName) { disconnected = true }
        }
        val bound = context.bindService(Intent(context, TalkerService::class.java), conn, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)
        if (!bound) return TalkerStart.Failed("Could not start the embedding model process.")
        connection = conn
        val began = System.nanoTime()
        var ticks = 0
        while (true) {
            Thread.sleep(500)
            ticks++
            if (ticks % 2 == 0) everySecond()
            if (cancelled) {
                stop()
                return TalkerStart.Cancelled
            }
            val healthy = runCatching {
                val c = java.net.URI("http://127.0.0.1:$port/health").toURL().openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 1000; c.readTimeout = 1000
                try { c.responseCode == 200 } finally { c.disconnect() }
            }.getOrDefault(false)
            if (healthy && !disconnected && files["done"]!!.length() == 0L) {
                val secs = (System.nanoTime() - began) / 1_000_000_000.0
                return TalkerStart.Loaded(secs)
            }
            val doneExists = files["done"]!!.length() > 0L
            val timedOut = ticks / 2 >= step.limitSeconds
            if (doneExists || disconnected || timedOut) {
                val outText = files["out"]!!.let { if (it.exists()) runCatching { it.readText() }.getOrDefault("") else "" }
                val errText = files["err"]!!.let { if (it.exists()) runCatching { it.readText() }.getOrDefault("") else "" }
                val code = files["done"]!!.let { if (it.exists()) runCatching { it.readText().trim().toIntOrNull() }.getOrNull() else null }
                stop()
                return TalkerStart.Failed(whyFailed(Ended(outText, errText, code, timedOut)))
            }
        }
    }

    fun isAlive(): Boolean {
        if (connection == null || disconnected) return false
        val done = File(folder, "done")
        if (done.exists() && done.length() > 0L) return false
        val pid = File(folder, "pid").takeIf { it.exists() }?.let { runCatching { it.readText().trim().toIntOrNull() }.getOrNull() } ?: return false
        return File("/proc/$pid").exists()
    }

    fun stop() {
        val conn = connection
        connection = null
        if (conn != null) runCatching { context.unbindService(conn) }
        val pidFile = File(folder, "pid")
        val pid = pidFile.takeIf { it.exists() }?.let { runCatching { it.readText().trim().toIntOrNull() }.getOrNull() }
        pidFile.delete()
        if (pid != null && pid != Process.myPid()) {
            Process.killProcess(pid)
            Thread.sleep(500)
        }
    }
}

/** Sends a real embedding request to local llama-server and returns (vectorDims, latencyMs) when valid. */
fun probeEmbedding(port: Int, text: String = "task: search result | query: notes about fold 8 memory"): Pair<Int, Double>? = runCatching {
    val began = System.nanoTime()
    val payload = org.json.JSONObject().put("input", text).toString().toByteArray(Charsets.UTF_8)
    val c = java.net.URI("http://127.0.0.1:$port/v1/embeddings").toURL().openConnection() as java.net.HttpURLConnection
    c.requestMethod = "POST"
    c.doOutput = true
    c.connectTimeout = 5000
    c.readTimeout = 30000
    c.setRequestProperty("Content-Type", "application/json")
    try {
        c.outputStream.use { it.write(payload) }
        if (c.responseCode != 200) return@runCatching null
        val body = c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val vec = org.json.JSONObject(body).getJSONArray("data").getJSONObject(0).getJSONArray("embedding")
        val dims = vec.length()
        if (dims <= 0) return@runCatching null
        var hasNonZero = false
        for (i in 0 until dims) {
            val v = vec.getDouble(i)
            if (!v.isFinite()) return@runCatching null
            if (v != 0.0) hasNonZero = true
        }
        if (!hasNonZero) return@runCatching null
        dims to ((System.nanoTime() - began) / 1_000_000.0)
    } finally {
        c.disconnect()
    }
}.getOrNull()

/** One plain line on why a step failed, from the engine's own log. */
fun whyFailed(e: Ended): String {
    val last = e.err.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val telling = last.lastOrNull { l -> listOf("SEMA:", "error", "failed", "unable", "not found", "ASSERT").any { l.contains(it, true) } } ?: last.lastOrNull() ?: ""
    val how = when {
        e.timedOut -> "took too long and was stopped"
        e.code == null -> "crashed"
        else -> "ended with code ${e.code}"
    }
    return if (telling.isEmpty()) how else "$how. $telling".take(300)
}

/** What the engine said while it looked for the AI chip. Helps when it wasn't found. */
fun chipLog(e: Ended): String = (e.err + "\n" + e.out).lines()
    .filter { l -> listOf("ggml-hex", "cdsprpc", "fastrpc", "SEMA:", "dlopen").any { l.contains(it, true) } }
    .takeLast(4).joinToString(" | ").take(600).ifEmpty { whyFailed(e) }
