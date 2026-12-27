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
    external fun run(dir: String, lib: String, symbol: String, out: String, err: String, args: Array<String>): Int
}

/** Lives in its own process. Runs one tool, writes down how it ended, and ends the process. */
class EngineService : Service() {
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
                    b.getString("out")!!, b.getString("err")!!, b.getStringArray("args")!!)
            } catch (e: Throwable) {
                File(b.getString("err")!!).appendText("SEMA: $e\n")
                123
            }
            done.writeText(code.toString())
            Process.killProcess(Process.myPid())
        }, "engine", 16L * 1024 * 1024).start()
    }
}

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
