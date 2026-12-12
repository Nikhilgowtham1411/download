package com.nikhil.grabit

import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/** Keeps the process alive while downloads run. Stops itself when everything is finished. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NID, build(1, 0))
        scope.coroutineContext.cancelChildren()
        scope.launch {
            Repo.items.conflate().collect { list ->
                val active = list.filter { it.status == Status.QUEUED || it.status == Status.RUNNING }
                if (active.isEmpty()) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    val avg = active.sumOf { it.progress } / active.size
                    (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NID, build(active.size, avg))
                }
                delay(700)
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.coroutineContext.cancelChildren()
        super.onDestroy()
    }

    private fun build(count: Int, pct: Int): Notification =
        NotificationCompat.Builder(this, App.CH_DL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(if (count == 1) "Downloading…" else "Downloading $count files…")
            .setProgress(100, pct, pct == 0)
            .setOngoing(true)
            .build()

    companion object { const val NID = 2 }
}
