package com.emilioeh.semachorus.talk

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.security.MessageDigest
import java.util.Locale

enum class ChatStyle { GEMMA4, QWEN }

/** A model the app can download. The checksum says it is exactly the file that was tested. With [chip] it runs on the AI chip. */
data class ModelFile(
    val name: String,
    val file: String,
    val bytes: Long,
    val sha256: String,
    val url: String,
    val chip: Boolean = false,
    val context: Int = CONTEXT,
    val style: ChatStyle = ChatStyle.GEMMA4,
)

/** The voice that was wrong least in the blind test: trial/voice/results.md. Everything in it is Q4_0, so all of it fits the AI chip. */
val GEMMA = ModelFile(
    "Gemma 4 E4B", "gemma-4-E4B-it-qat-UD-Q4_K_XL.gguf", 4_215_695_776L, "df0fd4ee07072c607c29a0a1cb4f98918426cca12f45a2776bdd6ee6d09a4de3",
    "https://huggingface.co/unsloth/gemma-4-E4B-it-qat-GGUF/resolve/main/gemma-4-E4B-it-qat-UD-Q4_K_XL.gguf", chip = true,
)

/** The one before. It keeps talking until the new one is there. */
val OLD_GEMMA = ModelFile(
    "Gemma 4 E2B", "gemma-4-E2B_q4_0-it.gguf", 3_349_516_256L, "fa401b55b07ee70a54c6dae3903c783a6e65064312529ea57175cb5f8dec6634",
    "https://huggingface.co/google/gemma-4-E2B-it-qat-q4_0-gguf/resolve/main/gemma-4-E2B_q4_0-it.gguf",
)

val QWEN_9B = ModelFile(
    "Qwen3.5 9B", "Qwen3.5-9B-Q4_0.gguf", 5_379_417_312L, "17670346b4260ddcb0173965145155885024f3c9a4a24389a3370751edbcde24",
    "https://huggingface.co/unsloth/Qwen3.5-9B-GGUF/resolve/main/Qwen3.5-9B-Q4_0.gguf",
    chip = true, context = 16_384, style = ChatStyle.QWEN,
)

/** The same file as the coder, with less room, because a chat is short. That saves memory. */
val WRITER = QWEN_9B.copy(context = CONTEXT)

val ORNITH_9B = ModelFile(
    "Ornith 1.5 9B", "Ornith-1.5-9B-Q4_0.gguf", 5_482_832_768L, "a5d329392574fd050af89231ca64eb004121ed51e373c441c4c748599f3cf489",
    "https://huggingface.co/bartowski/Ornith-1.5-9B-GGUF/resolve/main/Ornith-1.5-9B-Q4_0.gguf",
    chip = true, context = 16_384, style = ChatStyle.QWEN,
)

val QWEN_4B = ModelFile(
    "Qwen3.5 4B", "Qwen3.5-4B-Q4_0.gguf", 2_583_221_408L, "298fcb5fe7a77ccc79745ae24751560c5ac56874caff4bb39b1f2055bd72b8bb",
    "https://huggingface.co/unsloth/Qwen3.5-4B-GGUF/resolve/main/Qwen3.5-4B-Q4_0.gguf",
    chip = true, context = 16_384, style = ChatStyle.QWEN,
)

/** Writes the changes to your real apps, with [QWEN_9B] looking things up and checking. The two that the night shift was scored with. */
val SPARK = ModelFile(
    "Spark X2.6 4B", "Spark-X2.6-4B-Q4_0.gguf", 2_412_137_088L, "11cb688da063865c23bf8e0a40e2ad1e30af26ba5545e8e3c4d48367a76edc26",
    "https://huggingface.co/bartowski/Spark-X2.6-4B-GGUF/resolve/main/Spark-X2.6-4B-Q4_0.gguf",
    chip = true, context = 16_384, style = ChatStyle.QWEN,
)
val BENCH_MODELS = listOf(SPARK, QWEN_9B)

val CODER_MODELS = listOf(QWEN_9B, ORNITH_9B, QWEN_4B)

sealed interface ModelState {
    data object Missing : ModelState
    /** [note] says why it isn't moving. */
    data class Downloading(val bytes: Long, val secondsLeft: Double? = null, val note: String? = null) : ModelState
    data object Checking : ModelState
    data class Broken(val why: String) : ModelState
    data object Ready : ModelState
}

fun gb(bytes: Long): String = "%.1f GB".format(Locale.US, bytes / 1e9)

fun timeLeft(seconds: Double): String = when {
    seconds < 60 -> "less than a minute left"
    seconds < 90 -> "about 1 minute left"
    seconds < 5400 -> "about ${Math.round(seconds / 60)} minutes left"
    else -> "about ${Math.round(seconds / 3600)} hours left"
}

fun ModelState.Downloading.says(total: Long) = "${bytes * 100 / total}%, ${gb(bytes)} of ${gb(total)}" + (note ?: secondsLeft?.let(::timeLeft))?.let { ", $it" }.orEmpty() + "."

/** Reasons from Android's own downloader, or the number a website answered with. */
fun failedBecause(reason: Int) = when (reason) {
    DownloadManager.ERROR_INSUFFICIENT_SPACE -> "The phone ran out of space. Free some up and try again."
    DownloadManager.ERROR_HTTP_DATA_ERROR, DownloadManager.ERROR_CANNOT_RESUME -> "The connection dropped too often. Try again on a steadier Wi-Fi."
    else -> "The download stopped (code $reason). Try again, or use another Wi-Fi."
}

/** The speed over the last half minute, so the time left doesn't jump around. */
class Pace {
    private val seen = ArrayDeque<Pair<Long, Long>>()
    fun secondsLeft(now: Long, bytes: Long, total: Long): Double? {
        if (seen.isNotEmpty() && bytes < seen.last().second) seen.clear()
        seen.addLast(now to bytes)
        while (seen.size > 2 && now - seen.first().first > 30_000) seen.removeFirst()
        val (t, b) = seen.first()
        return if (now - t < 4_000 || bytes <= b) null else (total - bytes) / ((bytes - b) * 1000.0 / (now - t))
    }
}

/**
 * Gets the model onto the phone and keeps it. Android's own downloader does the work, so it goes on when you leave the
 * app. It goes to a ".part" file, and only a file with the right checksum gets the real name.
 */
class ModelStore(private val context: Context, val model: ModelFile, private val scope: CoroutineScope) {
    private val folder = context.getExternalFilesDir("models")
    val file = File(folder, model.file)
    private val part = File(folder, model.file + ".part")
    private val downloads = context.getSystemService(DownloadManager::class.java)
    private val notes = context.getSharedPreferences("models", Context.MODE_PRIVATE)
    private var id get() = notes.getLong(model.file, -1); set(v) = notes.edit().putLong(model.file, v).apply()
    private val now = MutableStateFlow<ModelState>(if (file.exists()) ModelState.Ready else ModelState.Missing)
    val state: StateFlow<ModelState> = now
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var pace = Pace()
    private var asked = 0L

    init {
        scope.launch {
            while (true) {
                if (id >= 0) look()
                if (now.value is ModelState.Downloading) withTimeoutOrNull(1_000) { wake.receive() } else wake.receive()
            }
        }
    }

    fun download() {
        if (now.value is ModelState.Ready || now.value is ModelState.Downloading || now.value is ModelState.Checking) return
        if (folder == null) { now.value = ModelState.Broken("The phone's storage can't be reached right now."); return }
        val free = folder.usableSpace
        if (free < model.bytes + 500_000_000L) { now.value = ModelState.Broken("This needs ${gb(model.bytes + 500_000_000L)} of free space, and ${gb(free)} is free. Make some room and try again. Deleting an old model in Settings helps too."); return }
        part.delete()
        pace = Pace()
        id = downloads.enqueue(DownloadManager.Request(Uri.parse(model.url)).setTitle("Sema Chorus: ${model.name}")
            .setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI).setAllowedOverMetered(true)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE).setDestinationInExternalFilesDir(context, "models", part.name))
        asked = System.currentTimeMillis()
        now.value = ModelState.Downloading(0, note = "starting")
        wake.trySend(Unit)
    }

    fun delete() {
        if (id >= 0) { downloads.remove(id); id = -1 }
        part.delete(); file.delete()
        now.value = ModelState.Missing
    }

    private suspend fun look() {
        val row = withContext(Dispatchers.IO) {
            downloads.query(DownloadManager.Query().setFilterById(id)).use { c ->
                fun long(name: String) = c.getLong(c.getColumnIndexOrThrow(name))
                if (c.moveToFirst()) Triple(long(DownloadManager.COLUMN_STATUS).toInt(), long(DownloadManager.COLUMN_REASON).toInt(), long(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR).coerceAtLeast(0)) else null
            }
        }
        if (id < 0) return // deleted meanwhile
        val (status, reason, bytes) = row ?: run { id = -1; part.delete(); now.value = ModelState.Missing; return }
        when (status) {
            DownloadManager.STATUS_SUCCESSFUL -> check()
            DownloadManager.STATUS_FAILED -> { downloads.remove(id); id = -1; part.delete(); now.value = ModelState.Broken(failedBecause(reason)) }
            DownloadManager.STATUS_PAUSED -> now.value = ModelState.Downloading(bytes, note = when (reason) {
                DownloadManager.PAUSED_QUEUED_FOR_WIFI, DownloadManager.PAUSED_WAITING_FOR_NETWORK -> "waiting for Wi-Fi"
                else -> "the connection dropped, trying again"
            })
            DownloadManager.STATUS_PENDING -> now.value = ModelState.Downloading(bytes, note = if (System.currentTimeMillis() - asked < 60_000) "starting" else "waiting for Wi-Fi, or for the phone to start it")
            else -> now.value = ModelState.Downloading(bytes, pace.secondsLeft(System.currentTimeMillis(), bytes, model.bytes))
        }
    }

    private suspend fun check() {
        now.value = ModelState.Checking
        val good = withContext(Dispatchers.IO) { part.length() == model.bytes && sha256(part) == model.sha256 }
        if (id < 0) return
        val kept = good && part.renameTo(file)
        // Forgetting the download also deletes the file it made, if that still has its old name.
        downloads.remove(id); id = -1
        if (!kept) part.delete()
        now.value = if (kept && file.exists()) ModelState.Ready else ModelState.Broken("The file arrived damaged, so I threw it away. Please download it again.")
    }
}

fun sha256(file: File): String {
    val sum = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(1 shl 20)
        while (true) { val n = input.read(buffer); if (n < 0) break; sum.update(buffer, 0, n) }
    }
    return sum.digest().joinToString("") { "%02x".format(it) }
}
