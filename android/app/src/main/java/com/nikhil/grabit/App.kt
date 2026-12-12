package com.nikhil.grabit

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Repo.init(this)
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH_BUBBLE, "Floating button", NotificationManager.IMPORTANCE_MIN))
        nm.createNotificationChannel(NotificationChannel(CH_DL, "Downloading", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_DONE, "Finished", NotificationManager.IMPORTANCE_DEFAULT))
        Thread { try { Engine.ensureYt(this, update = true) } catch (_: Throwable) { } }.start()
    }

    companion object {
        const val CH_BUBBLE = "bubble"
        const val CH_DL = "dl"
        const val CH_DONE = "done"
    }
}
