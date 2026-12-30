package com.emilioeh.semachorus.work

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The app closed by itself. [details] is what someone needs to find out why, and it holds nothing you wrote. */
data class Ended(val at: Long, val details: String, /** False when something broke but the app stayed open. */ val closed: Boolean = true)

/**
 * Remembers why the app closed. On December 30, 2026, it closed on the real phone, and there was nothing to read
 * afterwards. Android keeps the reason, this keeps the lines of code, and neither leaves the phone unless you share it.
 */
object Endings {
    private fun file(context: Context) = File(context.filesDir, "ended.txt")
    private fun seen(context: Context) = context.getSharedPreferences("endings", Context.MODE_PRIVATE)

    /** Writes down where it went wrong, then lets Android close the app as always. */
    fun listen(context: Context) {
        val next = Thread.getDefaultUncaughtExceptionHandler()
        if (next is Writes) return
        Thread.setDefaultUncaughtExceptionHandler(Writes(file(context.applicationContext), next))
    }
    private class Writes(val to: File, val next: Thread.UncaughtExceptionHandler?) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(t: Thread, e: Throwable) { runCatching { to.writeText("${System.currentTimeMillis()}\n" + trace(e)) }; next?.uncaughtException(t, e) }
    }

    /** The kinds of errors and the lines of code, without the messages of errors that aren't Android's own: those can hold your words. */
    fun trace(e: Throwable): String = generateSequence(e) { it.cause.takeIf { c -> c !== it } }.take(5).joinToString("\nCaused by: ") { one ->
        val own = one.javaClass.name.startsWith("android.")
        one.javaClass.name + (if (own) ": ${one.message?.take(300)}" else "") + "\n" + one.stackTrace.take(24).joinToString("\n") { "  at $it" }
    }.take(9_000)

    /** Null when the app always closed the normal way, or when you already know. */
    fun last(context: Context): Ended? = runCatching {
        val all = context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 12)
        val bad = all.filter { it.reason in reasons && it.timestamp > seen(context).getLong("at", 0) }
        val one = bad.maxByOrNull { it.timestamp } ?: return null
        val wrote = file(context).takeIf { it.exists() }?.readText()?.takeIf { t -> t.substringBefore('\n').toLongOrNull()?.let { kotlin.math.abs(it - one.timestamp) < 60_000 } == true }?.substringAfter('\n')
        Ended(one.timestamp, buildString {
            append(head(context))
            for (e in bad.sortedByDescending { it.timestamp }.take(4)) appendLine("${SimpleDateFormat("MMM d HH:mm:ss", Locale.US).format(Date(e.timestamp))}: ${reasons[e.reason]}, ${e.processName.substringAfter("com.emilioeh.semachorus").ifEmpty { "app" }}, status ${e.status}, importance ${e.importance}, memory ${e.pss / 1024} MB. ${e.description.orEmpty().take(300)}")
            if (wrote != null) appendLine(wrote)
            else if (one.reason == ApplicationExitInfo.REASON_CRASH_NATIVE || one.reason == ApplicationExitInfo.REASON_ANR) one.traceInputStream?.use { appendLine(readable(it.readNBytes(400_000), one.reason == ApplicationExitInfo.REASON_ANR)) }
        }.take(14_000))
    }.getOrNull()

    /** Something broke inside the work, and the app caught it. */
    fun caught(context: Context, e: Throwable): Ended = Ended(System.currentTimeMillis(), head(context) + trace(e), closed = false)
    private fun head(context: Context) = "Sema Chorus ${context.packageManager.getPackageInfo(context.packageName, 0).versionName} on ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT})\n"

    /** You saw it. */
    fun known(context: Context, ended: Ended) { if (!ended.closed) return; seen(context).edit().putLong("at", ended.at).apply(); file(context).delete() }

    private val reasons = mapOf(ApplicationExitInfo.REASON_CRASH to "crash", ApplicationExitInfo.REASON_CRASH_NATIVE to "crash in the engine", ApplicationExitInfo.REASON_ANR to "stopped answering", ApplicationExitInfo.REASON_INITIALIZATION_FAILURE to "could not start")

    /** A crash of the engine is saved in a format for tools. The names of the functions stand in it as plain text. */
    fun readable(raw: ByteArray, plain: Boolean): String {
        if (plain) return String(raw).lines().filter { "at com.emilioeh" in it || "main\"" in it || it.trimStart().startsWith("at android") || "Subject" in it }.take(40).joinToString("\n")
        val words = mutableListOf<String>(); val now = StringBuilder()
        for (b in raw) { val c = b.toInt(); if (c in 32..126) now.append(c.toChar()) else { if (now.length >= 5) words += now.toString(); now.clear() } }
        return words.filter { Regex("^SIG|abort|ABRT|SEGV|\\.so$|^_Z|ggml|llama|htp|hexagon|qnn|Check failed|fault", RegexOption.IGNORE_CASE).containsMatchIn(it) }.map { it.take(160) }.distinct().take(70).joinToString("\n")
    }
}
