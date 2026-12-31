package com.emilioeh.semachorus

import com.emilioeh.semachorus.ai.CantStart
import com.emilioeh.semachorus.ai.CoderBrain
import com.emilioeh.semachorus.ai.SampleBrain
import com.emilioeh.semachorus.ai.SampleWorld
import com.emilioeh.semachorus.ai.Work
import com.emilioeh.semachorus.talk.Talker
import com.emilioeh.semachorus.work.GitHubClient
import com.emilioeh.semachorus.work.PageCheck
import com.emilioeh.semachorus.work.PageReport
import com.emilioeh.semachorus.work.Workspace
import kotlinx.coroutines.flow.toList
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
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.thread

private class ScriptedCoderTalker(
    private val sayFn: (Int, String) -> String,
    private val chooseFn: (Int, String, String) -> List<Float> = { _, _, letters -> List(letters.length) { if (it == 0) 0.9f else 0.1f } },
) : Talker {
    val sayCalls = AtomicInteger(0)
    val chooseCalls = AtomicInteger(0)
    val prompts = mutableListOf<String>()

    override suspend fun choose(prompt: String, letters: String): List<Float> {
        prompts += prompt
        return chooseFn(chooseCalls.incrementAndGet(), prompt, letters)
    }

    override suspend fun say(prompt: String, most: Int, heat: Float, seed: Int): String {
        prompts += prompt
        return sayFn(sayCalls.incrementAndGet(), prompt)
    }
}

private class CoderMockServer(private val handler: (String, String, String) -> Pair<Int, ByteArray>) {
    private val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    private val running = AtomicBoolean(true)
    val baseUrl get() = "http://127.0.0.1:${socket.localPort}"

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
                    val (code, resBody) = handler(method, path, String(bodyBytes, 0, read, Charsets.UTF_8))
                    val out = s.getOutputStream()
                    val head = "HTTP/1.1 $code OK\r\nConnection: close\r\nContent-Length: ${resBody.size}\r\n\r\n"
                    out.write(head.toByteArray(Charsets.ISO_8859_1))
                    if (resBody.isNotEmpty()) out.write(resBody)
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

class CoderBrainTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: CoderMockServer
    private lateinit var github: GitHubClient
    private val secretToken = "github_pat_secretCoderTestToken123456"
    private val pushCount = AtomicInteger(0)
    private var logSawSecret = false

    @Before fun setUp() {
        pushCount.set(0)
        logSawSecret = false
        server = CoderMockServer { method, path, body ->
            when {
                method == "GET" && path == "/repos/emilio/demo/git/ref/heads/main" ->
                    200 to """{"object":{"sha":"base-123"}}""".toByteArray()
                method == "GET" && path.startsWith("/repos/emilio/demo/git/ref/heads/chorus/") ->
                    if (pushCount.get() == 0) 404 to """{"message":"Not Found"}""".toByteArray() else 200 to """{"object":{"sha":"commit-${pushCount.get()}"}}""".toByteArray()
                method == "GET" && path == "/repos/emilio/demo/tarball/base-123" ->
                    200 to makeTarGz("emilio-demo-base/README.md" to "# Demo\n", "emilio-demo-base/app.js" to "export function greet() { return 'hi'; }\n")
                method == "POST" && path == "/repos/emilio/demo/git/blobs" ->
                    201 to """{"sha":"blob-${pushCount.get()}"}""".toByteArray()
                method == "POST" && path == "/repos/emilio/demo/git/trees" ->
                    201 to """{"sha":"tree-1"}""".toByteArray()
                method == "POST" && path == "/repos/emilio/demo/git/commits" -> {
                    val n = pushCount.incrementAndGet()
                    201 to """{"sha":"commit-$n"}""".toByteArray()
                }
                method == "POST" && path == "/repos/emilio/demo/git/refs" -> {
                    if (pushCount.get() == 1) 201 to """{"ref":"refs/heads/chorus/test"}""".toByteArray()
                    else 422 to """{"message":"Reference already exists"}""".toByteArray()
                }
                method == "PATCH" && path.startsWith("/repos/emilio/demo/git/refs/heads/chorus/") ->
                    200 to """{"object":{"sha":"commit-${pushCount.get()}"}}""".toByteArray()
                method == "GET" && path == "/repos/emilio/demo/pulls" ->
                    200 to """[]""".toByteArray()
                method == "POST" && path == "/repos/emilio/demo/pulls" ->
                    201 to """{"number":7,"html_url":"https://github.com/emilio/demo/pull/7","state":"open","head":{"sha":"commit-1"}}""".toByteArray()
                method == "GET" && path == "/repos/emilio/demo/actions/runs" -> {
                    val n = pushCount.get()
                    if (n == 1) 200 to """{"workflow_runs":[{"id":101,"name":"Checks","status":"completed","conclusion":"failure","html_url":"https://github.com/emilio/demo/actions/runs/101","head_sha":"commit-1"}]}""".toByteArray()
                    else 200 to """{"workflow_runs":[{"id":102,"name":"Checks","status":"completed","conclusion":"success","html_url":"https://github.com/emilio/demo/actions/runs/102","head_sha":"commit-2"}]}""".toByteArray()
                }
                method == "GET" && path == "/repos/emilio/demo/actions/runs/101/jobs" ->
                    200 to """{"jobs":[{"id":201,"name":"test","conclusion":"failure"}]}""".toByteArray()
                method == "GET" && path == "/repos/emilio/demo/actions/jobs/201/logs" ->
                    200 to "FAIL SyntaxError in app.js token=$secretToken\n".toByteArray()
                else -> 404 to """{"message":"Not found: $method $path"}""".toByteArray()
            }
        }
        github = GitHubClient(tokenProvider = { secretToken }, apiBase = server.baseUrl)
    }

    @After fun tearDown() {
        server.stop()
    }

    @Test fun buildsNewOfflineWebAppWithLivePreviewAndDiff() = runBlocking {
        val wsDir = tmp.newFolder("ws-web")
        val talker = ScriptedCoderTalker(sayFn = { n, prompt ->
            when {
                "Return ONLY JSON with this shape" in prompt -> """
                    {"title":"Tip Split","youGet":["Splits bill cleanly"],"notNow":["Online sync"],"watchFor":"Rounding","screen":"a box for the bill","does":"works out the tip","example":"100 and 20 make 120"}
                """.trimIndent()
                "Your step: Write the page" in prompt -> "<write path=\"index.html\">\n<!doctype html><title>Tip</title><input id=\"bill\"><script src=\"app.js\"></script>\n</write>\n<write path=\"app.js\">\nfunction total(a, b) { return a + (a * b / 100); }\n</write>\n<done/>"
                else -> "<write path=\"style.css\">\nbody { font-size: 20px; }\n</write>\n<done/>"
            }
        })
        val brain = CoderBrain(talker, wsDir, github, hasGitHubToken = { false }, ready = { true }, ciPollIntervalMs = 1L)
        val project = Project("p100", "Tip Split", "Simple bill splitter")
        val job = Job(101, "p100", "Tip Split", "Build a tip splitter web app with blue buttons", newProject = true)
        val world = World(projects = listOf(project), jobs = listOf(job), welcomed = true)

        val plan = brain.plan(job, world)
        assertEquals("Tip Split", plan.title)
        assertEquals(listOf("Plan", "Write", "Look", "Build"), plan.steps.map { it.short })
        assertTrue("100 and 20 make 120" in plan.steps[1].instructions)
        val plannedJob = job.copy(steps = plan.steps, plan = plan.doc, workspaceId = plan.workspaceId)

        val writeEvents = brain.work(plan.steps[1], plannedJob, world).toList()
        assertTrue(writeEvents.any { it == Work.Done })
        assertEquals(Work.Done, brain.work(plan.steps[2], plannedJob, world).toList().last())
        assertTrue("the second step sees what the first one wrote", "id=\"bill\"" in talker.prompts.last())

        val buildEvents = brain.work(plan.steps[3], plannedJob, world).toList()
        val built = buildEvents.filterIsInstance<Work.Built>().single()
        assertTrue(built.realBuild)
        assertNotNull(built.webPreviewPath)
        assertTrue(File(built.webPreviewPath!!, "index.html").isFile)
        assertTrue(built.diff.contains("function total"))
    }

    @Test fun editsGitHubRepoOpensPrAutoFixesCiFailureAndScrubsSecretLog() = runBlocking {
        val wsDir = tmp.newFolder("ws-gh")
        val talker = ScriptedCoderTalker(sayFn = { _, prompt ->
            if (secretToken in prompt) logSawSecret = true
            when {
                "Explore the repository briefly" in prompt -> "<done/>"
                "Return ONLY JSON with this shape" in prompt -> """
                    {"title":"Friendly greeting","youGet":["Updates greet text"],"notNow":["Other files"],"watchFor":"Tests","steps":[{"short":"Edit","title":"Update greet","ownedPaths":["app.js"],"instructions":"Change greeting","doneWhen":["Returns hello"]}]}
                """.trimIndent()
                "GitHub Actions check 'Checks' failed" in prompt -> """
                    <edit path="app.js">
                    <find>return 'hello';</find>
                    <replace>return 'hello world';</replace>
                    </edit>
                    <done/>
                """.trimIndent()
                else -> """
                    <edit path="app.js">
                    <find>return 'hi';</find>
                    <replace>return 'hello';</replace>
                    </edit>
                    <done/>
                """.trimIndent()
            }
        })
        val brain = CoderBrain(talker, wsDir, github, hasGitHubToken = { true }, ready = { true }, ciPollIntervalMs = 1L, ciMaxWaitMs = 5_000L)
        val project = Project("p200", "emilio/demo", "Demo repo", repo = "emilio/demo")
        val job = Job(201, "p200", "Friendly greeting", "Update greeting text")
        val world = World(projects = listOf(project), jobs = listOf(job), welcomed = true)

        val plan = brain.plan(job, world)
        assertTrue(plan.branch!!.startsWith("chorus/"))
        assertEquals("base-123", plan.baseSha)
        val plannedJob = job.copy(steps = plan.steps, plan = plan.doc, workspaceId = plan.workspaceId, branch = plan.branch, baseSha = plan.baseSha)

        val editEvents = brain.work(plan.steps[1], plannedJob, world).toList()
        assertTrue(editEvents.any { it == Work.Done })

        val buildEvents = brain.work(plan.steps[2], plannedJob, world).toList()
        val built = buildEvents.filterIsInstance<Work.Built>().single()
        assertTrue(built.realBuild)
        assertEquals("https://github.com/emilio/demo/pull/7", built.prUrl)
        assertEquals(7, built.prNumber)
        assertEquals(2, pushCount.get())
        assertFalse("Secret token must be scrubbed before entering coder prompts", logSawSecret)
        assertTrue(built.findings.any { it.good && "passed" in it.text })
    }

    @Test fun teamModeRunsBestOfTwoWithSwapDebiasedJudgeAndPostsWhiteboardNote() = runBlocking {
        val wsDir = tmp.newFolder("ws-team")
        val talker = ScriptedCoderTalker(
            sayFn = { n, _ ->
                if (n == 1) """{"title":"Plan A","youGet":["A"],"notNow":["X"],"watchFor":"W","screen":"a","does":"Do A"}"""
                else """{"title":"Plan B","youGet":["B"],"notNow":["X"],"watchFor":"W","screen":"b","does":"Do B"}"""
            },
            chooseFn = { call, _, _ -> if (call == 1) listOf(0.2f, 0.8f) else listOf(0.9f, 0.1f) }, // prefers B in both orders
        )
        val brain = CoderBrain(talker, wsDir, github, hasGitHubToken = { false }, ready = { true })
        val project = Project("p300", "Team App", "Test team mode")
        val job = Job(301, "p300", "Team App", "Build a habit timer", team = true, newProject = true)
        val world = World(projects = listOf(project), jobs = listOf(job), welcomed = true)

        val plan = brain.plan(job, world)
        assertEquals("Plan B", plan.title)
        assertEquals(2, talker.chooseCalls.get())
        assertTrue(plan.notes.any { it.second.contains("plan B") })
    }

    @Test fun blocksWorkflowAndOutOfScopeEditsAndPreservesSampleProjects() = runBlocking {
        val wsDir = tmp.newFolder("ws-sec")
        val talker = ScriptedCoderTalker(sayFn = { _, _ ->
            """
                <write path=".github/workflows/ci.yml">
                name: Hack
                </write>
                <write path="other.js">
                export const bad = 1;
                </write>
                <done/>
            """.trimIndent()
        })
        val brain = CoderBrain(talker, wsDir, github, hasGitHubToken = { false }, ready = { true })
        val project = Project("p400", "Safe App", "Safety check")
        val job = Job(401, "p400", "Safe App", "Edit safely", workspaceId = "ws-safe")
        val ws = Workspace(File(wsDir, "ws-safe"))
        ws.initWebStarter("Safe App")
        val step = Step(2, "Write", "Edit allowed", group = 2, ownedPaths = listOf("app.js"))
        val events = brain.work(step, job, World(projects = listOf(project), jobs = listOf(job))).toList()
        assertTrue(events.any { it is Work.Line && ".github/workflows/ci.yml didn't fit" in it.text })
        assertFalse(File(ws.workDir, ".github/workflows/ci.yml").exists())
        assertFalse(File(ws.workDir, "other.js").exists())

        // Only blocked edits, so nothing changed, and that is never called done.
        assertTrue(events.none { it == Work.Done } || events.any { it is Work.Line && "Nothing was left" in it.text })
        val build = brain.work(Step(3, "Build", "Open it", group = 3), job, World(projects = listOf(project), jobs = listOf(job))).toList()
        assertEquals("There's nothing to build", (build.last() as Work.Stuck).title)

        // Built-in sample project must delegate to SampleBrain fallback.
        val sampleWorld = SampleWorld.make(1_798_531_200_000L)
        assertFalse(brain.isRealJob(sampleWorld.jobs.first(), sampleWorld))
        val fallbackBrain = SampleBrain(pace = 0)
        val delegated = CoderBrain(talker, wsDir, github, hasGitHubToken = { false }, ready = { true }, fallback = fallbackBrain)
        val samplePlan = delegated.plan(sampleWorld.jobs.first(), sampleWorld)
        assertNull(samplePlan.workspaceId)
    }

    private val planned = """{"title":"Tip Split","youGet":["Splits a bill"],"notNow":[],"watchFor":"Rounding","screen":"one box","does":"adds the tip"}"""

    @Test fun ownProjectsNeverGetMadeUpWork() = runBlocking {
        val none = ScriptedCoderTalker(sayFn = { _, _ -> error("no model") })
        val job = Job(1, "p1", "Tips", "a tip app", newProject = true)
        val world = World(projects = listOf(Project("p1", "Tips", "tips")), jobs = listOf(job))
        fun missing(brain: CoderBrain, w: World) = runBlocking { runCatching { brain.plan(w.jobs[0], w) }.exceptionOrNull() as CantStart }
        assertEquals(Missing.CODER, missing(CoderBrain(none, tmp.newFolder("a"), github, { false }, ready = { false }), world).missing)
        // A project from GitHub without GitHub isn't a new web app.
        assertEquals(Missing.GITHUB, missing(CoderBrain(none, tmp.newFolder("b"), github, { false }, ready = { true }), world.copy(projects = listOf(Project("p1", "emilio/demo", "", repo = "emilio/demo")))).missing)
    }

    @Test fun opensThePageForRealAndFixesWhatBreaks() = runBlocking {
        val dir = tmp.newFolder("ws-page"); var fixes = 0
        val talker = ScriptedCoderTalker(sayFn = { _, prompt ->
            when {
                "Return ONLY JSON with this shape" in prompt -> planned
                "This went wrong" in prompt -> { fixes++; assertTrue("total is not defined" in prompt); "<write path=\"app.js\">\nfunction total() { return 1; }\n</write><done/>" }
                else -> "<write path=\"index.html\">\n<p>Tips</p><script src=\"app.js\"></script>\n</write><write path=\"app.js\">\ntotal();\n</write><done/>"
            }
        })
        val check = PageCheck { root -> if ("function total" in File(root, "app.js").readText()) PageReport(shows = 40, buttons = 3, pressed = 3) else PageReport(listOf("app.js, line 1: Uncaught ReferenceError: total is not defined"), shows = 9) }
        val brain = CoderBrain(talker, dir, github, { false }, ready = { true }, pageCheck = check)
        val job = Job(5, "p5", "Tips", "a tip app", newProject = true); val world = World(projects = listOf(Project("p5", "Tips", "tips")), jobs = listOf(job))
        val plan = brain.plan(job, world); val ready = job.copy(steps = plan.steps, plan = plan.doc, workspaceId = plan.workspaceId)
        brain.work(plan.steps[1], ready, world).toList()
        val build = plan.steps.last(); val built = brain.work(build, ready, world).toList().last() as Work.Built
        assertEquals(1, fixes); assertNull(built.fix); assertEquals("It opens without errors", built.findings[0].text); assertEquals("I pressed all 3 buttons, and nothing broke", built.findings[1].text)
        // What can't be fixed is said, and not covered up.
        val stubborn = CoderBrain(talker, dir, github, { false }, ready = { true }, pageCheck = { PageReport(listOf("app.js, line 1: Uncaught ReferenceError: total is not defined")) })
        val bad = stubborn.work(build, ready, world).toList().last() as Work.Built
        assertEquals("Fix it", bad.fix); assertTrue(bad.findings.all { it.problem })
        // The next job starts from the version you kept, and only its own change counts as one.
        val kept = world.copy(projects = world.projects.map { it.copy(kept = plan.workspaceId) })
        val next = Job(6, "p5", "Round up", "round it up"); val nextPlan = brain.plan(next, kept)
        val ws = Workspace(File(dir, nextPlan.workspaceId!!))
        assertTrue("function total" in File(ws.workDir, "app.js").readText()); assertTrue(ws.changes().isEmpty())
    }

    private fun makeTarGz(vararg entries: Pair<String, String>): ByteArray {
        val tar = ByteArrayOutputStream()
        for ((name, content) in entries) {
            val data = content.toByteArray(Charsets.UTF_8)
            val header = ByteArray(512)
            name.toByteArray(Charsets.UTF_8).copyInto(header, 0)
            "0000644\u0000".toByteArray().copyInto(header, 100)
            "0000000\u0000".toByteArray().copyInto(header, 108)
            "0000000\u0000".toByteArray().copyInto(header, 116)
            String.format("%011o\u0000", data.size).toByteArray().copyInto(header, 124)
            "00000000000\u0000".toByteArray().copyInto(header, 136)
            "        ".toByteArray().copyInto(header, 148)
            header[156] = '0'.code.toByte()
            "ustar\u000000".toByteArray().copyInto(header, 257)
            val chksum = header.sumOf { it.toInt() and 0xFF }
            String.format("%06o\u0000 ", chksum).toByteArray().copyInto(header, 148)
            tar.write(header)
            tar.write(data)
            val pad = (512 - (data.size % 512)) % 512
            if (pad > 0) tar.write(ByteArray(pad))
        }
        tar.write(ByteArray(1024))
        val gz = ByteArrayOutputStream()
        GZIPOutputStream(gz).use { it.write(tar.toByteArray()) }
        return gz.toByteArray()
    }
}
