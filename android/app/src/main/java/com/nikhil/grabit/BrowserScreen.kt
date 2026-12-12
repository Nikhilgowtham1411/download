package com.nikhil.grabit

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.Patterns
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.net.URLEncoder

data class Media(val url: String, val label: String)

private val SITES = listOf(
    "Instagram" to "https://www.instagram.com/",
    "X" to "https://x.com/",
    "Facebook" to "https://m.facebook.com/",
    "YouTube" to "https://m.youtube.com/",
    "Pinterest" to "https://www.pinterest.com/",
    "Reddit" to "https://www.reddit.com/",
    "TikTok" to "https://www.tiktok.com/",
    "Google" to "https://www.google.com/",
)

private val MEDIA_EXT = setOf("mp4", "m3u8", "webm", "mov", "mkv", "m4v", "mp3", "m4a", "aac", "flv")

private class Bridge(val ctx: Context) {
    @JavascriptInterface
    fun grab(json: String) {
        try {
            val o = org.json.JSONObject(json)
            val url = o.getString("url")
            val page = o.optString("page").ifEmpty { null }
            if (o.optString("type") == "direct") Engine.enqueueDirect(ctx, url, page)
            else Engine.enqueuePage(ctx, url, page)
        } catch (_: Throwable) { }
    }
}

private fun normalize(s: String): String {
    val t = s.trim()
    if (t.isEmpty()) return "https://www.google.com/"
    if (!t.contains(' ') && (t.startsWith("http://") || t.startsWith("https://"))) return t
    if (!t.contains(' ') && Patterns.WEB_URL.matcher(t).matches()) return "https://$t"
    return "https://www.google.com/search?q=" + URLEncoder.encode(t, "UTF-8")
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(visible: Boolean) {
    val ctx = LocalContext.current
    val js = remember { ctx.assets.open("grab.js").bufferedReader().use { it.readText() } }
    val sniffed = remember { mutableStateListOf<Media>() }
    var urlText by remember { mutableStateOf("https://www.google.com/") }
    var curUrl by remember { mutableStateOf("") }
    var progress by remember { mutableIntStateOf(100) }
    var showSheet by remember { mutableStateOf(false) }
    var canBack by remember { mutableStateOf(false) }
    val web = remember { arrayOfNulls<WebView>(1) }

    val modifier = if (visible) Modifier.fillMaxSize() else Modifier.size(0.dp)
    LaunchedEffect(visible) { if (visible) web[0]?.onResume() else web[0]?.onPause() }
    BackHandler(enabled = visible && canBack) { web[0]?.goBack() }

    Column(modifier.background(Color(0xFF0E0F13))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { web[0]?.goBack() }, enabled = canBack) { Text("◀", fontSize = 18.sp) }
            OutlinedTextField(
                value = urlText, onValueChange = { urlText = it }, singleLine = true,
                modifier = Modifier.weight(1f),
                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { web[0]?.loadUrl(normalize(urlText)) }),
            )
            TextButton(onClick = { web[0]?.reload() }) { Text("⟳", fontSize = 20.sp) }
        }
        LazyRow(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(SITES) { (name, u) ->
                AssistChip(onClick = { web[0]?.loadUrl(u) }, label = { Text(name) },
                    colors = AssistChipDefaults.assistChipColors(labelColor = Color(0xFFEDEFF3)))
            }
        }
        if (progress < 100) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth(), color = Mint)

        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { c ->
                    WebView(c).apply {
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true
                            mediaPlaybackRequiresUserGesture = true
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            builtInZoomControls = true
                            displayZoomControls = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                            userAgentString = Engine.UA
                        }
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        addJavascriptInterface(Bridge(c.applicationContext), "GrabBridge")
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView, newProgress: Int) { progress = newProgress }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                                sniffed.clear(); curUrl = url; urlText = url; canBack = view.canGoBack()
                            }
                            override fun onPageFinished(view: WebView, url: String) {
                                curUrl = url; urlText = url; canBack = view.canGoBack()
                                view.evaluateJavascript(js, null)
                                CookieManager.getInstance().flush()
                            }
                            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                                curUrl = url; urlText = url; canBack = view.canGoBack()
                            }
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val s = request.url.scheme ?: return false
                                return s != "http" && s != "https" && s != "about" && s != "blob" && s != "data"
                            }
                            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                                val u = request.url.toString()
                                val path = u.substringBefore('?').substringBefore('#').lowercase()
                                val ext = path.substringAfterLast('.', "")
                                if (ext in MEDIA_EXT && !Regex("bytestart|byterange|range=", RegexOption.IGNORE_CASE).containsMatchIn(u)) {
                                    view.post {
                                        if (sniffed.none { it.url == u } && sniffed.size < 25)
                                            sniffed.add(Media(u, ext.uppercase() + " · " + (request.url.host ?: "").removePrefix("www.")))
                                    }
                                }
                                return null
                            }
                        }
                        loadUrl("https://www.google.com/")
                        web[0] = this
                    }
                }
            )

            // The always-visible ⬇ button of the browser
            Box(
                Modifier.align(Alignment.BottomEnd).padding(16.dp).size(58.dp).clip(CircleShape)
                    .background(Mint).clickable { showSheet = true },
                contentAlignment = Alignment.Center
            ) {
                Text("⬇", fontSize = 24.sp, color = Color.Black, fontWeight = FontWeight.Black)
            }
            if (sniffed.isNotEmpty()) {
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 62.dp).size(22.dp).clip(CircleShape)
                        .background(Color(0xFFFF4D6D)),
                    contentAlignment = Alignment.Center
                ) { Text("${sniffed.size}", fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Bold) }
            }
        }
    }

    if (showSheet) {
        AlertDialog(
            onDismissRequest = { showSheet = false },
            containerColor = Color(0xFF181A20),
            title = { Text("Download from this page") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (curUrl.startsWith("http")) { Engine.enqueuePage(ctx, curUrl, curUrl); ctx.toast("Downloading…") }
                            showSheet = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Color.Black)
                    ) { Text("This page's video / photo", fontWeight = FontWeight.Bold) }
                    Text(if (sniffed.isEmpty()) "No separate media streams detected yet. Play the video, then open this again."
                    else "Detected on this page:", color = Muted, fontSize = 13.sp)
                    LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(sniffed.toList()) { m ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF22252D))
                                    .clickable {
                                        if (m.url.substringBefore('?').lowercase().endsWith(".m3u8")) Engine.enqueuePage(ctx, m.url, curUrl)
                                        else Engine.enqueueDirect(ctx, m.url, curUrl)
                                        ctx.toast("Downloading…"); showSheet = false
                                    }.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("⬇ ", color = Mint)
                                Text(m.label, maxLines = 1, color = Color(0xFFEDEFF3))
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSheet = false }) { Text("Close") } }
        )
    }
}
