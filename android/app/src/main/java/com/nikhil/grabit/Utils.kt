package com.nikhil.grabit

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import java.net.URI

private val URL_RE = Regex("https?://[^\\s\"'<>]+", RegexOption.IGNORE_CASE)

/** First http(s) link inside any text (share text, clipboard...). */
fun firstUrl(text: String?): String? {
    if (text.isNullOrBlank()) return null
    val m = URL_RE.find(text) ?: return null
    return m.value.trimEnd('.', ',', ')', ']', '!', ';')
}

fun hostOf(url: String): String = try { URI(url).host ?: "" } catch (e: Exception) { "" }

fun isPartialUrl(url: String): Boolean = try {
    val p = URI(url).path
    p.isNullOrEmpty() || p == "/"
} catch (e: Exception) { true }

private val main = Handler(Looper.getMainLooper())

fun Context.toast(msg: String) {
    val app = applicationContext
    main.post { Toast.makeText(app, msg, Toast.LENGTH_SHORT).show() }
}

fun String.sanitizeName(): String =
    replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), "_").trim().take(90).ifEmpty { "file" }
