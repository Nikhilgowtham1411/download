package com.nikhil.grabit

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** Optional: reads ONLY the address-bar text of browsers so the ⬇ button knows the current page. */
class UrlWatcherService : AccessibilityService() {
    private var lastScan = 0L

    override fun onInterrupt() {}

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: android.content.Intent?): Boolean { instance = null; return super.onUnbind(intent) }

    /** Presses Share -> Copy link inside the app that is on screen, so the user never has to. */
    fun autoCopyLink(done: (Boolean) -> Unit) {
        Thread {
            val ok = try { doAuto() } catch (_: Throwable) { false }
            Handler(Looper.getMainLooper()).post { done(ok) }
        }.start()
    }

    private fun doAuto(): Boolean {
        val root = rootInActiveWindow ?: return false
        val share = findShare(root) ?: return false
        if (!click(share)) return false
        var copy: AccessibilityNodeInfo? = null
        for (i in 0 until 14) {
            Thread.sleep(250)
            val r = rootInActiveWindow ?: continue
            copy = findText(r, COPY_RE)
            if (copy != null) break
        }
        val c = copy ?: run { performGlobalAction(GLOBAL_ACTION_BACK); return false }
        if (!click(c)) return false
        Thread.sleep(450)
        val again = rootInActiveWindow?.let { findText(it, COPY_RE) }
        if (again != null) performGlobalAction(GLOBAL_ACTION_BACK)   // close the share sheet
        Thread.sleep(250)
        return true
    }

    private fun click(n: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = n
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur.isClickable && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            cur = cur.parent; depth++
        }
        return false
    }

    private fun label(n: AccessibilityNodeInfo): String =
        ((n.contentDescription?.toString() ?: "") + " " + (n.text?.toString() ?: "")).trim()

    private fun findText(root: AccessibilityNodeInfo, re: Regex): AccessibilityNodeInfo? {
        val st = ArrayDeque<AccessibilityNodeInfo>(); st.addLast(root); var n = 0
        while (st.isNotEmpty() && n < 1500) {
            val x = st.removeLast(); n++
            if (re.containsMatchIn(label(x))) return x
            for (i in 0 until x.childCount) x.getChild(i)?.let { st.addLast(it) }
        }
        return null
    }

    /** The share button of the video/post nearest the middle of the screen. */
    private fun findShare(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val h = resources.displayMetrics.heightPixels
        var best: AccessibilityNodeInfo? = null; var bestD = Int.MAX_VALUE
        val st = ArrayDeque<AccessibilityNodeInfo>(); st.addLast(root); var n = 0
        val r = Rect()
        while (st.isNotEmpty() && n < 2500) {
            val x = st.removeLast(); n++
            if (SHARE_RE.containsMatchIn(label(x)) && x.isVisibleToUser) {
                x.getBoundsInScreen(r)
                if (r.height() > 0 && r.centerY() in 0..h) {
                    val d = Math.abs(r.centerY() - h / 2)
                    if (d < bestD) { bestD = d; best = x }
                }
            }
            for (i in 0 until x.childCount) x.getChild(i)?.let { st.addLast(it) }
        }
        return best
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        val pkg = e.packageName?.toString() ?: return
        if (pkg == packageName || pkg == "com.android.systemui") return
        if (pkg.contains("inputmethod") || pkg.contains("keyboard")) return
        if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) fgPkg = pkg
        if (pkg !in BROWSERS) return
        fgPkg = pkg
        val now = SystemClock.uptimeMillis()
        if (now - lastScan < 400) return
        lastScan = now
        val root = rootInActiveWindow ?: return
        val u = findUrl(root)
        if (u != null) { url = u; urlTime = System.currentTimeMillis() }
    }

    private fun findUrl(root: AccessibilityNodeInfo): String? {
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        var n = 0
        while (stack.isNotEmpty() && n < 600) {
            val node = stack.removeLast()
            n++
            val id = node.viewIdResourceName?.lowercase()
            if (id != null && (id.endsWith("url_bar") || id.contains("url_field") || id.contains("urlbar") ||
                    id.contains("url_view") || id.contains("location_bar_edit_text") || id.contains("toolbar_url") ||
                    id.contains("address"))) {
                val t = node.text?.toString()?.trim()
                if (!t.isNullOrEmpty() && !t.contains(' ')) {
                    return if (t.startsWith("http", true)) t else if (t.contains('.')) "https://$t" else null
                }
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { stack.addLast(it) }
        }
        return null
    }

    companion object {
        @Volatile var instance: UrlWatcherService? = null
        val SHARE_RE = Regex("^(share|send)\\b|\\b(share|send) (post|reel|video|tweet|this)|^share post", RegexOption.IGNORE_CASE)
        val COPY_RE = Regex("copy\\s*(the\\s*)?(link|url)", RegexOption.IGNORE_CASE)
        val SOCIAL = setOf(
            "com.instagram.android", "com.twitter.android", "com.google.android.youtube", "com.facebook.katana",
            "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.reddit.frontpage", "com.pinterest",
            "com.snapchat.android", "com.facebook.lite", "com.instagram.barcelona",
        )
        fun inSocialApp(): Boolean = fgPkg in SOCIAL
        @Volatile var fgPkg: String? = null
        @Volatile var url: String? = null
        @Volatile var urlTime = 0L

        val BROWSERS = setOf(
            "com.android.chrome", "com.chrome.beta", "com.brave.browser", "org.mozilla.firefox",
            "org.mozilla.fenix", "com.microsoft.emmx", "com.opera.browser", "com.opera.mini.native",
            "com.sec.android.app.sbrowser", "com.heytap.browser", "com.coloros.browser", "com.UCMobile.intl",
            "com.kiwibrowser.browser", "com.duckduckgo.mobile.android", "com.vivaldi.browser",
        )

        fun recentBrowserUrl(): String? {
            val u = url ?: return null
            return if (fgPkg in BROWSERS && System.currentTimeMillis() - urlTime < 10 * 60_000L) u else null
        }

        fun enabled(ctx: Context): Boolean {
            val s = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return s.contains(ctx.packageName + "/" + UrlWatcherService::class.java.name) ||
                s.contains(ctx.packageName + "/.UrlWatcherService")
        }
    }
}
