package com.emilioeh.semachorus.work

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.net.URLConnection
import kotlin.coroutines.resume

/** The rules a web app runs under, in the preview and in the check: its own files, and nothing from the internet. */
object WebFiles {
    /** The one way out that [Page.RULES] doesn't cover. */
    private const val NO_CALLS = "<script>delete window.RTCPeerConnection;delete window.webkitRTCPeerConnection</script>"
    private val heads = listOf("<head[^>]*>", "<html[^>]*>", "<!doctype[^>]*>").map { Regex(it, RegexOption.IGNORE_CASE) }

    /** [first] runs before anything of the page itself. */
    fun serve(root: File, host: String, uri: Uri, first: String = ""): WebResourceResponse {
        if (uri.host?.lowercase() != host) return nothing(403, "Blocked")
        val name = uri.path.orEmpty().trimStart('/').ifEmpty { "index.html" }
        val file = runCatching { File(root, name).canonicalFile }.getOrNull()
        if (file == null || !file.path.startsWith(root.canonicalFile.path + File.separator) || !file.isFile) return nothing(404, "Not found")
        val type = typeOf(file)
        val body = if (type != "text/html") FileInputStream(file) else file.readText().let { page ->
            val at = heads.firstNotNullOfOrNull { it.find(page) }?.let { it.range.last + 1 } ?: 0
            ByteArrayInputStream((page.substring(0, at) + NO_CALLS + (if (first.isEmpty()) "" else "<script>$first</script>") + page.substring(at)).toByteArray())
        }
        val words = type.startsWith("text/") || type.contains("javascript") || type.contains("json")
        return WebResourceResponse(type, if (words) "utf-8" else null, 200, "OK", mapOf("Content-Security-Policy" to Page.RULES, "Cache-Control" to "no-store"), body)
    }

    private fun nothing(code: Int, why: String) = WebResourceResponse("text/plain", "utf-8", code, why, emptyMap(), ByteArrayInputStream(ByteArray(0)))

    private fun typeOf(file: File): String = when (file.extension.lowercase()) {
        "html", "htm" -> "text/html"
        "js", "mjs" -> "application/javascript"
        "css" -> "text/css"
        "json" -> "application/json"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "ico" -> "image/x-icon"
        "woff2" -> "font/woff2"
        else -> URLConnection.guessContentTypeFromName(file.name) ?: "application/octet-stream"
    }
}

/** On the phone: a browser page that is never shown. It has its own address, so nothing it types ends up in your app. */
class PhonePageCheck(private val context: Context) : PageCheck {
    private val json = Json { ignoreUnknownKeys = true }

    @SuppressLint("SetJavaScriptEnabled")
    override suspend fun check(root: File): PageReport = withContext(Dispatchers.Main) {
        val host = "check.sema.local"
        val errors = mutableListOf<String>()
        val page = WebView(context)
        try {
            var loaded = false
            page.settings.apply { javaScriptEnabled = true; domStorageEnabled = true; allowFileAccess = false; allowContentAccess = false }
            page.webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(msg: ConsoleMessage): Boolean {
                    if (msg.messageLevel() == ConsoleMessage.MessageLevel.ERROR && "favicon" !in msg.message())
                        errors += "${msg.sourceId().substringAfterLast('/').ifEmpty { "index.html" }}, line ${msg.lineNumber()}: ${msg.message().take(300)}"
                    return true
                }
                override fun onJsAlert(v: WebView, url: String, text: String, r: JsResult): Boolean { r.confirm(); return true }
                override fun onJsConfirm(v: WebView, url: String, text: String, r: JsResult): Boolean { r.confirm(); return true }
                override fun onJsPrompt(v: WebView, url: String, text: String, given: String?, r: JsPromptResult): Boolean { r.confirm("Test"); return true }
            }
            page.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.host != host
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) = WebFiles.serve(root, host, request.url, Page.CLOCK)
                override fun onPageFinished(view: WebView, url: String) { loaded = true }
            }
            val dp = context.resources.displayMetrics.density
            val w = (PageReport.NARROW * dp).toInt(); val h = (800 * dp).toInt()
            page.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            page.layout(0, 0, w, h)
            page.loadUrl("https://$host/")
            withTimeoutOrNull(8_000) { while (!loaded) delay(50) } ?: return@withContext PageReport(errors, froze = true)
            delay(900) // what the app does right after it opens
            page.run(Page.PROBE) ?: return@withContext PageReport(errors, froze = true)
            var last = PageReport(errors); var over = false
            for (i in 0 until 130) {
                delay(150)
                val said = page.run("JSON.stringify(window.__sema||null)") ?: return@withContext last.copy(errors = errors.toList(), froze = true)
                // The answer is text inside text. After a reload it is gone, and what was seen before still counts.
                val now = runCatching { json.decodeFromString<Seen>(json.decodeFromString<String>(said)) }.getOrNull() ?: return@withContext last.copy(errors = errors.toList())
                last = PageReport(errors.toList(), shows = now.shows, wide = now.wide, buttons = now.buttons, pressed = now.pressed, names = now.names, quiet = now.quiet, odd = now.odd, unseen = now.unseen, bare = now.bare, pale = now.pale, sticks = now.sticks)
                if (now.done) { over = true; break }
            }
            if (!over) return@withContext last
            // Once more from the start, and then time goes by.
            suspend fun open(ms: Long): String? { loaded = false; page.run("window.__jump&&__jump($ms)"); page.reload(); withTimeoutOrNull(8_000) { while (!loaded) delay(50) } ?: return null; delay(900); return tell(page) }
            page.run("localStorage.clear()")
            val moments = mutableListOf<String>(); var looks = emptyList<String>()
            suspend fun add(text: String?): Boolean { if (text != null) moments += text; return text != null }
            if (add(open(0)) && page.run(Page.USE) != null) {
                for (i in 0 until 40) { delay(150); if (page.run("!!(window.__used&&__used.done)") != "false") break }
                page.run(Page.LOOKS)?.let { looks = runCatching { json.decodeFromString<List<String>>(json.decodeFromString<String>(it)) }.getOrDefault(emptyList()) }
                add(tell(page)) && run { delay(Life.WATCHED * 1000L); add(tell(page)) } && add(open(Life.AWAY * 1000L)) && run { delay(Life.WATCHED * 1000L); val later = tell(page); add(open(86_400_000)) && add(later) }
            }
            if (moments.size == 6 && page.run(Page.again(last.quiet)) != null) {
                delay(300L * last.quiet.size + 700)
                page.run("JSON.stringify(window.__again?__again.changed:[])")?.let { runCatching { json.decodeFromString<List<String>>(json.decodeFromString<String>(it)) }.getOrNull() }?.let { woke -> last = last.copy(quiet = last.quiet - woke.toSet()) }
            }
            val had = errors.toList()
            if (moments.size == 6) {
                page.run("localStorage.clear()")
                if (open(0) != null && page.run(Page.ORDER) != null) {
                    for (i in 0 until 20) { delay(100); if (page.run("!!(window.__order&&__order.done)") != "false") break }
                    page.run("JSON.stringify(window.__order||null)")?.let { runCatching { json.decodeFromString<Listed>(json.decodeFromString<String>(it)) }.getOrNull() }?.let { last = last.copy(order = it.order, dated = it.dated, twice = it.twice) }
                }
            }
            last.copy(errors = had, moments = moments, looks = looks)
        } finally {
            page.destroy()
            runCatching { WebStorage.getInstance().deleteOrigin("https://$host") }
        }
    }

    @Serializable private data class Listed(val order: List<String> = emptyList(), val dated: Boolean = false, val twice: String = "")
    @Serializable private data class Seen(val shows: Int = 0, val wide: Int = 0, val buttons: Int = 0, val pressed: Int = 0, val names: List<String> = emptyList(), val quiet: List<String> = emptyList(), val odd: List<String> = emptyList(), val unseen: List<String> = emptyList(), val bare: List<String> = emptyList(), val pale: List<String> = emptyList(), val sticks: String = "", val done: Boolean = false)

    private suspend fun tell(page: WebView): String? = page.run(Page.TELL)?.let { runCatching { json.decodeFromString<String>(it) }.getOrNull() }

    /** Null when the page doesn't answer in time. */
    private suspend fun WebView.run(script: String): String? = withTimeoutOrNull(6_000) {
        suspendCancellableCoroutine { back -> evaluateJavascript(script) { if (back.isActive) back.resume(it ?: "null") } }
    }
}
