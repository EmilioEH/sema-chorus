package com.emilioeh.semachorus.work

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

/**
 * Asks an online helper one thing, the MCP way: a web search, or Google's coding docs. It can only read. What comes
 * back is text from strangers, so it is never treated as an instruction: see talk/Lookup.kt.
 */
class Mcp(private val address: String, private val timeoutMs: Int = 20_000) {
    private val json = Json { ignoreUnknownKeys = true }
    private var session: String? = null
    private var id = 0

    /** The words that came back. Throws an [IOException] when nothing did. */
    suspend fun call(tool: String, arguments: JsonObject): String = withContext(Dispatchers.IO) {
        val ask = buildJsonObject { put("name", tool); put("arguments", arguments) }
        val said = try { send("tools/call", ask) } catch (e: NeedsHello) { hello(); send("tools/call", ask) }
        val result = said["result"] as? JsonObject ?: throw IOException((said["error"] as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull?.take(200) ?: "no answer")
        val text = (result["content"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }.joinToString("\n")
        if (result["isError"]?.jsonPrimitive?.booleanOrNull == true) throw IOException(text.take(200))
        text
    }

    /** Some helpers want to be greeted before they answer. */
    private fun hello() {
        send("initialize", buildJsonObject { put("protocolVersion", "2025-06-18"); putJsonObject("capabilities") {}; putJsonObject("clientInfo") { put("name", "SemaChorus"); put("version", "1") } })
        send("notifications/initialized", null)
    }

    private class NeedsHello : IOException("greet first")

    private fun send(method: String, params: JsonObject?): JsonObject {
        val note = method.startsWith("notifications/")
        val conn = URI(address).toURL().openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"; conn.connectTimeout = timeoutMs; conn.readTimeout = timeoutMs; conn.doOutput = true
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Content-Type", "application/json"); conn.setRequestProperty("Accept", "application/json, text/event-stream"); conn.setRequestProperty("User-Agent", "SemaChorus-Android")
            session?.let { conn.setRequestProperty("Mcp-Session-Id", it) }
            val body = buildJsonObject { put("jsonrpc", "2.0"); if (!note) put("id", ++id); put("method", method); if (params != null) put("params", params) }
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = conn.responseCode
            if (method == "initialize") session = conn.getHeaderField("Mcp-Session-Id")
            if (note && code in 200..299) return JsonObject(emptyMap())
            if (code == 400 || code == 404) { if (method == "tools/call" && session == null) throw NeedsHello() }
            if (code == 429) throw IOException("too many questions for now")
            if (code !in 200..299) throw IOException("it said $code")
            val text = conn.inputStream.bufferedReader().use { it.readText().take(400_000) }
            // One answer, or a stream of them with "data:" in front. The one with the result counts.
            val said = if (text.trimStart().startsWith("{")) listOf(text) else text.lines().filter { it.startsWith("data:") }.map { it.removePrefix("data:").trim() }
            return said.mapNotNull { runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull() }.lastOrNull { "result" in it || "error" in it } ?: throw IOException("no answer")
        } finally { conn.disconnect() }
    }
}
