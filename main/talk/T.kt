package com.emilioeh.semachorus.talk
interface Talker {
    /** How likely each letter is as the answer. */
    suspend fun choose(prompt: String, letters: String): List<Float>
    suspend fun say(prompt: String, most: Int = 170, heat: Float = .2f, seed: Int = 7): String
    /** The same as [say], and [heard] gets everything written so far, a few times a second. */
    suspend fun tell(prompt: String, most: Int, heat: Float, seed: Int, heard: (String) -> Unit): String = say(prompt, most, heat, seed).also(heard)
    /** Reads this ahead of time, so an answer that starts the same way comes sooner. Nobody waits for it. */
    fun warm(prompt: String) {}
    /** All the time it ever spent on getting loaded, in billionths of a second. */
    val loading: Long get() = 0
}
class TalkFailed(message: String, cause: Throwable? = null) : Exception(message, cause)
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
const val CONTEXT = 4096
enum class ChatStyle { GEMMA4, QWEN }
object WRITER { const val context = 4096 }
