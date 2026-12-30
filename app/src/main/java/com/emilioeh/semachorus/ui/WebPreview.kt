package com.emilioeh.semachorus.ui

import android.annotation.SuppressLint
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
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
import com.emilioeh.semachorus.work.Page
import com.emilioeh.semachorus.work.WebFiles
import java.io.File

/**
 * A web app from this phone, running. It gets its own files and nothing else: no other site, no files of this app, and
 * nothing that another project saved. See [WebFiles].
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun RealWebPreview(webRootPath: String, projectId: String, modifier: Modifier = Modifier) {
    val root = remember(webRootPath) { File(webRootPath).canonicalFile }
    val host = remember(projectId) { Page.host(projectId) }
    var broke by remember(webRootPath) { mutableStateOf<String?>(null) }
    Column(modifier.fillMaxSize()) {
        broke?.let {
            Say("Something in it broke: $it", Type.small, Brick, Modifier.fillMaxWidth().background(paint.raised).padding(horizontal = 16.dp, vertical = 8.dp), lines = 3)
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
                            if (msg.messageLevel() == ConsoleMessage.MessageLevel.ERROR && "favicon" !in msg.message()) broke = msg.message().take(180)
                            return true
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.host?.lowercase() != host
                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) = WebFiles.serve(root, host, request.url)
                    }
                    loadUrl("https://$host/")
                }
            },
            onRelease = { it.destroy() },
        )
    }
}
