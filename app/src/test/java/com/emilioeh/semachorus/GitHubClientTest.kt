package com.emilioeh.semachorus

import com.emilioeh.semachorus.work.FileChange
import com.emilioeh.semachorus.work.GitHubClient
import com.emilioeh.semachorus.work.GitHubDoor
import com.emilioeh.semachorus.work.GitHubException
import com.emilioeh.semachorus.work.MemoryTokenStore
import com.emilioeh.semachorus.work.MergeResult
import com.emilioeh.semachorus.work.SecretScrubber
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.thread

private data class MockReq(val method: String, val path: String, val headers: Map<String, String>, val body: String)
private data class MockRes(val code: Int, val body: ByteArray = ByteArray(0), val headers: Map<String, String> = emptyMap())

/** Minimal JDK ServerSocket HTTP/1.1 server so tests avoid hidden com.sun.net.httpserver modules. */
private class MiniHttpServer(private val handler: (MockReq) -> MockRes) {
    private val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    private val running = AtomicBoolean(true)
    val port get() = socket.localPort
    val baseUrl get() = "http://127.0.0.1:$port"

    private val worker = thread(isDaemon = true) {
        while (running.get()) {
            val client = runCatching { socket.accept() }.getOrNull() ?: break
            thread(isDaemon = true) {
                client.use { s ->
                    s.soTimeout = 5_000
                    val inp = BufferedInputStream(s.getInputStream())
                    fun readLine(): String? {
                        val b = ByteArrayOutputStream()
                        while (true) {
                            val ch = inp.read()
                            if (ch < 0) return if (b.size() == 0) null else b.toString("ISO_8859_1")
                            if (ch == '\n'.code) break
                            if (ch != '\r'.code) b.write(ch)
                        }
                        return b.toString("ISO_8859_1")
                    }
                    val reqLine = readLine() ?: return@use
                    val parts = reqLine.split(' ')
                    if (parts.size < 2) return@use
                    val method = parts[0]
                    val path = parts[1].substringBefore('?')
                    val headers = linkedMapOf<String, String>()
                    while (true) {
                        val h = readLine() ?: break
                        if (h.isEmpty()) break
                        val idx = h.indexOf(':')
                        if (idx > 0) headers[h.substring(0, idx).trim().lowercase()] = h.substring(idx + 1).trim()
                    }
                    val len = headers["content-length"]?.toIntOrNull() ?: 0
                    val bodyBytes = ByteArray(len)
                    var read = 0
                    while (read < len) {
                        val n = inp.read(bodyBytes, read, len - read)
                        if (n < 0) break
                        read += n
                    }
                    val res = handler(MockReq(method, path, headers, String(bodyBytes, 0, read, Charsets.UTF_8)))
                    val out = s.getOutputStream()
                    val head = buildString {
                        append("HTTP/1.1 ${res.code} OK\r\n")
                        append("Connection: close\r\n")
                        append("Content-Length: ${res.body.size}\r\n")
                        res.headers.forEach { (k, v) -> append("$k: $v\r\n") }
                        append("\r\n")
                    }
                    out.write(head.toByteArray(Charsets.ISO_8859_1))
                    if (res.body.isNotEmpty()) out.write(res.body)
                    out.flush()
                }
            }
        }
    }

    fun stop() {
        running.set(false)
        runCatching { socket.close() }
        runCatching { worker.join(500) }
    }
}

class GitHubClientTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: MiniHttpServer
    private lateinit var externalServer: MiniHttpServer
    private val secretToken = "github_pat_1234567890abcdefghijklmnop"
    @Volatile private var externalSawAuth: String? = null
    private val seenRequests = mutableListOf<String>()
    @Volatile private var currentMainSha = "base-sha-1"
    @Volatile private var patchRefStatus = 404
    @Volatile private var lastPushForce: String? = null
    @Volatile private var deletedRef: String? = null
    @Volatile private var checks = """{"id":1,"name":"Checks","status":"completed","conclusion":"success"}"""
    @Volatile private var branchHead = "commit-sha"
    @Volatile private var updateStatus = 202
    @Volatile private var mergeBody = ""
    @Volatile private var treeBody = ""
    @Volatile private var commitBody = ""

    @Before fun setUp() {
        externalSawAuth = null
        seenRequests.clear()
        currentMainSha = "base-sha-1"
        patchRefStatus = 404
        lastPushForce = null
        deletedRef = null

        externalServer = MiniHttpServer { req ->
            externalSawAuth = req.headers["authorization"]
            when (req.path) {
                "/archive.tar.gz" -> MockRes(200, makeTestTarGz(), mapOf("Content-Type" to "application/gzip"))
                "/job-log" -> {
                    val lines = (1..200).joinToString("\n") { "line $it" } + "\nFAIL token=$secretToken\n"
                    MockRes(200, lines.toByteArray(Charsets.UTF_8), mapOf("Content-Type" to "text/plain"))
                }
                else -> MockRes(404)
            }
        }

        server = MiniHttpServer { req ->
            synchronized(seenRequests) { seenRequests += "${req.method} ${req.path}" }
            fun json(code: Int, text: String) = MockRes(code, text.toByteArray(Charsets.UTF_8), mapOf("Content-Type" to "application/json"))
            when {
                req.method == "GET" && req.path == "/user" ->
                    json(200, """{"login":"emilio","name":"Emilio"}""")
                req.method == "GET" && req.path == "/user/repos" ->
                    json(200, """[{"full_name":"emilio/demo","name":"demo","owner":{"login":"emilio"},"description":"Demo app","default_branch":"main","private":false,"updated_at":"2026-12-29T00:00:00Z"}]""")
                req.method == "GET" && req.path == "/repos/emilio/demo/git/ref/heads/main" ->
                    json(200, """{"object":{"sha":"$currentMainSha"}}""")
                req.method == "GET" && req.path == "/repos/emilio/demo/tarball/base-sha-1" ->
                    MockRes(302, headers = mapOf("Location" to "${externalServer.baseUrl}/archive.tar.gz"))
                req.method == "POST" && req.path == "/repos/emilio/demo/git/blobs" ->
                    json(201, """{"sha":"blob-sha"}""")
                req.method == "GET" && req.path == "/repos/emilio/demo/actions/runs" -> json(200, """{"workflow_runs":[$checks]}""")
                req.method == "GET" && req.path.startsWith("/repos/emilio/demo/git/ref/heads/chorus/") -> if (branchHead.isEmpty()) json(404, """{"message":"Not Found"}""") else json(200, """{"object":{"sha":"$branchHead"}}""")
                req.method == "PUT" && req.path == "/repos/emilio/demo/pulls/7/update-branch" -> { if (updateStatus == 202) branchHead = "caught-up"; json(updateStatus, """{"message":"x"}""") }
                req.method == "POST" && req.path == "/repos/emilio/demo/git/trees" ->
                    json(201.also { treeBody = req.body }, """{"sha":"tree-sha"}""")
                req.method == "POST" && req.path == "/repos/emilio/demo/git/commits" ->
                    json(201.also { commitBody = req.body }, """{"sha":"commit-sha"}""")
                req.method == "PATCH" && req.path.startsWith("/repos/emilio/demo/git/refs/heads/chorus/") -> {
                    lastPushForce = Regex("\"force\"\\s*:\\s*(true|false)").find(req.body)?.groupValues?.get(1)
                    json(patchRefStatus, if (patchRefStatus == 200) """{"object":{"sha":"commit-sha"}}""" else """{"message":"Not Found"}""")
                }
                req.method == "POST" && req.path == "/repos/emilio/demo/git/refs" -> {
                    if (patchRefStatus == 200) json(422, """{"message":"Reference already exists"}""")
                    else json(201, """{"object":{"sha":"commit-sha"}}""")
                }
                req.method == "GET" && req.path == "/repos/emilio/demo/pulls" ->
                    json(200, """[]""")
                req.method == "POST" && req.path == "/repos/emilio/demo/pulls" ->
                    json(201, """{"number":7,"html_url":"https://github.com/emilio/demo/pull/7","state":"open","head":{"sha":"commit-sha"}}""")
                req.method == "PUT" && req.path == "/repos/emilio/demo/pulls/7/merge" ->
                    json(200.also { mergeBody = req.body }, """{"sha":"merged-sha"}""")
                req.method == "DELETE" && req.path.startsWith("/repos/emilio/demo/git/refs/heads/chorus/") -> {
                    deletedRef = req.path.substringAfter("/heads/")
                    MockRes(204)
                }
                req.method == "GET" && req.path == "/repos/emilio/demo/actions/runs/99/jobs" ->
                    json(200, """{"jobs":[{"id":501,"conclusion":"failure"}]}""")
                req.method == "GET" && req.path == "/repos/emilio/demo/actions/jobs/501/logs" ->
                    MockRes(302, headers = mapOf("Location" to "${externalServer.baseUrl}/job-log"))
                req.method == "GET" && req.path == "/repos/emilio/demo/git/trees/v1" ->
                    json(200, """{"truncated":false,"tree":[{"path":"ask","type":"tree","sha":"t1"},{"path":"ask/0001.json","type":"blob","sha":"b1"},{"path":"job.json","type":"blob","sha":"b2"}]}""")
                req.method == "GET" && req.path == "/repos/emilio/demo/git/trees/huge" -> json(200, """{"truncated":true,"tree":[]}""")
                req.method == "GET" && req.path == "/repos/emilio/demo/git/blobs/b1" -> json(200, """{"encoding":"base64","content":"eyJhIjox\nfQ==\n"}""")
                req.method == "PUT" && req.path.startsWith("/repos/emilio/demo/contents/") -> { mergeBody = req.body
                    when (req.path.substringAfterLast('/')) { "0001.json" -> json(201, """{"content":{}}"""); "0002.json" -> json(422, """{"message":"Invalid request.\n\n\"sha\" wasn't supplied."}"""); else -> json(409, """{"message":"is at b but expected a"}""") } }
                else -> json(400, """{"message":"Unexpected ${req.method} ${req.path} leaked=$secretToken"}""")
            }
        }
    }

    @After fun tearDown() {
        server.stop()
        externalServer.stop()
    }

    @Test fun filesOfABranchAreReadAndAdded() = runBlocking {
        val client = GitHubClient({ secretToken }, apiBase = server.baseUrl); val door = GitHubDoor(client, "emilio", "demo", "chorus/bench-1")
        assertEquals(mapOf("ask/0001.json" to "b1", "job.json" to "b2"), door.files("v1")); assertEquals("{\"a\":1}", door.read("b1").decodeToString())
        assertTrue(runCatching { door.files("huge") }.exceptionOrNull() is GitHubException)
        assertTrue(door.add("answer/0001.json", "{}")); assertTrue("chorus/bench-1" in mergeBody && "e30=" in mergeBody); assertTrue("GitHub must not start anything for an answer", "[skip ci]" in mergeBody)
        assertFalse("the first answer stays", door.add("answer/0002.json", "{}")); assertEquals(409, (runCatching { door.add("answer/0003.json", "{}") }.exceptionOrNull() as GitHubException).statusCode)
        assertTrue("never the main version", runCatching { client.addFile("emilio", "demo", "main", "a.json", "{}", "x") }.exceptionOrNull() is IllegalArgumentException)
        branchHead = ""; assertNull(door.version()); branchHead = "commit-sha"
    }

    @Test fun secretScrubberRedactsTokens() {
        val raw = "Error using $secretToken and ghp_abcdefghijklmnopqrstuvwxyz123456"
        val clean = SecretScrubber.scrub(raw, secretToken)
        assertFalse(clean.contains(secretToken))
        assertFalse(clean.contains("ghp_"))
        assertTrue(clean.contains("[redacted]"))
    }

    @Test fun tarballExtractsSafelyAndStripsTopFolderAndAuthOnRedirect() = runBlocking {
        val client = GitHubClient({ secretToken }, apiBase = server.baseUrl)
        val dest = tmp.newFolder("tar-out")
        client.downloadTarball("emilio", "demo", "base-sha-1", dest)

        assertNull("Auth header must not leak across redirect", externalSawAuth)
        assertTrue(File(dest, "README.md").exists())
        assertEquals("hello", File(dest, "README.md").readText())
        assertTrue(File(dest, "a/very/long/nested/file.txt").exists())
        assertFalse(File(dest, ".git/config").exists())
        assertFalse(File(tmp.root, "evil.txt").exists())
    }

    @Test fun protectsMainAndEnforcesForceFalseAndMainMovedCheck() = runBlocking {
        val store = MemoryTokenStore(secretToken)
        val client = GitHubClient({ store.get() }, apiBase = server.baseUrl)

        assertEquals("emilio", client.me().login)
        assertEquals("emilio/demo", client.repos().single().fullName)

        try {
            client.pushBranch("emilio", "demo", "main", "base-sha-1", listOf(FileChange("a.txt", "x")), "msg")
            fail("Expected protected branch error")
        } catch (_: IllegalArgumentException) {}

        try {
            client.deleteBranch("emilio", "demo", "main")
            fail("Expected protected branch error")
        } catch (_: IllegalArgumentException) {}

        val sha = client.pushBranch("emilio", "demo", "chorus/job-1", "base-sha-1", listOf(FileChange("a.txt", "x"), FileChange("old.txt", null)), "feat")
        assertEquals("commit-sha", sha)
        assertTrue(seenRequests.contains("POST /repos/emilio/demo/git/refs"))

        patchRefStatus = 200
        val sha2 = client.pushBranch("emilio", "demo", "chorus/job-1", "commit-sha", listOf(FileChange("b.txt", "y")), "feat2")
        assertEquals("commit-sha", sha2)
        assertEquals("false", lastPushForce)
        assertTrue(seenRequests.contains("PATCH /repos/emilio/demo/git/refs/heads/chorus/job-1"))

        val pr = client.ensurePullRequest("emilio", "demo", "chorus/job-1", "main", "Title", "Body")
        assertEquals(7, pr.number)

        suspend fun merge() = client.squashMerge("emilio", "demo", 7, "base-sha-1", "commit-sha", "main", "chorus/job-1", "Title", waitMs = 1)
        // Nothing goes into the main version while a check fails or still runs.
        checks = """{"id":1,"name":"Checks","status":"in_progress","conclusion":null}"""
        assertEquals(MergeResult.StillChecking, merge())
        checks = """{"id":1,"name":"Checks","status":"completed","conclusion":"failure"}"""
        assertEquals(MergeResult.CheckFailed("Checks"), merge())
        checks = """{"id":1,"name":"Checks","status":"completed","conclusion":"success"}"""

        // The main version moved: bring the change up to date first, and say so when both touched the same lines.
        currentMainSha = "someone-pushed-new-main"
        updateStatus = 422; assertEquals(MergeResult.Clash, merge())
        updateStatus = 202; assertEquals(MergeResult.CaughtUp("someone-pushed-new-main", "caught-up"), merge())
        assertEquals("", mergeBody)

        currentMainSha = "base-sha-1"
        assertEquals(MergeResult.Merged("merged-sha"), merge())
        assertTrue("Only the version that was checked gets merged", "\"sha\":\"commit-sha\"" in mergeBody)
        assertEquals("chorus/job-1", deletedRef)
    }

    @Test fun aFixComesAfterTheBuildBeforeIt() = runBlocking {
        val client = GitHubClient({ secretToken }, apiBase = server.baseUrl)
        branchHead = ""; assertNull(client.branchSha("emilio", "demo", "chorus/job-1"))
        branchHead = "first-build"; assertEquals("first-build", client.branchSha("emilio", "demo", "chorus/job-1"))
        client.pushBranch("emilio", "demo", "chorus/job-1", "first-build", listOf(FileChange("a.txt", "x")), "fix", treeBase = "base-sha-1")
        assertTrue("first-build" in commitBody); assertTrue("\"base_tree\":\"base-sha-1\"" in treeBody)
    }

    @Test fun failedJobLogTrimsAndScrubsTokens() = runBlocking {
        val client = GitHubClient({ secretToken }, apiBase = server.baseUrl)
        val log = client.failedJobLog("emilio", "demo", 99L, maxLines = 15, maxChars = 600)
        assertNull("Auth header must not leak to log storage redirect", externalSawAuth)
        assertTrue(log.lines().size <= 15)
        assertTrue(log.contains("FAIL token=[redacted]"))
        assertFalse(log.contains(secretToken))
    }

    @Test fun errorMessageScrubsLeakedToken() = runBlocking {
        val client = GitHubClient({ secretToken }, apiBase = server.baseUrl)
        try {
            client.defaultBranchSha("emilio", "missing", "nope")
            fail("Expected GitHubException")
        } catch (e: GitHubException) {
            assertEquals(400, e.statusCode)
            assertFalse(e.message.orEmpty().contains(secretToken))
            assertTrue(e.message.orEmpty().contains("[redacted]"))
        }
    }

    @Test fun openPullRequestsAndRecentRunsParseTitleHeadRefAndRuns() = runBlocking {
        val prServer = MiniHttpServer { req ->
            fun json(text: String) = MockRes(200, text.toByteArray(Charsets.UTF_8), mapOf("Content-Type" to "application/json"))
            when {
                req.method == "GET" && req.path == "/repos/emilio/demo/pulls" ->
                    json("""[{"number":12,"title":"Add map pill","html_url":"https://github.com/emilio/demo/pull/12","state":"open","head":{"sha":"abc123","ref":"chorus/map-pill"}}]""")
                req.method == "GET" && req.path == "/repos/emilio/demo/actions/runs" ->
                    json("""{"workflow_runs":[{"id":42,"name":"Checks","status":"completed","conclusion":"failure","html_url":"https://github.com/emilio/demo/actions/runs/42","head_sha":"abc123"}]}""")
                else -> MockRes(404)
            }
        }
        try {
            val c = GitHubClient({ secretToken }, apiBase = prServer.baseUrl)
            val prs = c.openPullRequests("emilio", "demo", limit = 3)
            assertEquals(1, prs.size)
            assertEquals(12, prs.single().number)
            assertEquals("Add map pill", prs.single().title)
            assertEquals("chorus/map-pill", prs.single().headRef)
            val runs = c.recentRuns("emilio", "demo", limit = 3)
            assertEquals(1, runs.size)
            assertEquals("Checks", runs.single().name)
            assertTrue(runs.single().failed)
        } finally {
            prServer.stop()
        }
    }

    private fun makeTestTarGz(): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { gz ->
            fun writeEntry(name: String, content: String, type: Char = '0') {
                val data = content.toByteArray(Charsets.UTF_8)
                val header = ByteArray(512)
                name.toByteArray(Charsets.UTF_8).copyInto(header, 0, 0, minOf(name.length, 100))
                "0000644\u0000".toByteArray().copyInto(header, 100)
                "0000000\u0000".toByteArray().copyInto(header, 108)
                "0000000\u0000".toByteArray().copyInto(header, 116)
                data.size.toString(8).padStart(11, '0').toByteArray().copyInto(header, 124)
                "00000000000\u0000".toByteArray().copyInto(header, 136)
                header[156] = type.code.toByte()
                "ustar\u000000".toByteArray().copyInto(header, 257)
                gz.write(header)
                if (data.isNotEmpty()) {
                    gz.write(data)
                    val pad = (512 - (data.size % 512)) % 512
                    if (pad > 0) gz.write(ByteArray(pad))
                }
            }
            writeEntry("emilio-demo-sha/README.md", "hello")
            val paxPath = "emilio-demo-sha/a/very/long/nested/file.txt"
            val paxLine = "path=$paxPath\n"
            val paxEntry = "${paxLine.toByteArray().size + 3} $paxLine"
            writeEntry("PaxHeader", paxEntry, type = 'x')
            writeEntry("short", "nested-content")
            writeEntry("emilio-demo-sha/.git/config", "secret")
            writeEntry("emilio-demo-sha/../../evil.txt", "bad")
            gz.write(ByteArray(1024))
        }
        return baos.toByteArray()
    }
}
