package com.emilioeh.semachorus

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.emilioeh.semachorus.talk.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.URI

/** llama-server inside the app, on a real Android, with a tiny model (.github/workflows/server.yml). Skipped without `tiny`, the address of the model. */
@RunWith(AndroidJUnit4::class)
class ServerTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val from = InstrumentationRegistry.getArguments().getString("tiny")
    private val file = File(context.filesDir, "tiny.gguf")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val slot = EngineSlot(context, scope)
    private val notes = mutableMapOf<String, String?>()
    private val chip = Chip("test", object : Chip.Notes { override fun get(key: String) = notes[key]; override fun set(key: String, value: String?) { notes[key] = value } })
    private val thinker by lazy { Thinker(context, scope, slot, { if (it == file.name) file to ModelFile("Tiny", file.name, file.length(), "", "", context = 4096) else null }, { chip }) }

    @Before fun model() { assumeTrue("no model asked for", from != null)
        if (!file.exists()) { val part = File(file.path + ".part"); URI(from!!).toURL().openStream().use { i -> part.outputStream().use { i.copyTo(it) } }; check(part.renameTo(file)) } }

    /** What the server wrote, for the log of a test that failed. */
    @After fun last() { runCatching { File(context.cacheDir, "server/err").readLines().takeLast(25).forEach { log("err: $it") } } }

    private fun body(ask: String, most: Int, think: Int = 0, schema: String? = null) = buildJsonObject {
        putJsonArray("messages") { addJsonObject { put("role", "user"); put("content", ask) } }; put("max_tokens", most + think); put("temperature", 0)
        putJsonObject("chat_template_kwargs") { put("enable_thinking", think > 0) }; if (think > 0) put("thinking_budget_tokens", think)
        schema?.let { putJsonObject("response_format") { put("type", "json_schema"); putJsonObject("json_schema") { put("name", "reply"); put("strict", true); put("schema", Json.parseToJsonElement(it)) } } }
    }.toString()
    private fun String.message() = Json.parseToJsonElement(this).jsonObject["choices"]!!.jsonArray[0].jsonObject["message"]!!.jsonObject
    private fun log(s: String) = println("SERVER $s").also { android.util.Log.i("ServerTest", s) }

    @Test fun answersInTheFormOfTheNightShift() = runBlocking {
        val began = System.nanoTime()
        val a = thinker.answer("tiny.gguf", body("Name a color and a number.", 60, schema = """{"type":"object","properties":{"color":{"type":"string"},"number":{"type":"integer"}},"required":["color","number"],"additionalProperties":false}"""))
        log("first answer after ${(System.nanoTime() - began) / 1_000_000} ms: ${a.message()["content"]}")
        val o = Json.parseToJsonElement(a.message()["content"]!!.jsonPrimitive.content).jsonObject; assertEquals(setOf("color", "number"), o.keys)
        // Thinking has a limit, and there is an answer after it.
        val b = thinker.answer("tiny.gguf", body("How many legs do three cats have?", 80, think = 60)).also { log("thought: ${it.message()}") }
        assertTrue(b.message()["content"]!!.jsonPrimitive.content.isNotBlank()); assertTrue(b.message()["reasoning_content"]!!.jsonPrimitive.content.length in 1..700)
        slot.letGo()
    }

    @Test fun nobodyElseGetsAnAnswer() = runBlocking {
        thinker.answer("tiny.gguf", body("Say hi.", 5))
        val pid = File(context.cacheDir, "server/pid").readText().trim(); val port = File("/proc/$pid/cmdline").exists()
        assertTrue("the server runs in a process of its own", port && pid.toInt() != android.os.Process.myPid())
        val err = File(context.cacheDir, "server/err").readText(); val at = Regex("listening on http://(?:127\\.0\\.0\\.1|localhost):(\\d+)").find(err)!!.groupValues[1]
        val c = URI("http://127.0.0.1:$at/v1/chat/completions").toURL().openConnection() as java.net.HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body("hi", 5).toByteArray()) }
        assertEquals(401, c.responseCode); assertFalse("the key isn't in the log", Regex("[0-9a-f]{48}").containsMatchIn(err))
        slot.letGo(); delay(1_500); assertFalse("the process is gone", File("/proc/$pid").exists())
    }

    @Test fun aStopIsAStopAndAFallIsMended() = runBlocking {
        thinker.answer("tiny.gguf", body("Say hi.", 5))
        val long = scope.async { thinker.answer("tiny.gguf", body("Write a very long story about a boat.", 3000)) }
        delay(3_000); long.cancelAndJoin()
        val t = System.nanoTime(); thinker.answer("tiny.gguf", body("Say hi.", 5)); val ms = (System.nanoTime() - t) / 1_000_000; log("after a stop: $ms ms"); assertTrue("it went on writing for nobody: $ms ms", ms < 15_000)
        // Android closes it halfway. The question is asked again in a new one.
        val pid = File(context.cacheDir, "server/pid").readText().trim().toInt()
        val again = scope.async { thinker.answer("tiny.gguf", body("Count from 1 to 60.", 200)) }
        delay(1_500); android.os.Process.killProcess(pid); assertTrue(again.await().message()["content"]!!.jsonPrimitive.content.isNotBlank())
        assertNotEquals(pid, File(context.cacheDir, "server/pid").readText().trim().toInt())
        // Too much for its memory: said right away, and not tried twice.
        val e = runCatching { thinker.answer("tiny.gguf", body("word ".repeat(9_000), 10)) }.exceptionOrNull(); log("too long: $e"); assertTrue("$e", e is Server.Refused && e.code == 400)
        slot.letGo()
    }

    /** A whole job over the bridge: the bench is a map of files, the thinking is real. */
    @Test fun answersTheBench() = runBlocking {
        val files = java.util.TreeMap<String, String>(); var asked = 0
        fun ask(n: Int) { files["ask/%04d.json".format(n)] = """{"model":"tiny.gguf","body":${body("What is $n plus $n?", 20)}}""" }
        val door = object : com.emilioeh.semachorus.work.Door {
            override suspend fun version() = files.hashCode().toString()
            override suspend fun files(version: String) = files.mapValues { it.key }
            override suspend fun read(id: String) = files.getValue(id).toByteArray()
            override suspend fun add(path: String, text: String) = files.putIfAbsent(path, text) == null
        }
        val folder = File(context.cacheDir, "bench").apply { deleteRecursively() }
        val end = com.emilioeh.semachorus.work.Bench(door, folder, thinker::answer, { thinker.holds }, pause = { delay(200); when (++asked) { 1 -> { ask(1); ask(2) }; 2 -> ask(3); 3 -> files["result/result.json"] = """{"right":true,"says":["It works"]}""" } }).run()
        assertTrue("$end", end is com.emilioeh.semachorus.work.Ending.Finished); assertEquals(3, files.keys.count { it.startsWith("answer/") })
        files.filterKeys { it.startsWith("answer/") }.values.forEach { a -> val o = Json.parseToJsonElement(a).jsonObject; log("to the bench: ${o["answer"]!!.toString().message()["content"]} in ${o["seconds"]} s") }
        slot.letGo()
    }
}
