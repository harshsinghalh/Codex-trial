package io.openworkspace.android.editor

import android.net.Uri
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream
import kotlinx.coroutines.*
import org.json.JSONObject

private fun WebView.dispatch(doc: Document, message: JSONObject) {
    if (url != doc.origin + PAGE)return
    val address = JSONObject.quote(doc.origin + PAGE)
    val payload = JSONObject.quote(message.toString())
    evaluateJavascript("if(window===top && location.href===$address){window.postMessage(JSON.parse($payload),location.origin)}", null)
}

// The upstream editor requires JavaScript. Only the pinned HTTPS page can receive a file-scoped grant.
@Composable
fun Editor(doc: Document, exit: () -> Unit) {
    val bridge = remember(doc) { Bridge(doc.origin, doc.workspace, doc.file.id) }
    val secure = remember(doc) { doc.origin.startsWith("https://") && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) }
    var browser by remember { mutableStateOf<WebView?>(null) }
    var grant by remember { mutableStateOf<Grant?>(null) }
    var status by remember { mutableStateOf("Requesting file access…") }
    var discard by remember { mutableStateOf(false) }
    var waiting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var released by remember { mutableStateOf(false) }
    fun fail(label: String) {
        status = label
        error = true
        waiting = false
    }
    fun leave() {
        if (grant == null || !bridge.ready) {
            exit()
            return
        }
        val request = bridge.close()
        if (request == null || browser == null) {
            discard = true
            return
        }
        waiting = true
        status = "Waiting for the editor to save…"
        browser?.dispatch(doc, request)
    }
    BackHandler { leave() }
    LaunchedEffect(doc) {
        if (!secure) {
            fail("This editor needs HTTPS and an updated Android System WebView.")
            return@LaunchedEffect
        }
        try {
            val ticket = withContext(Dispatchers.IO) { doc.grant() }
            grant = ticket
            status = "Opening the editor…"
            delay(30000)
            if (!bridge.ready) {
                fail("The editor did not send a ready message.")
                return@LaunchedEffect
            }
            var expires = ticket.expires
            while (!released && !bridge.ended) {
                delay((expires - System.currentTimeMillis() - 45000L).coerceAtLeast(1000L))
                if (released || bridge.ended) return@LaunchedEffect
                if (bridge.closing)continue
                val next = withContext(Dispatchers.IO) { doc.grant() }
                if (released || bridge.ended)return@LaunchedEffect
                if (bridge.closing)continue
                val view = checkNotNull(browser)
                check(doc.session.active && view.url == doc.origin + PAGE)
                view.dispatch(doc, bridge.renew(next))
                expires = next.expires
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            fail("File access failed. Check your connection and workspace permissions.")
        }
    }
    LaunchedEffect(waiting) {
        if (waiting) {
            delay(20000)
            fail("Save status unknown. Keep the editor open or confirm you want to leave.")
            discard = true
        }
    }
    DisposableEffect(doc) { onDispose { released = true } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(doc.file.title, maxLines = 2, style = MaterialTheme.typography.titleMedium)
                Text(status, style = MaterialTheme.typography.bodySmall, color = if (error)MaterialTheme.colorScheme.error else LocalContentColor.current)
            }
            TextButton(onClick = { leave() }, enabled = !waiting) { Text("Close") }
        }
        if (grant != null && !released) {
            AndroidView(factory = { context ->
                WebView(context).apply {
                    browser = this
                    isSaveEnabled = false
                    isSaveFromParentEnabled = false
                    importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
                    settings.apply {
                        allowFileAccess = false
                        allowContentAccess = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        javaScriptCanOpenWindowsAutomatically = false
                        setSupportMultipleWindows(false)
                        setGeolocationEnabled(false)
                        domStorageEnabled = false
                        cacheMode = WebSettings.LOAD_NO_CACHE
                        javaScriptEnabled = true
                    }
                    CookieManager.getInstance().setAcceptCookie(false)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                    webChromeClient = object : WebChromeClient() {
                        override fun onPermissionRequest(request: PermissionRequest) {
                            request.deny()
                        }
                    }
                    setDownloadListener { _, _, _, _, _ -> fail("Use Drive to download files.") }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                            val address = request.url.toString()
                            if (if (request.isForMainFrame)address == doc.origin + PAGE else address.startsWith(doc.origin + "/"))return null
                            return WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(byteArrayOf()))
                        }
                        override fun onReceivedError(view: WebView, request: WebResourceRequest, e: WebResourceError) {
                            if (request.isForMainFrame)fail("The editor page could not load.")
                        }
                        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                            released = true
                            browser = null
                            fail("The editor stopped. Changes since the last save may be lost.")
                            return true
                        }
                    }
                    if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                        WebViewCompat.addWebMessageListener(this, "OpenWorkspace", setOf(doc.origin)) { view, msg, sender, main, _ ->
                            if (!released && msg.type == androidx.webkit.WebMessageCompat.TYPE_STRING) {
                                val ticket = grant
                                when (bridge.receive(sender.toString(), main, view.url, msg.data.orEmpty())) {
                                    Signal.Ready -> if (ticket != null && ticket.expires > System.currentTimeMillis() && doc.session.active) {
                                        status = if (ticket.access == "read")"Read only" else "Editing"
                                        error = false
                                        runCatching { view.dispatch(doc, bridge.open(ticket)) }.onFailure { fail("Reopen to renew access.") }
                                    } else {
                                        fail("Access expired. Reopen this file.")
                                    }
                                    Signal.Closed -> exit()
                                    Signal.Unsaved -> {
                                        fail("The editor has unsaved changes.")
                                        discard = true
                                    }
                                    Signal.Saved -> {
                                        error = false
                                        status = "Saved"
                                    }
                                    Signal.Error -> fail("The editor reported a problem. Check the document before leaving.")
                                    null -> Unit
                                }
                            }
                        }
                        loadUrl(doc.origin + PAGE)
                    }
                }
            }, modifier = Modifier.weight(1f).fillMaxWidth(), onRelease = { view ->
                if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER))WebViewCompat.removeWebMessageListener(view, "OpenWorkspace")
                view.stopLoading()
                view.clearHistory()
                view.clearCache(true)
                view.destroy()
                browser = null
            })
        }
    }
    if (discard) {
        AlertDialog(
            onDismissRequest = { discard = false },
            title = { Text("Leave without a confirmed save?") },
            text = { Text("Any unsaved edits could be lost.") },
            confirmButton = { TextButton(onClick = exit) { Text("Leave anyway") } },
            dismissButton = { TextButton(onClick = { discard = false }) { Text("Stay") } }
        )
    }
}
