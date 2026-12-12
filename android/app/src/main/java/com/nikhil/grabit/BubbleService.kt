package com.nikhil.grabit

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Shader
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.hypot

/** The floating ⬇ button that stays on top of every app. */
class BubbleService : Service() {
    private lateinit var wm: WindowManager
    private var bubble: BubbleView? = null
    private lateinit var lp: WindowManager.LayoutParams

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(1, notification())
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        addBubble()
        running.value = true
        ticker.run()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") stopSelf()
        return START_STICKY
    }

    override fun onDestroy() {
        Handler(Looper.getMainLooper()).removeCallbacks(ticker)
        running.value = false
        try { bubble?.let { wm.removeView(it) } } catch (_: Throwable) { }
        bubble = null
        super.onDestroy()
    }

    private fun notification() = NotificationCompat.Builder(this, App.CH_BUBBLE)
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle("GrabIt button is on")
        .setContentText("Copy a link, then tap the ⬇ button")
        .setOngoing(true)
        .addAction(0, "Turn off", PendingIntent.getService(this, 0,
            Intent(this, BubbleService::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE))
        .setContentIntent(PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .build()

    private fun addBubble() {
        val dm = resources.displayMetrics
        val size = (56 * dm.density).toInt()
        val prefs = getSharedPreferences("grabit", Context.MODE_PRIVATE)
        lp = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("bx", dm.widthPixels - size)
            y = prefs.getInt("by", dm.heightPixels / 3)
        }
        val v = BubbleView(this)
        bubble = v
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        val handler = Handler(Looper.getMainLooper())
        v.setOnTouchListener(object : View.OnTouchListener {
            var sx = 0f; var sy = 0f; var ox = 0; var oy = 0
            var moved = false; var long = false
            val longRun = Runnable { long = true; openApp() }
            override fun onTouch(view: View, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y
                        moved = false; long = false
                        v.isPressed = true; v.invalidate()
                        handler.postDelayed(longRun, 650)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - sx; val dy = e.rawY - sy
                        if (!moved && hypot(dx, dy) > slop) { moved = true; handler.removeCallbacks(longRun) }
                        if (moved) {
                            lp.x = (ox + dx).toInt(); lp.y = (oy + dy).toInt()
                            try { wm.updateViewLayout(v, lp) } catch (_: Throwable) { }
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        handler.removeCallbacks(longRun)
                        v.isPressed = false; v.invalidate()
                        if (moved) {
                            lp.x = if (lp.x + size / 2 < dm.widthPixels / 2) 0 else dm.widthPixels - size
                            try { wm.updateViewLayout(v, lp) } catch (_: Throwable) { }
                            prefs.edit().putInt("bx", lp.x).putInt("by", lp.y).apply()
                        } else if (!long && e.actionMasked == MotionEvent.ACTION_UP) {
                            grab()
                        }
                    }
                }
                return true
            }
        })
        wm.addView(v, lp)
    }

    private fun grab() {
        val svc = UrlWatcherService.instance
        if (svc != null && UrlWatcherService.inSocialApp()) {
            toast("Finding link…")
            svc.autoCopyLink { ok ->
                if (!ok) toast("Couldn't find the Share button here — open the video/post first")
                else startGrab(true)
            }
        } else startGrab(false)
    }

    private fun startGrab(auto: Boolean) {
        startActivity(Intent(this, GrabActivity::class.java).putExtra("auto", auto)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
    }

    private val ticker = object : Runnable {
        override fun run() {
            val ready = UrlWatcherService.instance != null &&
                (UrlWatcherService.inSocialApp() || UrlWatcherService.recentBrowserUrl() != null)
            bubble?.setReady(ready)
            Handler(Looper.getMainLooper()).postDelayed(this, 700)
        }
    }

    private fun openApp() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    companion object {
        val running = MutableStateFlow(false)
        fun start(ctx: Context) = ContextCompat.startForegroundService(ctx, Intent(ctx, BubbleService::class.java))
        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, BubbleService::class.java)) }
    }
}

private class BubbleView(ctx: Context) : View(ctx) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt(); style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private var ready = false
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); style = Paint.Style.STROKE }

    fun setReady(r: Boolean) { if (r != ready) { ready = r; invalidate() } }

    init { setLayerType(LAYER_TYPE_SOFTWARE, null) }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val d = resources.displayMetrics.density
        fill.shader = LinearGradient(0f, 0f, w, h, 0xFF00E5A0.toInt(), 0xFF0095FF.toInt(), Shader.TileMode.CLAMP)
        fill.setShadowLayer(4 * d, 0f, 2 * d, 0x66000000)
        fill.alpha = if (isPressed) 255 else 235
        val r = w / 2 - 5 * d
        c.drawCircle(w / 2, h / 2, if (isPressed) r - 2 * d else r, fill)
        stroke.strokeWidth = 3.2f * d
        val cx = w / 2; val cy = h / 2; val s = 8 * d
        path.reset()
        path.moveTo(cx, cy - s); path.lineTo(cx, cy + s * 0.55f)
        path.moveTo(cx - s * 0.75f, cy - s * 0.2f); path.lineTo(cx, cy + s * 0.6f); path.lineTo(cx + s * 0.75f, cy - s * 0.2f)
        path.moveTo(cx - s * 0.85f, cy + s * 1.05f); path.lineTo(cx + s * 0.85f, cy + s * 1.05f)
        c.drawPath(path, stroke)
        if (ready) { ring.strokeWidth = 2.5f * d; c.drawCircle(w / 2, h / 2, w / 2 - 2 * d, ring) }
    }
}
