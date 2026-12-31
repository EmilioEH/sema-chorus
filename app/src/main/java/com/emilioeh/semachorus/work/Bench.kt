package com.emilioeh.semachorus.work

import com.emilioeh.semachorus.Trouble
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.io.File
import java.io.IOException
import java.time.Instant

/*
 * The bench is a computer at GitHub that builds one of your apps and tries it out. It can't think: whenever it needs a
 * model, it puts the question into a file on the job's branch, and this phone puts the answer next to it. What each
 * file holds is written down in docs/bridge.md.
 */

/** The branch of one job. The real one is on GitHub, see [GitHubDoor]. */
interface Door {
    /** Changes whenever anything on the branch does. Null when the branch is gone. */
    suspend fun version(): String?
    /** Path and content id of every file. */
    suspend fun files(version: String): Map<String, String>
    suspend fun read(id: String): ByteArray
    /** False when the file was there already. */
    suspend fun add(path: String, text: String): Boolean
}

class GitHubDoor(private val github: GitHubClient, private val owner: String, private val repo: String, val branch: String) : Door {
    override suspend fun version() = github.branchSha(owner, repo, branch)
    override suspend fun files(version: String) = github.files(owner, repo, version)
    override suspend fun read(id: String) = github.content(owner, repo, id)
    override suspend fun add(path: String, text: String) = github.addFile(owner, repo, branch, path, text, "${path.substringAfterLast('/')} $QUIET")
    /** Whether the bench knows how to build and try this app: the list is a file in its main version. */
    suspend fun knows(app: String, from: String): Boolean {
        val id = github.files(owner, repo, github.defaultBranchSha(owner, repo, from))["apps.json"] ?: return false
        return runCatching { Json.parseToJsonElement(read(id).decodeToString()).jsonArray.any { it.jsonPrimitive.content.equals(app, true) } }.getOrDefault(false)
    }
    /** The plans that wait in the bench's main version, except those that are [known] already. */
    suspend fun handed(from: String, known: Set<String>): List<Handed> = github.files(owner, repo, github.defaultBranchSha(owner, repo, from))
        .filterKeys { Regex("plans/[^/]+\\.json").matches(it) }.mapNotNull { (path, id) -> "$path@$id".takeIf { it !in known }?.let { Handed.read(it, read(id).decodeToString()) } }
    /** Makes the branch with the job in it. That is what starts the bench. */
    suspend fun open(job: BenchJob, from: String) { github.pushBranch(owner, repo, branch, github.defaultBranchSha(owner, repo, from), listOf(FileChange("job.json", Json.encodeToString(job))), "A job for the bench") }
    private companion object { /** GitHub starts nothing for a change that says this. */ const val QUIET = "[skip ci]" }
}

@Serializable data class BenchJob(val version: Int = 1, val app: String, val commit: String = "", val wish: String, val answers: List<String> = emptyList(), val models: List<String> = emptyList(), /** Steps and tests from another AI, as they came. */ val plan: JsonObject? = null)
@Serializable data class BenchStatus(val state: String = "", val says: String = "", val at: String = "")
@Serializable data class NewFile(val path: String, /** Null when the file goes away. */ val text: String? = null)
@Serializable data class BenchResult(val right: Boolean = false, val says: List<String> = emptyList(), val checked: List<String> = emptyList(), val open: List<String> = emptyList(), val files: List<NewFile> = emptyList(), val base: String = "", val app: String = "")

/** A change that another AI planned for Sema: `plans/<name>.json` in the bench's main version, written with the skill "Plan for Sema". */
data class Handed(val from: String, val app: String, val wish: String, val goals: List<String>, val tests: List<String>, val text: String) {
    companion object {
        /** Null when it isn't a plan. Nothing in it can start anything: it waits in the Inbox for your Start. */
        fun read(from: String, text: String): Handed? = runCatching {
            val o = Json.parseToJsonElement(text).jsonObject
            fun list(key: String, field: String) = (o[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.get(field)?.jsonPrimitive?.contentOrNull?.trim()?.take(300)?.ifEmpty { null } }
            Handed(from, o["repo"]!!.jsonPrimitive.content, o["wish"]!!.jsonPrimitive.content.trim(), list("steps", "goal"), list("tests", "name"), text)
        }.getOrNull()?.takeIf { it.wish.isNotEmpty() && it.goals.isNotEmpty() && Regex("[\\w-][\\w.-]*/[\\w-][\\w.-]*").matches(it.app) }
    }
}

/** How a job ended. */
sealed interface Ending {
    /** [pictures] has their names and what is in them, like "before.png". */
    data class Finished(val result: BenchResult, val pictures: Map<String, ByteArray>) : Ending
    data class Failed(val why: String) : Ending
    /** The bench waited a long time for this phone, and then gave its computer back. The same job can start again. */
    data object Left : Ending
}

/** What is going on, for the line under the pearl. */
data class BenchNews(val says: String = "", val thinking: Boolean = false, val answered: Int = 0, /** Why it waits, in plain words. */ val waits: String? = null)

/**
 * The phone's side of one job. It can be cut off at any moment, and [run] again later goes on where it was: questions
 * and answers are files with a number, and an answer that couldn't be sent yet is kept in [folder].
 */
class Bench(
    private val door: Door,
    private val folder: File,
    /** Asks a model by its file name, and gets back the server's whole answer. */
    private val think: suspend (model: String, body: String) -> String,
    private val holds: () -> String? = { null },
    private val trouble: () -> Trouble = { Trouble() },
    private val now: () -> Long = System::currentTimeMillis,
    private val pause: suspend (Long) -> Unit = { delay(it) },
    /** Questions that a model turned down for good, for example because they are too long. */
    private val refused: (Throwable) -> String? = { null },
    private val news: (BenchNews) -> Unit = {},
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val read = mutableMapOf<String, ByteArray>()
    private var told = BenchNews()
    private fun tell(change: BenchNews.() -> BenchNews) { val next = told.change(); if (next != told) { told = next; news(next) } }

    suspend fun run(): Ending {
        folder.mkdirs()
        val began = now(); var seen: String? = null; var files = emptyMap<String, String>(); var status: BenchStatus? = null; var drops = 0
        while (true) {
            var open = emptyList<String>()
            try {
                val version = door.version() ?: return Ending.Failed("the job isn't on GitHub any more")
                if (version != seen) { files = door.files(version); seen = version }
                drops = 0; tell { copy(waits = null) }
                files["result/result.json"]?.let { id ->
                    val result = decode<BenchResult>(id) ?: return Ending.Failed("I couldn't read what came back")
                    return Ending.Finished(result, files.filterKeys { it.startsWith("result/") && it.endsWith(".png") }.map { (path, picture) -> path.substringAfterLast('/') to door.read(picture) }.toMap())
                }
                status = files["status.json"]?.let { decode<BenchStatus>(it) } ?: status
                status?.let { s -> tell { copy(says = s.says) }; if (s.state == "left") return Ending.Left; if (s.state == "failed") return Ending.Failed(s.says.ifBlank { "it stopped" }) }
                open = files.keys.mapNotNull { asks.matchEntire(it)?.groupValues?.get(1) }.filter { "answer/$it.json" !in files }.sorted()
                val next = open.firstOrNull { question(files, it)?.first == holds() } ?: open.firstOrNull()
                if (next != null) { if (answer(next, files)) files = files + ("answer/$next.json" to "sent"); continue }
            } catch (e: CancellationException) { throw e } catch (e: IOException) {
                // No key, no right to see it, or a wrong request: waiting doesn't help. Everything else may pass.
                if (e is GitHubException && e.statusCode in listOf(401, 403, 404) && !e.message.orEmpty().contains("rate limit", true)) return Ending.Failed("GitHub didn't let me in (${e.message})")
                tell { copy(waits = "the connection dropped") }; seen = null; pause(minOf(60_000L, 2_000L shl minOf(drops++, 5))); continue
            }
            val heard = status?.at?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            // GitHub's computers can be busy for a while before one starts.
            if (now() - (heard ?: began) > if (heard == null) 40 * MINUTE else 15 * MINUTE) return Ending.Failed("the computer at GitHub went quiet")
            pause(if (status?.state == "asking") 5_000 else 15_000)
        }
    }

    /** Says that you called it off, so the bench doesn't go on for nobody. */
    suspend fun stop() { withContext(NonCancellable) { withTimeoutOrNull(20_000) { runCatching { door.add("stop.json", "{}") } } } }

    /** The model and the body, or null when the file isn't what it should be. */
    private suspend fun question(files: Map<String, String>, number: String): Pair<String, String>? = runCatching {
        val o = json.parseToJsonElement(text(files.getValue("ask/$number.json"))).jsonObject
        o["model"]!!.jsonPrimitive.content.substringAfterLast('/') to o["body"]!!.jsonObject.toString()
    }.getOrElse { if (it is IOException || it is CancellationException) throw it; null }

    /** True once the answer is on GitHub. */
    private suspend fun answer(number: String, files: Map<String, String>): Boolean {
        val kept = File(folder, "$number.json")
        if (!kept.exists()) {
            trouble().let { t -> if (t.stops) { tell { copy(waits = if (t.hot) "the phone is too warm" else "the battery is under 20%") }; pause(15_000); return false } }
            val (model, body) = question(files, number) ?: (null to "")
            tell { copy(thinking = true, waits = null) }
            val began = now()
            val made = try {
                if (model == null) mapOf("error" to JsonPrimitive("I can't read the question"))
                else mapOf("answer" to json.parseToJsonElement(think(model, body)), "seconds" to JsonPrimitive((now() - began) / 1000.0))
            } catch (e: CancellationException) { throw e } catch (e: Exception) { mapOf("error" to JsonPrimitive((refused(e) ?: e.message ?: "$e").take(300))) } finally { tell { copy(thinking = false) } }
            // First kept, then sent: minutes of thinking must not get lost to a dropped connection.
            val part = File(folder, "$number.part"); part.writeText(JsonObject(made).toString()); part.renameTo(kept)
        }
        try { door.add("answer/$number.json", kept.readText()) } catch (e: GitHubException) { if (e.statusCode != 409) throw e; pause(1_000); return false }
        tell { copy(answered = answered + 1) }
        return true
    }

    private suspend fun text(id: String) = read.getOrPut(id) { door.read(id) }.toString(Charsets.UTF_8)
    private suspend inline fun <reified T> decode(id: String): T? = text(id).let { t -> runCatching { json.decodeFromString<T>(t) }.getOrNull() }

    private companion object {
        const val MINUTE = 60_000L
        val asks = Regex("ask/(\\d{4})\\.json")
    }
}
