package com.shubhpandiya.gymtrainer

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

object RestNotification {
    private const val CHANNEL = "workout-rest"
    private const val ID = 1
    private val handler = Handler(Looper.getMainLooper())
    private var tick: Runnable? = null

    fun hasPermission(context: Context) =
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun clear(context: Context) {
        tick?.let(handler::removeCallbacks)
        tick = null
        context.getSystemService(NotificationManager::class.java).cancel(ID)
    }

    @SuppressLint("MissingPermission") // Permission is checked again for each notification update.
    fun show(context: Context, start: Long, end: Long) {
        val app = context.applicationContext
        val manager = app.getSystemService(NotificationManager::class.java)
        clear(app)
        if (!hasPermission(app) || end <= SystemClock.elapsedRealtime()) return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, app.getString(R.string.rest_timer), NotificationManager.IMPORTANCE_LOW))
        val resume = PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val duration = (end - start).toInt().coerceAtLeast(1)
        val whenEnds = System.currentTimeMillis() + end - SystemClock.elapsedRealtime()
        val refresh = object : Runnable {
            override fun run() {
                val now = SystemClock.elapsedRealtime()
                if (now >= end || !hasPermission(app) || !manager.areNotificationsEnabled()) {
                    clear(app)
                    return
                }
                val progress = Notification.ProgressStyle()
                    .addProgressSegment(Notification.ProgressStyle.Segment(duration).setColor(0xFF759C4B.toInt()))
                    .setProgress((now - start).toInt().coerceIn(0, duration))
                manager.notify(ID, Notification.Builder(app, CHANNEL)
                    .setContentTitle(app.getString(R.string.rest_timer))
                    .setContentText(app.getString(R.string.rest_between_sets))
                    .setSmallIcon(R.drawable.ic_rest_timer)
                    .setContentIntent(resume)
                    .setVisibility(Notification.VISIBILITY_PRIVATE)
                    .setOnlyAlertOnce(true)
                    .setOngoing(true)
                    .setWhen(whenEnds)
                    .setUsesChronometer(true)
                    .setChronometerCountDown(true)
                    .setTimeoutAfter(end - now)
                    .setStyle(progress)
                    .build())
                handler.postDelayed(this, minOf(2_000, end - now))
            }
        }
        tick = refresh
        refresh.run()
    }
}
