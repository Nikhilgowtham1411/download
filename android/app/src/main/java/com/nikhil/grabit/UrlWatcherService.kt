package com.nikhil.grabit

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** Optional: reads ONLY the address-bar text of browsers so the ⬇ button knows the current page. */
class UrlWatcherService : AccessibilityService() {
    private var lastScan = 0L

    override fun onInterrupt() {}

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
