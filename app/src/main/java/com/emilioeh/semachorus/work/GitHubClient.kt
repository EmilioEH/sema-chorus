package com.emilioeh.semachorus.work

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.Base64
import java.util.zip.GZIPInputStream

data class GitHubUser(val login: String, val name: String?)

data class GitHubRepo(
    val fullName: String,
    val owner: String,
    val name: String,
    val description: String,
    val defaultBranch: String,
    val isPrivate: Boolean,
    val updatedAt: String,
)

data class WorkflowRun(
    val id: Long,
    val name: String,
    val status: String,
    val conclusion: String?,
    val htmlUrl: String,
    val headSha: String,
) {
    val failed get() = status == "completed" && conclusion != null && conclusion !in setOf("success", "skipped", "neutral")
}

data class PullRequest(
    val number: Int,
    val htmlUrl: String,
    val state: String,
    val headSha: String,
    val title: String = "",
    val headRef: String = "",
)

/** A single file mutation in a commit; null [content] deletes the file. */
data class FileChange(val path: String, val content: String?)

sealed interface MergeResult {
    data class Merged(val sha: String) : MergeResult
    /** The main version changed since this was built. The change is up to date again, and has to be checked again. */
    data class CaughtUp(val baseSha: String, val headSha: String) : MergeResult
    /** Both changed the same lines, so nobody can put them together without reading them. */
    data object Clash : MergeResult
    data object StillChecking : MergeResult
    data class CheckFailed(val name: String) : MergeResult
    data class Failed(val reason: String) : MergeResult
}

class GitHubException(val statusCode: Int, message: String) : IOException(message)

/**
 * Minimal GitHub REST + Git Data API client using only Android/JDK stdlib + kotlinx.serialization.
 * Enforces hard guards against writing directly to or deleting non-chorus branches.
 */
class GitHubClient(
    private val tokenProvider: () -> String?,
    private val apiBase: String = "https://api.github.com",
    private val timeoutMs: Int = 30_000,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val baseUri = runCatching { URI(apiBase) }.getOrNull()
    private val baseHost = baseUri?.host?.lowercase()
    private val basePort = baseUri?.let { if (it.port != -1) it.port else if (it.scheme.equals("https", true)) 443 else 80 }

    suspend fun me(): GitHubUser = withContext(Dispatchers.IO) {
        val obj = requestJson("GET", "/user").jsonObject
        GitHubUser(
            login = obj.str("login") ?: throw GitHubException(500, "Missing GitHub login"),
            name = obj.str("name"),
        )
    }

    suspend fun repos(limit: Int = 50): List<GitHubRepo> = withContext(Dispatchers.IO) {
        val arr = requestJson("GET", "/user/repos?sort=updated&per_page=${limit.coerceIn(1, 100)}").jsonArray
        arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val fullName = o.str("full_name") ?: return@mapNotNull null
            val name = o.str("name") ?: fullName.substringAfter('/')
            val owner = (o["owner"] as? JsonObject)?.str("login") ?: fullName.substringBefore('/')
            GitHubRepo(
                fullName = fullName,
                owner = owner,
                name = name,
                description = o.str("description").orEmpty(),
                defaultBranch = o.str("default_branch") ?: "main",
                isPrivate = o["private"]?.jsonPrimitive?.booleanOrNull ?: false,
                updatedAt = o.str("updated_at").orEmpty(),
            )
        }
    }

    suspend fun defaultBranchSha(owner: String, repo: String, branch: String): String = withContext(Dispatchers.IO) {
        val obj = requestJson("GET", "/repos/$owner/$repo/git/ref/heads/$branch").jsonObject
        (obj["object"] as? JsonObject)?.str("sha") ?: throw GitHubException(500, "Missing branch SHA for $branch")
    }

    suspend fun downloadTarball(owner: String, repo: String, sha: String, destDir: File) = withContext(Dispatchers.IO) {
        val url = "${apiBase.trimEnd('/')}/repos/$owner/$repo/tarball/$sha"
        val conn = openFollowingRedirects(url, accept = "application/vnd.github+json")
        try {
            if (conn.responseCode !in 200..299) throw errorFrom(conn)
            destDir.mkdirs()
            GZIPInputStream(conn.inputStream).use { gz -> extractTar(gz, destDir) }
        } finally {
            conn.disconnect()
        }
    }

    /** Where a branch is now, or null when there is no such branch. */
    suspend fun branchSha(owner: String, repo: String, branch: String): String? =
        try { defaultBranchSha(owner, repo, branch) } catch (e: GitHubException) { if (e.statusCode == 404) null else throw e }

    /** Saves [changes], which are all the changes since [treeBase], as one more step after [parentSha]. */
    suspend fun pushBranch(
        owner: String,
        repo: String,
        branch: String,
        parentSha: String,
        changes: List<FileChange>,
        message: String,
        treeBase: String = parentSha,
    ): String = withContext(Dispatchers.IO) {
        requireChorusBranch(branch)
        require(changes.isNotEmpty()) { "No changes to push" }

        val treeEntries = changes.map { ch ->
            val clean = normalizeRepoPath(ch.path)
            if (ch.content == null) {
                buildJsonObject {
                    put("path", clean)
                    put("mode", "100644")
                    put("type", "blob")
                    put("sha", JsonNull)
                }
            } else {
                val b64 = Base64.getEncoder().encodeToString(ch.content.toByteArray(Charsets.UTF_8))
                val blob = requestJson(
                    "POST",
                    "/repos/$owner/$repo/git/blobs",
                    buildJsonObject {
                        put("content", b64)
                        put("encoding", "base64")
                    },
                ).jsonObject
                val blobSha = blob.str("sha") ?: throw GitHubException(500, "Missing blob SHA for $clean")
                buildJsonObject {
                    put("path", clean)
                    put("mode", "100644")
                    put("type", "blob")
                    put("sha", blobSha)
                }
            }
        }

        val tree = requestJson(
            "POST",
            "/repos/$owner/$repo/git/trees",
            buildJsonObject {
                put("base_tree", treeBase)
                put("tree", JsonArray(treeEntries))
            },
        ).jsonObject
        val treeSha = tree.str("sha") ?: throw GitHubException(500, "Missing tree SHA")

        val commit = requestJson(
            "POST",
            "/repos/$owner/$repo/git/commits",
            buildJsonObject {
                put("message", message)
                put("tree", treeSha)
                put("parents", buildJsonArray { add(JsonPrimitive(parentSha)) })
            },
        ).jsonObject
        val commitSha = commit.str("sha") ?: throw GitHubException(500, "Missing commit SHA")

        try {
            requestJson(
                "POST",
                "/repos/$owner/$repo/git/refs",
                buildJsonObject {
                    put("ref", "refs/heads/$branch")
                    put("sha", commitSha)
                },
            )
        } catch (e: GitHubException) {
            if (e.statusCode != 422) throw e
            patchJson(
                "/repos/$owner/$repo/git/refs/heads/$branch",
                buildJsonObject {
                    put("sha", commitSha)
                    put("force", false)
                },
            )
        }
        commitSha
    }

    /** Every file at one version: its path, and the id of what is in it. */
    suspend fun files(owner: String, repo: String, sha: String): Map<String, String> = withContext(Dispatchers.IO) {
        val all = requestJson("GET", "/repos/$owner/$repo/git/trees/$sha?recursive=1").jsonObject
        if (all["truncated"]?.jsonPrimitive?.booleanOrNull == true) throw GitHubException(500, "Too many files to list")
        (all["tree"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.filter { it.str("type") == "blob" }.mapNotNull { o -> o.str("path")?.let { p -> o.str("sha")?.let { p to it } } }.toMap()
    }

    /** What is in a file, by the id from [files]. The same id always has the same content. */
    suspend fun content(owner: String, repo: String, id: String): ByteArray = withContext(Dispatchers.IO) {
        Base64.getMimeDecoder().decode(requestJson("GET", "/repos/$owner/$repo/git/blobs/$id").jsonObject.str("content").orEmpty())
    }

    /** Adds one new file to a branch. False when there is already one with that name: it stays as it is. */
    suspend fun addFile(owner: String, repo: String, branch: String, path: String, content: String, message: String): Boolean = withContext(Dispatchers.IO) {
        requireChorusBranch(branch)
        try {
            requestJson("PUT", "/repos/$owner/$repo/contents/${normalizeRepoPath(path)}", buildJsonObject {
                put("message", message); put("branch", branch); put("content", Base64.getEncoder().encodeToString(content.toByteArray(Charsets.UTF_8)))
            })
            true
        } catch (e: GitHubException) { if (e.statusCode == 422 && e.message.orEmpty().contains("sha", true)) false else throw e }
    }

    suspend fun ensurePullRequest(
        owner: String,
        repo: String,
        head: String,
        base: String,
        title: String,
        body: String,
        /** GitHub can't merge a draft, and there is no way to take the draft mark off from here. */
        draft: Boolean = false,
    ): PullRequest = withContext(Dispatchers.IO) {
        requireChorusBranch(head)
        val existing = requestJson("GET", "/repos/$owner/$repo/pulls?state=open&head=$owner:$head&base=$base").jsonArray
        existing.firstOrNull()?.jsonObject?.let { return@withContext it.toPullRequest() }
        val created = requestJson(
            "POST",
            "/repos/$owner/$repo/pulls",
            buildJsonObject {
                put("title", title)
                put("body", body)
                put("head", head)
                put("base", base)
                put("draft", draft)
            },
        ).jsonObject
        created.toPullRequest()
    }

    suspend fun openPullRequests(owner: String, repo: String, limit: Int = 5): List<PullRequest> = withContext(Dispatchers.IO) {
        val arr = requestJson("GET", "/repos/$owner/$repo/pulls?state=open&per_page=${limit.coerceIn(1, 100)}").jsonArray
        arr.mapNotNull { el -> (el as? JsonObject)?.let { o -> runCatching { o.toPullRequest() }.getOrNull() } }
    }

    suspend fun latestRuns(owner: String, repo: String, headSha: String): List<WorkflowRun> = withContext(Dispatchers.IO) {
        val obj = requestJson("GET", "/repos/$owner/$repo/actions/runs?head_sha=$headSha&per_page=10").jsonObject
        val runs = obj["workflow_runs"] as? JsonArray ?: return@withContext emptyList()
        runs.mapNotNull { (it as? JsonObject)?.toWorkflowRun() }
    }

    suspend fun recentRuns(owner: String, repo: String, limit: Int = 5): List<WorkflowRun> = withContext(Dispatchers.IO) {
        val obj = requestJson("GET", "/repos/$owner/$repo/actions/runs?per_page=${limit.coerceIn(1, 100)}").jsonObject
        val runs = obj["workflow_runs"] as? JsonArray ?: return@withContext emptyList()
        runs.mapNotNull { (it as? JsonObject)?.toWorkflowRun() }
    }

    suspend fun failedJobLog(
        owner: String,
        repo: String,
        runId: Long,
        maxLines: Int = 150,
        maxChars: Int = 6000,
    ): String = withContext(Dispatchers.IO) {
        val obj = requestJson("GET", "/repos/$owner/$repo/actions/runs/$runId/jobs").jsonObject
        val jobs = obj["jobs"] as? JsonArray ?: return@withContext ""
        val failed = jobs.mapNotNull { it as? JsonObject }.firstOrNull { it.str("conclusion") == "failure" }
            ?: return@withContext ""
        val jobId = failed["id"]?.jsonPrimitive?.longOrNull ?: return@withContext ""
        val url = "${apiBase.trimEnd('/')}/repos/$owner/$repo/actions/jobs/$jobId/logs"
        val conn = openFollowingRedirects(url, accept = "application/vnd.github+json")
        try {
            if (conn.responseCode !in 200..299) throw errorFrom(conn)
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val trimmed = text.lines().takeLast(maxLines).joinToString("\n").takeLast(maxChars)
            SecretScrubber.scrub(trimmed, tokenProvider())
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Puts a pull request into the main version, only if exactly [expectedHeadSha] was built on exactly
     * [expectedBaseSha] and its checks passed. Otherwise it says why not, or brings the change up to date first.
     */
    suspend fun squashMerge(
        owner: String,
        repo: String,
        prNumber: Int,
        expectedBaseSha: String,
        expectedHeadSha: String,
        defaultBranch: String,
        branchToDelete: String,
        commitTitle: String,
        waitMs: Long = 1_500,
    ): MergeResult = withContext(Dispatchers.IO) {
        requireChorusBranch(branchToDelete)
        val runs = runCatching { latestRuns(owner, repo, expectedHeadSha) }
            .getOrElse { return@withContext MergeResult.Failed(scrub(it.message ?: "Could not read the checks")) }
        runs.firstOrNull { it.failed }?.let { return@withContext MergeResult.CheckFailed(it.name) }
        if (runs.any { it.status != "completed" }) return@withContext MergeResult.StillChecking
        val nowSha = runCatching { defaultBranchSha(owner, repo, defaultBranch) }
            .getOrElse { return@withContext MergeResult.Failed(scrub(it.message ?: "Could not check $defaultBranch")) }
        if (nowSha != expectedBaseSha) {
            try {
                requestJson("PUT", "/repos/$owner/$repo/pulls/$prNumber/update-branch", buildJsonObject { put("expected_head_sha", expectedHeadSha) })
            } catch (e: GitHubException) {
                return@withContext if (e.statusCode == 422) MergeResult.Clash else MergeResult.Failed(scrub(e.message ?: "Could not bring it up to date"))
            }
            // GitHub does this a moment later, and only then the change has its new place.
            repeat(12) {
                delay(waitMs)
                val head = runCatching { branchSha(owner, repo, branchToDelete) }.getOrNull()
                if (head != null && head != expectedHeadSha) return@withContext MergeResult.CaughtUp(nowSha, head)
            }
            return@withContext MergeResult.Failed("GitHub is still bringing it up to date")
        }
        val obj = runCatching {
            requestJson(
                "PUT",
                "/repos/$owner/$repo/pulls/$prNumber/merge",
                buildJsonObject {
                    put("merge_method", "squash")
                    put("commit_title", commitTitle)
                    put("sha", expectedHeadSha)
                },
            ).jsonObject
        }.getOrElse { return@withContext MergeResult.Failed(scrub(it.message ?: "Merge failed")) }
        val mergedSha = obj.str("sha") ?: expectedBaseSha
        runCatching { deleteBranch(owner, repo, branchToDelete) }
        MergeResult.Merged(mergedSha)
    }

    suspend fun deleteBranch(owner: String, repo: String, branch: String): Unit = withContext(Dispatchers.IO) {
        requireChorusBranch(branch)
        val conn = open("DELETE", "${apiBase.trimEnd('/')}/repos/$owner/$repo/git/refs/heads/$branch", "application/vnd.github+json", sendAuth = true)
        try {
            if (conn.responseCode !in listOf(200, 204, 404)) throw errorFrom(conn)
        } finally {
            conn.disconnect()
        }
    }

    suspend fun createRepo(name: String, description: String, isPrivate: Boolean = true): GitHubRepo = withContext(Dispatchers.IO) {
        val o = requestJson(
            "POST",
            "/user/repos",
            buildJsonObject {
                put("name", name)
                put("description", description)
                put("private", isPrivate)
                put("auto_init", true)
            },
        ).jsonObject
        val fullName = o.str("full_name") ?: throw GitHubException(500, "Missing full_name for created repo")
        GitHubRepo(
            fullName = fullName,
            owner = (o["owner"] as? JsonObject)?.str("login") ?: fullName.substringBefore('/'),
            name = o.str("name") ?: name,
            description = o.str("description").orEmpty(),
            defaultBranch = o.str("default_branch") ?: "main",
            isPrivate = o["private"]?.jsonPrimitive?.booleanOrNull ?: isPrivate,
            updatedAt = o.str("updated_at").orEmpty(),
        )
    }

    private fun requestJson(method: String, path: String, body: JsonElement? = null): JsonElement {
        val url = "${apiBase.trimEnd('/')}$path"
        var conn: HttpURLConnection? = null
        try {
            conn = open(method, url, "application/vnd.github+json", sendAuth = true)
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            if (conn.responseCode !in 200..299) throw errorFrom(conn)
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (text.isBlank()) return JsonObject(emptyMap())
            return json.parseToJsonElement(text)
        } catch (e: GitHubException) {
            throw e
        } catch (e: Exception) {
            throw GitHubException(0, scrub(e.message ?: "Network error"))
        } finally {
            conn?.disconnect()
        }
    }

    /** Android's OkHttp HttpURLConnection supports PATCH directly; desktop JDK throws ProtocolException, so fall back to raw HTTP/1.1. */
    private fun patchJson(path: String, body: JsonElement): JsonElement {
        return try {
            requestJson("PATCH", path, body)
        } catch (_: java.net.ProtocolException) {
            rawPatchJson(path, body)
        } catch (e: GitHubException) {
            if (e.statusCode != 0 || e.message?.contains("PATCH", ignoreCase = true) != true) throw e
            rawPatchJson(path, body)
        }
    }

    private fun rawPatchJson(path: String, body: JsonElement): JsonElement {
        val uri = URI("${apiBase.trimEnd('/')}$path")
        val isTls = uri.scheme.equals("https", true)
        val port = if (uri.port != -1) uri.port else if (isTls) 443 else 80
        val payload = body.toString().toByteArray(Charsets.UTF_8)
        val sock = if (isTls) javax.net.ssl.SSLSocketFactory.getDefault().createSocket(uri.host, port)
        else java.net.Socket(uri.host, port)
        sock.use { s ->
            s.soTimeout = timeoutMs
            val target = uri.rawPath + (uri.rawQuery?.let { "?$it" } ?: "")
            val token = tokenProvider()?.trim()
            val reqHead = buildString {
                append("PATCH $target HTTP/1.1\r\n")
                append("Host: ${uri.host}${if (uri.port != -1) ":${uri.port}" else ""}\r\n")
                append("Accept: application/vnd.github+json\r\n")
                append("X-GitHub-Api-Version: 2022-11-28\r\n")
                append("User-Agent: SemaChorus-Android\r\n")
                if (!token.isNullOrBlank() && shouldSendAuth(uri.toString())) append("Authorization: Bearer $token\r\n")
                append("Content-Type: application/json; charset=utf-8\r\n")
                append("Content-Length: ${payload.size}\r\n")
                append("Connection: close\r\n\r\n")
            }
            val out = s.getOutputStream()
            out.write(reqHead.toByteArray(Charsets.ISO_8859_1))
            out.write(payload)
            out.flush()
            val raw = s.getInputStream().bufferedReader(Charsets.UTF_8).readText()
            val splitIdx = raw.indexOf("\r\n\r\n")
            val head = if (splitIdx >= 0) raw.substring(0, splitIdx) else raw
            val respBody = if (splitIdx >= 0) raw.substring(splitIdx + 4) else ""
            val code = head.lineSequence().firstOrNull()?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: 500
            if (code !in 200..299) {
                val msg = runCatching { json.parseToJsonElement(respBody).jsonObject.str("message") }.getOrNull()
                    ?: respBody.take(240).ifBlank { "HTTP $code" }
                throw GitHubException(code, scrub(msg))
            }
            return if (respBody.isBlank()) JsonObject(emptyMap()) else json.parseToJsonElement(respBody)
        }
    }

    private fun openFollowingRedirects(startUrl: String, accept: String): HttpURLConnection {
        var url = startUrl
        repeat(6) {
            val sendAuth = shouldSendAuth(url)
            val conn = open("GET", url, accept, sendAuth)
            conn.instanceFollowRedirects = false
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw GitHubException(code, "Redirect missing Location header")
                url = URI(url).resolve(loc).toString()
                return@repeat
            }
            return conn
        }
        throw GitHubException(310, "Too many redirects")
    }

    private fun open(method: String, url: String, accept: String, sendAuth: Boolean): HttpURLConnection {
        val conn = URI(url).toURL().openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = timeoutMs
        conn.readTimeout = timeoutMs
        conn.setRequestProperty("Accept", accept)
        conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        conn.setRequestProperty("User-Agent", "SemaChorus-Android")
        if (sendAuth) {
            val token = tokenProvider()?.trim()
            if (!token.isNullOrBlank()) conn.setRequestProperty("Authorization", "Bearer $token")
        }
        return conn
    }

    /** Only send the GitHub PAT to the configured API origin, github.com, or api.github.com. */
    private fun shouldSendAuth(url: String): Boolean {
        val u = runCatching { URI(url) }.getOrNull() ?: return false
        val host = u.host?.lowercase() ?: return false
        val port = if (u.port != -1) u.port else if (u.scheme.equals("https", true)) 443 else 80
        if (host == baseHost && port == basePort && u.scheme.equals(baseUri?.scheme, true)) return true
        return u.scheme.equals("https", true) && (host == "api.github.com" || host == "github.com")
    }

    private fun errorFrom(conn: HttpURLConnection): GitHubException {
        val code = conn.responseCode
        val raw = runCatching { conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } }.getOrNull().orEmpty()
        val msg = runCatching { json.parseToJsonElement(raw).jsonObject.str("message") }.getOrNull()
            ?: raw.take(240).ifBlank { "HTTP $code" }
        return GitHubException(code, scrub(msg))
    }

    private fun scrub(text: String) = SecretScrubber.scrub(text, tokenProvider())

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.toPullRequest() = PullRequest(
        number = this["number"]?.jsonPrimitive?.intOrNull ?: throw GitHubException(500, "Missing PR number"),
        htmlUrl = str("html_url").orEmpty(),
        state = str("state").orEmpty(),
        headSha = (this["head"] as? JsonObject)?.str("sha").orEmpty(),
        title = str("title").orEmpty(),
        headRef = (this["head"] as? JsonObject)?.str("ref").orEmpty(),
    )

    private fun JsonObject.toWorkflowRun(): WorkflowRun? {
        return WorkflowRun(
            id = this["id"]?.jsonPrimitive?.longOrNull ?: return null,
            name = str("name") ?: "Check",
            status = str("status").orEmpty(),
            conclusion = str("conclusion"),
            htmlUrl = str("html_url").orEmpty(),
            headSha = str("head_sha").orEmpty(),
        )
    }

    companion object {
        private const val MAX_ENTRY_BYTES = 2L * 1024 * 1024

        fun requireChorusBranch(branch: String) {
            require(branch.startsWith("chorus/") && branch.length > "chorus/".length && branch != "main" && branch != "master" && !branch.contains("..")) {
                "Refusing to write to protected or invalid branch: $branch"
            }
        }

        internal fun normalizeRepoPath(path: String): String {
            val clean = path.replace('\\', '/').trimStart('/')
            require(clean.isNotEmpty() && clean.split('/').none { it == ".." || it == "." || it.isEmpty() }) {
                "Invalid repository path: $path"
            }
            return clean
        }

        /** Clean POSIX/ustar + PAX long-path tar extractor that strips the single top-level repo folder. */
        internal fun extractTar(input: InputStream, destDir: File) {
            val header = ByteArray(512)
            var paxPath: String? = null
            var gnuLongName: String? = null
            val destCanonical = destDir.canonicalFile

            while (readFully(input, header)) {
                if (header.all { it == 0.toByte() }) break
                val rawName = tarString(header, 0, 100)
                val prefix = tarString(header, 345, 155)
                val size = parseTarSize(header, 124, 12)
                val typeFlag = header[156].toInt().toChar()

                val data = readEntryData(input, size)
                val pad = (512 - (size % 512)) % 512
                if (pad > 0) skipFully(input, pad)

                when (typeFlag) {
                    'x' -> {
                        paxPath = parsePaxPath(data) ?: paxPath
                        continue
                    }
                    'L' -> {
                        gnuLongName = String(data, Charsets.UTF_8).trimEnd('\u0000', '\n')
                        continue
                    }
                    'g' -> continue // global PAX header
                }

                val fullName = (paxPath ?: gnuLongName ?: if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName)
                    .replace('\\', '/')
                    .trimStart('/')
                paxPath = null
                gnuLongName = null

                val rel = fullName.substringAfter('/', "")
                if (rel.isEmpty() || rel.endsWith('/')) continue
                val parts = rel.split('/')
                if (parts.any { it == ".." || it == ".git" || it.isEmpty() }) continue
                if (typeFlag != '0' && typeFlag != '\u0000') continue // skip symlinks, hardlinks, devices
                if (data.size.toLong() > MAX_ENTRY_BYTES) continue

                val target = File(destCanonical, rel).canonicalFile
                if (!target.path.startsWith(destCanonical.path + File.separator)) continue
                target.parentFile?.mkdirs()
                target.writeBytes(data)
            }
        }

        private fun readFully(input: InputStream, buf: ByteArray): Boolean {
            var offset = 0
            while (offset < buf.size) {
                val n = input.read(buf, offset, buf.size - offset)
                if (n < 0) return false
                offset += n
            }
            return true
        }

        private fun readEntryData(input: InputStream, size: Long): ByteArray {
            if (size <= 0L) return ByteArray(0)
            if (size > MAX_ENTRY_BYTES) {
                skipFully(input, size)
                return ByteArray(0)
            }
            val out = ByteArrayOutputStream(size.toInt())
            val buf = ByteArray(8192)
            var rem = size
            while (rem > 0) {
                val n = input.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
                if (n < 0) throw IOException("Truncated tar entry")
                out.write(buf, 0, n)
                rem -= n
            }
            return out.toByteArray()
        }

        private fun skipFully(input: InputStream, count: Long) {
            var rem = count
            val scratch = ByteArray(8192)
            while (rem > 0) {
                val skipped = input.skip(rem)
                if (skipped > 0) {
                    rem -= skipped
                } else {
                    val n = input.read(scratch, 0, minOf(scratch.size.toLong(), rem).toInt())
                    if (n < 0) break
                    rem -= n
                }
            }
        }

        private fun tarString(buf: ByteArray, offset: Int, length: Int): String {
            var end = offset
            while (end < offset + length && buf[end] != 0.toByte()) end++
            return String(buf, offset, end - offset, Charsets.UTF_8)
        }

        private fun parseTarSize(buf: ByteArray, offset: Int, length: Int): Long {
            val s = tarString(buf, offset, length).trim()
            if (s.isEmpty()) return 0L
            return s.toLongOrNull(8) ?: 0L
        }

        private fun parsePaxPath(data: ByteArray): String? {
            val text = String(data, Charsets.UTF_8)
            for (line in text.lines()) {
                val eq = line.indexOf('=')
                if (eq <= 0) continue
                val key = line.substringBefore('=').substringAfter(' ')
                if (key == "path") return line.substring(eq + 1)
            }
            return null
        }
    }
}
