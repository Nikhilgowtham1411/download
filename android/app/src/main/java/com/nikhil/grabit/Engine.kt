package com.nikhil.grabit

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.UUID
import java.util.concurrent.TimeUnit

object Engine {
    const val UA = "Mozilla/5.0 (Linux; Android 11; RMX2001) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/124.0.0.0 Mobile Safari/537.36"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sem = Semaphore(3)
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true).followSslRedirects(true)
        .build()

    private val ytLock = Any()
    @Volatile private var ytReady = false

    // ---------------------------------------------------------------- public API

    fun enqueuePage(ctx: Context, url: String, referer: String? = null) =
        enqueue(ctx, Item(newId(), shortTitle(url), url, "page", referer))

    fun enqueueDirect(ctx: Context, url: String, referer: String? = null) =
        enqueue(ctx, Item(newId(), shortTitle(url), url, "direct", referer))

    fun retry(ctx: Context, id: String) {
        val it = Repo.get(id) ?: return
        Repo.update(id, true) { x -> x.copy(status = Status.QUEUED, progress = 0, error = null) }
        launch(ctx.applicationContext, id)
    }

    fun ensureYt(ctx: Context, update: Boolean = false) {
        synchronized(ytLock) {
            if (!ytReady) {
                YoutubeDL.getInstance().init(ctx.applicationContext)
                FFmpeg.getInstance().init(ctx.applicationContext)
                ytReady = true
            }
        }
        if (update) {
            val p = ctx.getSharedPreferences("grabit", Context.MODE_PRIVATE)
            val last = p.getLong("yt_update", 0L)
            if (System.currentTimeMillis() - last > 12 * 3600_000L) {
                try {
                    YoutubeDL.getInstance().updateYoutubeDL(ctx.applicationContext)
                    p.edit().putLong("yt_update", System.currentTimeMillis()).apply()
                } catch (_: Throwable) { }
            }
        }
    }

    // ---------------------------------------------------------------- internals

    private fun newId() = UUID.randomUUID().toString().take(8)

    private fun shortTitle(url: String): String {
        val h = hostOf(url).removePrefix("www.")
        val last = url.substringBefore('?').trimEnd('/').substringAfterLast('/')
        return if (last.isNotEmpty() && last != h) "$h / ${last.take(40)}" else h.ifEmpty { url.take(40) }
    }

    private fun enqueue(ctx: Context, item: Item) {
        val app = ctx.applicationContext
        Repo.add(item)
        try {
            ContextCompat.startForegroundService(app, Intent(app, DownloadService::class.java))
        } catch (_: Throwable) { }
        launch(app, item.id)
    }

    private fun launch(app: Context, id: String) {
        scope.launch { sem.withPermit { run(app, id) } }
    }

    private fun run(ctx: Context, id: String) {
        val item = Repo.get(id) ?: return
        Repo.update(id) { it.copy(status = Status.RUNNING, progress = 0, error = null) }
        try {
            val saved = if (item.mode == "direct") listOf(direct(ctx, item, item.url)) else page(ctx, item)
            val first = saved.first()
            Repo.update(id, true) {
                it.copy(status = Status.DONE, progress = 100, uri = first.uri.toString(),
                    mime = first.mime, title = first.name + if (saved.size > 1) " (+${saved.size - 1})" else "")
            }
            notifyDone(ctx, first.name, first.uri.toString(), first.mime, true, null)
        } catch (e: Throwable) {
            val msg = friendly(e)
            Repo.update(id, true) { it.copy(status = Status.FAILED, error = msg) }
            notifyDone(ctx, item.title, null, null, false, msg)
        }
    }

    // ---------------------------------------------------------------- direct download

    private fun direct(ctx: Context, item: Item, url: String): Saved {
        val cookie = try { CookieManager.getInstance().getCookie(url) } catch (_: Throwable) { null }
        val rb = Request.Builder().url(url).header("User-Agent", UA)
        item.referer?.let { rb.header("Referer", it) }
        cookie?.let { rb.header("Cookie", it) }
        http.newCall(rb.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val body = resp.body ?: throw IOException("Empty response")
            var mime = resp.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase().orEmpty()
            val extFromUrl = url.substringBefore('?').substringAfterLast('.', "").lowercase()
            if (mime.isEmpty() || mime == "application/octet-stream" || mime == "binary/octet-stream") {
                mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extFromUrl) ?: "application/octet-stream"
            }
            if (mime.startsWith("text/") || mime.contains("json")) throw IOException("This link is a web page, not a media file")
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: extFromUrl.ifEmpty { "bin" }
            var base = url.substringBefore('?').trimEnd('/').substringAfterLast('/').substringBeforeLast('.')
            if (base.isBlank() || base.length < 3) base = hostOf(url).removePrefix("www.") + "_" + System.currentTimeMillis() / 1000
            val name = base.sanitizeName() + "." + ext
            val total = body.contentLength()
            val out = Saver.open(ctx, name, mime)
            try {
                out.os.use { os ->
                    body.byteStream().use { ins ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var lastPct = -1
                        while (true) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            os.write(buf, 0, n)
                            done += n
                            if (total > 0) {
                                val pct = (done * 100 / total).toInt()
                                if (pct != lastPct) { lastPct = pct; Repo.update(item.id) { it.copy(progress = pct) } }
                            }
                        }
                    }
                }
                Saver.finish(ctx, out.uri)
            } catch (e: Throwable) {
                try { ctx.contentResolver.delete(out.uri, null, null) } catch (_: Throwable) { }
                throw e
            }
            return Saved(out.uri, name, mime)
        }
    }

    // ---------------------------------------------------------------- page download (yt-dlp -> page scan)

    private fun page(ctx: Context, item: Item): List<Saved> {
        val ytErr: Throwable
        try {
            return ytdlp(ctx, item, item.url)
        } catch (e: Throwable) {
            ytErr = e
        }
        val cands = try { scanPage(item.url) } catch (_: Throwable) { emptyList() }
        if (cands.isEmpty()) throw ytErr
        val out = ArrayList<Saved>()
        var lastErr: Throwable = ytErr
        for (c in cands) {
            try {
                if (c.substringBefore('?').endsWith(".m3u8")) out.addAll(ytdlp(ctx, item, c))
                else out.add(direct(ctx, item.copy(referer = item.url), c))
            } catch (e: Throwable) { lastErr = e }
        }
        if (out.isEmpty()) throw lastErr
        return out
    }

    private fun ytdlp(ctx: Context, item: Item, url: String): List<Saved> {
        ensureYt(ctx)
        val dir = File(ctx.cacheDir, "dl/${item.id}").apply { deleteRecursively(); mkdirs() }
        val req = YoutubeDLRequest(url)
        req.addOption("-o", dir.absolutePath + "/%(title).80B [%(id)s].%(ext)s")
        req.addOption("-f", "bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]/bv*+ba/b")
        req.addOption("--merge-output-format", "mp4")
        req.addOption("--no-mtime")
        req.addOption("--no-warnings")
        req.addOption("--playlist-end", "30")
        val host = hostOf(url)
        if (host.contains("youtube.com") || host.contains("youtu.be")) req.addOption("--no-playlist")
        item.referer?.let { req.addOption("--referer", it) }
        writeCookies(ctx, url)?.let { req.addOption("--cookies", it.absolutePath) }

        YoutubeDL.getInstance().execute(req, item.id) { progress, _, _ ->
            val p = progress.toInt().coerceIn(0, 99)
            Repo.update(item.id) { it.copy(progress = p) }
        }

        val files = dir.listFiles()?.filter { f ->
            f.isFile && f.length() > 0 && f.extension.lowercase() !in setOf("part", "ytdl", "json", "tmp", "temp", "txt", "vtt", "srt")
        }?.sortedBy { it.name } ?: emptyList()
        if (files.isEmpty()) throw IOException("yt-dlp finished but produced no file")
        val saved = files.map { Saver.saveFile(ctx, it) }
        dir.deleteRecursively()
        return saved
    }

    private fun writeCookies(ctx: Context, url: String): File? {
        return try {
            val host = hostOf(url)
            if (host.isEmpty()) return null
            val raw = CookieManager.getInstance().getCookie(url) ?: return null
            val parts = host.split('.')
            val root = if (parts.size >= 2) parts.takeLast(2).joinToString(".") else host
            val sb = StringBuilder("# Netscape HTTP Cookie File\n")
            raw.split(';').map { it.trim() }.filter { it.contains('=') }.forEach { kv ->
                val n = kv.substringBefore('=')
                val v = kv.substringAfter('=')
                sb.append(".$root\tTRUE\t/\tTRUE\t2147483647\t$n\t$v\n")
            }
            File(ctx.cacheDir, "cookies.txt").also { it.writeText(sb.toString()) }
        } catch (_: Throwable) { null }
    }

    private fun scanPage(url: String): List<String> {
        val cookie = try { CookieManager.getInstance().getCookie(url) } catch (_: Throwable) { null }
        val rb = Request.Builder().url(url).header("User-Agent", UA)
        cookie?.let { rb.header("Cookie", it) }
        val html = http.newCall(rb.build()).execute().use { r ->
            val s = r.body?.source() ?: return emptyList()
            s.request(2_000_000)
            s.buffer.clone().readUtf8()
        }
        val base = URI(url)
        fun abs(u: String): String? = try {
            base.resolve(u.replace("&amp;", "&").replace("\\/", "/").replace("\\u0026", "&")).toString()
        } catch (_: Throwable) { null }

        val videos = LinkedHashSet<String>()
        val images = LinkedHashSet<String>()
        Regex("<meta[^>]+>", RegexOption.IGNORE_CASE).findAll(html).forEach { m ->
            val tag = m.value
            val key = Regex("(?:property|name)=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1)?.lowercase()
            val content = Regex("content=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1)
            if (key != null && content != null) {
                if (key.startsWith("og:video") || key == "twitter:player:stream") abs(content)?.let { if (!it.contains("embed")) videos.add(it) }
                if (key == "og:image" || key == "twitter:image") abs(content)?.let { images.add(it) }
            }
        }
        Regex("<(?:video|source)[^>]+src=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE).findAll(html).forEach { m -> abs(m.groupValues[1])?.let { videos.add(it) } }
        Regex("https?:(?:\\\\?/){2}[^\"'\\s<>\\\\]+?\\.(?:mp4|m3u8|webm)[^\"'\\s<>\\\\]*", RegexOption.IGNORE_CASE)
            .findAll(html).forEach { m -> abs(m.value)?.let { videos.add(it) } }
        val vids = videos.filter { it.startsWith("http") }.sortedBy { if (it.substringBefore('?').endsWith(".m3u8")) 1 else 0 }.take(4)
        return if (vids.isNotEmpty()) vids else images.filter { it.startsWith("http") }.take(1)
    }

    private fun friendly(e: Throwable): String {
        val msg = e.message ?: e.toString()
        val lines = msg.lines().map { it.trim() }.filter { it.isNotEmpty() }
        var last = lines.lastOrNull { it.contains("ERROR", true) } ?: lines.lastOrNull() ?: "Failed"
        last = last.removePrefix("ERROR:").trim()
        val hint = if (Regex("login|cookies|rate-limit|private|sign in", RegexOption.IGNORE_CASE).containsMatchIn(msg))
            " — open the Browser tab, log in to that site, then Retry." else ""
        return (last.take(200) + hint)
    }

    // ---------------------------------------------------------------- notifications

    private fun notifyDone(ctx: Context, title: String, uri: String?, mime: String?, ok: Boolean, err: String?) {
        try {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val b = NotificationCompat.Builder(ctx, App.CH_DONE)
                .setSmallIcon(if (ok) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_notify_error)
                .setContentTitle(if (ok) "Saved: $title" else "Download failed")
                .setContentText(if (ok) "Tap to open" else err ?: title)
                .setAutoCancel(true)
            if (ok && uri != null) {
                val view = Intent(Intent.ACTION_VIEW).setDataAndType(android.net.Uri.parse(uri), mime)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                b.setContentIntent(PendingIntent.getActivity(ctx, uri.hashCode(), view, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            }
            nm.notify((System.currentTimeMillis() % 100000).toInt() + 100, b.build())
        } catch (_: Throwable) { }
    }
}
