package com.emilioeh.semachorus.speedtest

import java.io.File
import java.security.MessageDigest
import java.util.Locale

/*
 * The rule that matters here: a model is ready only after Android says the download succeeded and the
 * checksum is right. Android reserves the whole file at the start, so its size says nothing.
 * A download goes to a ".part" file, and only a checked file gets the real name.
 */

/** What Android says about a download. Plain values, so this can be tested without a phone. */
enum class Net { WAITING_TO_START, RUNNING, WAITING_FOR_WIFI, RETRYING, FAILED, SUCCEEDED, GONE }

sealed interface ModelState {
    data object Missing : ModelState
    data class Downloading(val bytes: Long, val net: Net) : ModelState
    data object Checking : ModelState
    data class Broken(val why: String) : ModelState
    data object Ready : ModelState
}

/** `checked` is true only when the file with the real name exists. */
fun modelState(checked: Boolean, net: Net?, bytes: Long, badFile: Boolean, reason: Int = 0): ModelState = when {
    checked -> ModelState.Ready
    badFile -> ModelState.Broken("The file arrived damaged, so I threw it away. Please download it again.")
    net == null || net == Net.GONE -> ModelState.Missing
    net == Net.FAILED -> ModelState.Broken(failedBecause(reason))
    net == Net.SUCCEEDED -> ModelState.Checking
    else -> ModelState.Downloading(bytes, net)
}

/** Reasons from Android's DownloadManager, or the number a website answered with. */
fun failedBecause(reason: Int): String = when (reason) {
    1006 -> "The phone ran out of space. Free some up and download it again."
    1004, 1008 -> "The connection dropped too often. Try again, on a steadier Wi-Fi if you can."
    in 400..599, 1002, 1005 -> "The download site didn't answer as expected (code $reason). Some guest Wi-Fi blocks big downloads. Try again, or use another Wi-Fi."
    else -> "The download stopped (code $reason). Please try again."
}

fun gb(bytes: Long): String = "%.1f GB".format(Locale.US, bytes / 1e9)

fun timeLeft(seconds: Double): String = when {
    seconds < 60 -> "Less than a minute left"
    seconds < 90 -> "About 1 minute left"
    seconds < 5400 -> "About ${Math.round(seconds / 60)} minutes left"
    else -> "About ${Math.round(seconds / 3600)} hours left"
}

/** The speed over the last half minute, so the time left doesn't jump around. */
class Pace {
    private val seen = ArrayDeque<Pair<Long, Long>>()
    fun secondsLeft(nowMs: Long, bytes: Long, total: Long): Double? {
        if (seen.isNotEmpty() && bytes < seen.last().second) seen.clear()
        seen.addLast(nowMs to bytes)
        while (seen.size > 2 && nowMs - seen.first().first > 30_000) seen.removeFirst()
        val (t0, b0) = seen.first()
        if (nowMs - t0 < 4_000 || bytes <= b0) return null
        return (total - bytes) / ((bytes - b0) * 1000.0 / (nowMs - t0))
    }
}

fun downloadText(d: ModelState.Downloading, total: Long, secondsLeft: Double?): String {
    val soFar = "${d.bytes * 100 / total}% done, ${gb(d.bytes)} of ${gb(total)}."
    return when (d.net) {
        Net.WAITING_FOR_WIFI -> "$soFar\nWaiting for Wi-Fi. It carries on by itself once you're connected."
        Net.RETRYING -> "$soFar\nThe connection dropped. It tries again by itself."
        Net.WAITING_TO_START -> "Starting the download."
        else -> "$soFar\n${secondsLeft?.let(::timeLeft) ?: "Working out the time left"}."
    }
}

fun sha256(file: File, alive: () -> Boolean = { true }): String? {
    val sum = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(1 shl 20)
        while (true) {
            if (!alive()) return null
            val n = input.read(buffer)
            if (n < 0) break
            sum.update(buffer, 0, n)
        }
    }
    return sum.digest().joinToString("") { "%02x".format(it) }
}
