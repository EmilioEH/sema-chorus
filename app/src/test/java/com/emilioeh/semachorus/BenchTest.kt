package com.emilioeh.semachorus

import com.emilioeh.semachorus.work.*
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.time.Instant

/** The phone's side of the bridge (docs/bridge.md), against a branch that lives in memory. */
class BenchTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Branch : Door {
        val files = sortedMapOf<String, String>(); var steps = 0; var gone = false
        val fails = ArrayDeque<Exception>(); val failsToAdd = ArrayDeque<Exception>(); var listed = 0
        fun put(path: String, text: String) { files[path] = text; steps++ }
        override suspend fun version(): String? { fails.removeFirstOrNull()?.let { throw it }; return if (gone) null else "v$steps" }
        override suspend fun files(version: String): Map<String, String> { listed++; return files.mapValues { it.key + "@" + it.value } }
        override suspend fun read(id: String) = id.substringAfter('@').toByteArray()
        override suspend fun add(path: String, text: String): Boolean { failsToAdd.removeFirstOrNull()?.let { throw it }; if (path in files) return false; put(path, text); return true }
        fun answer(n: String) = Json.parseToJsonElement(files.getValue("answer/$n.json")).jsonObject
    }
    private val spark = "Spark.gguf"; private val qwen = "Qwen.gguf"
    private var clock = 1_000_000_000_000L
    private val branch = Branch(); private val asked = mutableListOf<String>(); private val news = mutableListOf<BenchNews>()
    private var loaded: String? = null; private var phone = Trouble()
    /** What the bench does while the phone waits. */
    private val meanwhile = ArrayDeque<() -> Unit>()
    private var think: suspend (String, String) -> String = { m, b -> """{"by":"$m","to":${b.length}}""" }

    private fun ask(n: String, model: String, body: String = """{"messages":[]}""") = branch.put("ask/$n.json", """{"model":"$model","body":$body}""")
    private fun status(state: String, says: String = "") = branch.put("status.json", Json.encodeToString(BenchStatus(state, says, Instant.ofEpochMilli(clock).toString())))
    private fun result(r: BenchResult = BenchResult(right = true, says = listOf("The box keeps its width"))) = branch.put("result/result.json", Json.encodeToString(r))
    private fun bench() = Bench(branch, tmp.root.resolve("job"), { m, b -> asked += m; loaded = m; clock += 2_500; think(m, b) }, { loaded }, { phone }, { clock }, { clock += it; meanwhile.removeFirstOrNull()?.invoke(); yield() }, { if (it is IllegalArgumentException) "too long" else null }, { news += it })
    private fun run() = runBlocking { withTimeout(5_000) { bench().run() } }

    @Test fun answersEveryQuestionAndBringsTheResult() {
        meanwhile += { status("building", "Building Cudo") }
        meanwhile += { status("asking", "Trying version 1"); ask("0001", spark, """{"messages":[{"role":"user","content":"Hi"}],"max_tokens":3}""") }
        meanwhile += { branch.put("result/before.png", "old"); branch.put("result/after.png", "new"); branch.put("result/notes.txt", "x"); result() }
        val end = run() as Ending.Finished
        assertTrue(end.result.right); assertEquals(setOf("before.png", "after.png"), end.pictures.keys); assertEquals("new", end.pictures["after.png"]!!.decodeToString())
        val a = branch.answer("0001"); assertEquals(spark, a["answer"]!!.jsonObject["by"]!!.jsonPrimitive.content); assertEquals(2.5, a["seconds"]!!.jsonPrimitive.double, 0.0)
        assertTrue(news.any { it.says == "Building Cudo" }); assertTrue(news.any { it.thinking }); assertEquals(1, news.last().answered); assertFalse(news.last().thinking)
    }

    @Test fun theModelThatIsLoadedGoesFirst() {
        ask("0001", qwen); ask("0002", spark); ask("0003", qwen); ask("0004", spark); loaded = spark; meanwhile += { result() }
        run(); assertEquals(listOf(spark, spark, qwen, qwen), asked); assertEquals(4, branch.files.keys.count { it.startsWith("answer/") })
    }

    @Test fun aDroppedConnectionLosesNothing() {
        ask("0001", spark); branch.fails += listOf(IOException("no route"), IOException("no route")); branch.failsToAdd += listOf(IOException("reset"), GitHubException(409, "is at 1 but expected 2"))
        repeat(4) { meanwhile += {} }; meanwhile += { result() }
        assertTrue(run() is Ending.Finished); assertEquals("asked only once", listOf(spark), asked); assertTrue(news.any { it.waits == "the connection dropped" }); assertNull(news.last().waits)
    }

    @Test fun cutOffAndOnAgain() = runBlocking {
        ask("0001", spark); ask("0002", spark)
        think = { m, _ -> if (asked.size == 2) awaitCancellation(); """{"by":"$m"}""" }
        val first = launch(Dispatchers.Default) { bench().run() }; while (asked.size < 2) delay(5); first.cancelAndJoin()
        assertEquals(setOf("answer/0001.json"), branch.files.keys.filter { it.startsWith("answer") }.toSet())
        meanwhile += { result() }; assertTrue(bench().run() is Ending.Finished); assertEquals(3, asked.size); assertTrue("answer/0002.json" in branch.files)
        // An answer that was finished, but not sent any more, is sent the next time.
        ask("0003", spark); branch.files.remove("result/result.json"); tmp.root.resolve("job/0003.json").writeText("""{"answer":{"kept":true}}"""); meanwhile += { result() }
        bench().run(); assertEquals(3, asked.size); assertTrue(branch.answer("0003")["answer"]!!.jsonObject["kept"]!!.jsonPrimitive.boolean)
    }

    @Test fun whatCantBeAnsweredIsSaid() {
        ask("0001", spark); branch.put("ask/0002.json", "{broken"); ask("0003", spark); branch.put("ask/3.json", "{}"); branch.put("ask/0004.json.tmp", "{}")
        think = { _, _ -> if (asked.size == 1) throw IllegalArgumentException("the request exceeds the context") else throw IllegalStateException("I need the model Spark.gguf") }; meanwhile += { result() }
        run(); assertEquals("too long", branch.answer("0001")["error"]!!.jsonPrimitive.content); assertEquals("I can't read the question", branch.answer("0002")["error"]!!.jsonPrimitive.content)
        assertTrue("Spark" in branch.answer("0003")["error"]!!.jsonPrimitive.content); assertEquals(3, branch.files.keys.count { it.startsWith("answer/") })
    }

    @Test fun waitsWhileThePhoneIsHotOrLow() {
        ask("0001", spark); phone = Trouble(hot = true); meanwhile += { phone = Trouble(lowBattery = true) }; meanwhile += { assertTrue(asked.isEmpty()); phone = Trouble() }; meanwhile += { result() }
        run(); assertEquals(1, asked.size); assertEquals(listOf("the phone is too warm", "the battery is under 20%"), news.mapNotNull { it.waits }.distinct())
    }

    @Test fun endsWhenThereIsNothingToWaitFor() {
        status("building"); assertEquals("the computer at GitHub went quiet", (run() as Ending.Failed).why)
        status("failed", "Cudo didn't build"); assertEquals("Cudo didn't build", (run() as Ending.Failed).why)
        branch.fails += GitHubException(401, "Bad credentials"); assertTrue("Bad credentials" in (run() as Ending.Failed).why)
        branch.gone = true; assertTrue(run() is Ending.Failed)
    }

    @Test fun looksOnlyWhenSomethingChanged() { status("building"); repeat(20) { meanwhile += {} }; meanwhile += { result() }; run(); assertEquals(2, branch.listed) }

    @Test fun callingItOffIsSaid() = runBlocking { bench().stop(); assertEquals("{}", branch.files["stop.json"]); branch.failsToAdd += IOException("no route"); bench().stop() }
}
