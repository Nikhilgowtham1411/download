package com.nikhil.grabit

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle

/**
 * Invisible activity. Started by the floating button (reads clipboard / browser address)
 * or by "Share -> GrabIt" from any app.
 */
class GrabActivity : Activity() {
    private var handled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.action == Intent.ACTION_SEND) {
            handled = true
            val url = firstUrl(intent.getStringExtra(Intent.EXTRA_TEXT))
            if (url != null) start(url) else toast("No link found in what you shared")
            finish()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !handled) {
            handled = true
            decide()
            finish()
            overridePendingTransition(0, 0)
        }
    }

    private fun decide() {
        val prefs = getSharedPreferences("grabit", Context.MODE_PRIVATE)
        val clip = try {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            firstUrl(cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString())
        } catch (_: Throwable) { null }
        val last = prefs.getString("last_clip", null)
        val acc = UrlWatcherService.recentBrowserUrl()?.takeIf { !isPartialUrl(it) }

        val chosen = when {
            intent.getBooleanExtra("auto", false) && clip != null -> clip
            clip != null && clip != last -> clip      // freshly copied link wins
            acc != null -> acc                        // otherwise the page open in the browser
            else -> clip
        }
        if (chosen == null) {
            toast("Copy the video/post link first (Share → Copy link), then tap ⬇ again")
            return
        }
        prefs.edit().putString("last_clip", chosen).apply()
        start(chosen)
    }

    private fun start(url: String) {
        val ext = url.substringBefore('?').substringAfterLast('.', "").lowercase()
        if (ext in setOf("mp4", "webm", "mov", "jpg", "jpeg", "png", "webp", "gif", "mp3", "m4a")) Engine.enqueueDirect(this, url)
        else Engine.enqueuePage(this, url)
        toast("Downloading…")
    }
}
