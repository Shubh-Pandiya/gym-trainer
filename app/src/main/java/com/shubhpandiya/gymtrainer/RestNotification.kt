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
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * One ongoing workout notification: the rest countdown, upgraded in 1.2.0 to an Android 16 Live Update
 * that can also follow a guided session set by set.
 */
object RestNotification {
    private const val PROMOTED = "android.requestPromotedOngoing" // Notification.EXTRA_REQUEST_PROMOTED_ONGOING
    private val segment = 0xFF759C4B.toInt()
    private val point = 0xFFC4F678.toInt()
    data class SessionProgress(val title: String, val done: Int, val total: Int)
    private var session: SessionProgress? = null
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

    /** Leave guided mode: forget the session so later rest timers look like plain rest timers again. */
    fun endSession(context: Context) { session = null; clear(context) }

    private fun channel(app: Context, manager: NotificationManager) =
        manager.createNotificationChannel(NotificationChannel(CHANNEL, app.getString(R.string.rest_timer), NotificationManager.IMPORTANCE_LOW))

    private fun resume(app: Context) = PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)

    private fun base(app: Context, title: String, text: String) = Notification.Builder(app, CHANNEL)
        .setContentTitle(title).setContentText(text)
        .setSmallIcon(R.drawable.ic_rest_timer)
        .setContentIntent(resume(app))
        .setVisibility(Notification.VISIBILITY_PRIVATE)
        .setCategory(Notification.CATEGORY_WORKOUT)
        .setOnlyAlertOnce(true)
        .setOngoing(true)
        .addExtras(Bundle().apply { putBoolean(PROMOTED, true) })

    private fun sessionStyle(progress: SessionProgress) = Notification.ProgressStyle().apply {
        val total = progress.total.coerceAtLeast(1)
        repeat(total) { addProgressSegment(Notification.ProgressStyle.Segment(1).setColor(segment)) }
        setProgress(progress.done.coerceIn(0, total))
        setProgressPoints(listOf(Notification.ProgressStyle.Point(total).setColor(point)))
    }

    /** Guided session between timers: shows set progress without a countdown. */
    @SuppressLint("MissingPermission") // Checked before posting.
    fun showSession(context: Context, progress: SessionProgress, text: String) {
        val app = context.applicationContext
        session = progress
        tick?.let(handler::removeCallbacks); tick = null
        if (!hasPermission(app)) return
        val manager = app.getSystemService(NotificationManager::class.java)
        channel(app, manager)
        manager.notify(ID, base(app, progress.title, text)
            .setShortCriticalText("${progress.done}/${progress.total}")
            .setStyle(sessionStyle(progress)).build())
    }

    @SuppressLint("MissingPermission") // Permission is checked again for each notification update.
    fun show(context: Context, start: Long, end: Long) {
        val app = context.applicationContext
        val manager = app.getSystemService(NotificationManager::class.java)
        clear(app)
        if (!hasPermission(app) || end <= SystemClock.elapsedRealtime()) return
        channel(app, manager)
        val guided = session
        val duration = (end - start).toInt().coerceAtLeast(1)
        val whenEnds = System.currentTimeMillis() + end - SystemClock.elapsedRealtime()
        val refresh = object : Runnable {
            override fun run() {
                val now = SystemClock.elapsedRealtime()
                if (now >= end || !hasPermission(app) || !manager.areNotificationsEnabled()) {
                    clear(app)
                    return
                }
                val progress = guided?.let(::sessionStyle) ?: Notification.ProgressStyle()
                    .addProgressSegment(Notification.ProgressStyle.Segment(duration).setColor(segment))
                    .setProgress((now - start).toInt().coerceIn(0, duration))
                val left = restSecondsRemaining(end, now)
                manager.notify(ID, base(app, guided?.title ?: app.getString(R.string.rest_timer), app.getString(R.string.rest_between_sets))
                    .setShortCriticalText("${left / 60}:${(left % 60).toString().padStart(2, '0')}")
                    .setWhen(whenEnds)
                    .setUsesChronometer(true)
                    .setChronometerCountDown(true)
                    .setTimeoutAfter(end - now)
                    .setStyle(progress)
                    .build())
                handler.postDelayed(this, minOf(1_000, end - now))
            }
        }
        tick = refresh
        refresh.run()
    }
}
