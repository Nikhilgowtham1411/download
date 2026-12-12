package com.nikhil.grabit

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

val Mint = Color(0xFF00E5A0)
val Bg = Color(0xFF0E0F13)
val CardBg = Color(0xFF181A20)
val Muted = Color(0xFF9AA0AC)

private val Scheme = darkColorScheme(
    primary = Mint, onPrimary = Color.Black,
    secondary = Color(0xFF0095FF),
    background = Bg, surface = CardBg, onSurface = Color(0xFFEDEFF3),
    surfaceVariant = Color(0xFF22252D), onSurfaceVariant = Muted,
    error = Color(0xFFFF6B6B),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        setContent { MaterialTheme(colorScheme = Scheme) { Root() } }
    }
}

@Composable
fun Root() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val items by Repo.items.collectAsState()
    val active = items.count { it.status == Status.QUEUED || it.status == Status.RUNNING }
    Scaffold(
        containerColor = Bg,
        bottomBar = {
            NavigationBar(containerColor = CardBg) {
                val cols = NavigationBarItemDefaults.colors(
                    selectedIconColor = Mint, selectedTextColor = Mint,
                    unselectedIconColor = Muted, unselectedTextColor = Muted,
                    indicatorColor = Color(0xFF22252D))
                NavigationBarItem(tab == 0, { tab = 0 }, icon = { Text("⬇", fontSize = 20.sp) }, label = { Text("Home") }, colors = cols)
                NavigationBarItem(tab == 1, { tab = 1 }, icon = { Text("🌐", fontSize = 18.sp) }, label = { Text("Browser") }, colors = cols)
                NavigationBarItem(tab == 2, { tab = 2 }, icon = { Text(if (active > 0) "⏳" else "📁", fontSize = 18.sp) },
                    label = { Text(if (active > 0) "Downloads ($active)" else "Downloads") }, colors = cols)
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> HomeScreen()
                2 -> DownloadsScreen()
            }
            BrowserScreen(visible = tab == 1)
        }
    }
}

@Composable
fun HomeScreen() {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var overlayOk by remember { mutableStateOf(Settings.canDrawOverlays(ctx)) }
    var accOk by remember { mutableStateOf(UrlWatcherService.enabled(ctx)) }
    val running by BubbleService.running.collectAsState()
    var link by remember { mutableStateOf("") }

    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                overlayOk = Settings.canDrawOverlays(ctx)
                accOk = UrlWatcherService.enabled(ctx)
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("GrabIt", fontSize = 30.sp, fontWeight = FontWeight.Black, color = Mint)
        Text("Download videos, reels and photos from almost any site or app.", color = Muted)

        Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Auto-detect " + if (accOk) "✓ ON" else "(turn on once)", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = if (accOk) Mint else Color.White)
                Text("Open a reel / post / video in Instagram, X, YouTube, Facebook, TikTok, Reddit… The ⬇ bubble gets a white ring. " +
                    "Tap it — GrabIt presses Share → Copy link by itself and downloads. No copy-paste. " +
                    "Also reads the address bar of Chrome / Brave / Firefox.", color = Muted, fontSize = 13.sp)
                OutlinedButton(onClick = {
                    ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Text(if (accOk) "Enabled (manage)" else "Enable: Accessibility → GrabIt → ON") }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Floating ⬇ button", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(if (running) "ON — shows over every app" else "OFF", color = if (running) Mint else Muted)
                    }
                    Switch(
                        checked = running,
                        onCheckedChange = { on ->
                            if (on) {
                                if (!Settings.canDrawOverlays(ctx)) {
                                    ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                } else BubbleService.start(ctx)
                            } else BubbleService.stop(ctx)
                        },
                        colors = SwitchDefaults.colors(checkedTrackColor = Mint, checkedThumbColor = Color.Black)
                    )
                }
                if (!overlayOk) Text("Allow “Display over other apps” when asked, then switch it on again.", color = Color(0xFFFFC857), fontSize = 13.sp)
                Text("Tap the bubble over any video. (Without Auto-detect: copy the link first, or Share → GrabIt.)", color = Muted, fontSize = 13.sp)
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Paste a link", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                OutlinedTextField(
                    value = link, onValueChange = { link = it }, singleLine = true,
                    placeholder = { Text("https://…") }, modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        link = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                    }) { Text("Paste") }
                    Button(
                        onClick = {
                            val u = firstUrl(link)
                            if (u == null) ctx.toast("Paste a valid link") else {
                                Engine.enqueuePage(ctx, u); link = ""; ctx.toast("Downloading…")
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Color.Black)
                    ) { Text("Download", fontWeight = FontWeight.Bold) }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Browser tab", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text("Open any site inside GrabIt. Every video and big photo gets its own ⬇ button on top of it — " +
                    "tap it to save. Log in to Instagram / X there to save reels, posts and photos.", color = Muted, fontSize = 13.sp)
            }
        }

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
fun DownloadsScreen() {
    val ctx = LocalContext.current
    val items by Repo.items.collectAsState()
    if (items.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Nothing downloaded yet", color = Muted)
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Spacer(Modifier.height(6.dp)) }
        items(items, key = { it.id }) { it ->
            Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(it.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                    when (it.status) {
                        Status.QUEUED -> Text("Waiting…", color = Muted, fontSize = 13.sp)
                        Status.RUNNING -> {
                            Text(if (it.progress > 0) "${it.progress}%" else "Starting…", color = Mint, fontSize = 13.sp)
                            if (it.progress > 0) LinearProgressIndicator(progress = { it.progress / 100f }, modifier = Modifier.fillMaxWidth(), color = Mint)
                            else LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Mint)
                        }
                        Status.DONE -> Text("Saved to Gallery → GrabIt", color = Mint, fontSize = 13.sp)
                        Status.FAILED -> Text(it.error ?: "Failed", color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                    }
                    Row {
                        if (it.status == Status.DONE && it.uri != null) TextButton(onClick = {
                            try {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(it.uri), it.mime)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
                            } catch (_: Throwable) { ctx.toast("No app to open this file") }
                        }) { Text("Open") }
                        if (it.status == Status.FAILED) TextButton(onClick = { Engine.retry(ctx, it.id) }) { Text("Retry") }
                        if (it.status != Status.RUNNING) TextButton(onClick = { Repo.remove(it.id) }) { Text("Remove", color = Muted) }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(10.dp)) }
    }
}
