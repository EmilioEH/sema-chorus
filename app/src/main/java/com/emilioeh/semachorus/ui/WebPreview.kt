package com.emilioeh.semachorus.ui

import android.annotation.SuppressLint
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.net.URLConnection

private const val LOCAL_ORIGIN = "sema.local"

/**
 * Sandboxed live preview of a local web app workspace.
 * Serves files only from [webRootPath] under https://sema.local/ and blocks external navigation.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun RealWebPreview(webRootPath: String, modifier: Modifier = Modifier) {
    val root = remember(webRootPath) { File(webRootPath).canonicalFile }
    var jsError by remember(webRootPath) { mutableStateOf<String?>(null) }
    Column(modifier.fillMaxSize()) {
        jsError?.let { err ->
            Say(
                "Preview error: $err",
                Type.small,
                Brick,
                Modifier.fillMaxWidth().background(paint.raised).padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(msg: ConsoleMessage): Boolean {
                            if (msg.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                                jsError = msg.message().take(180)
                            }
                            return true
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            return request.url.host?.lowercase() != LOCAL_ORIGIN
                        }

                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                            val uri = request.url
                            if (uri.host?.lowercase() != LOCAL_ORIGIN) {
                                return WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                            }
                            val rawPath = uri.path.orEmpty().trimStart('/').ifEmpty { "index.html" }
                            val target = runCatching { File(root, rawPath).canonicalFile }.getOrNull()
                            if (target == null || !target.path.startsWith(root.path + File.separator) || !target.isFile) {
                                return WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                            }
                            val mime = mimeOf(target)
                            return WebResourceResponse(mime, if (mime.startsWith("text/") || mime.contains("javascript") || mime.contains("json")) "utf-8" else null, FileInputStream(target))
                        }
                    }
                    loadUrl("https://$LOCAL_ORIGIN/index.html")
                }
            },
        )
    }
}

private fun mimeOf(file: File): String = when (file.extension.lowercase()) {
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
