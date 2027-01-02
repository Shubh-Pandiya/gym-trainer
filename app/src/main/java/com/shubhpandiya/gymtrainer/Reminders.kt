package com.shubhpandiya.gymtrainer

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId

data class ReminderSettings(val enabled: Boolean = false, val days: Set<DayOfWeek> = emptySet(),
    val hour: Int = 18, val minute: Int = 0) {
    init { require(hour in 0..23 && minute in 0..59) }
}

/** The next reminder strictly after [now], or null when reminders are off or no day is chosen. */
internal fun nextReminder(settings: ReminderSettings, now: LocalDateTime): LocalDateTime? {
    if (!settings.enabled || settings.days.isEmpty()) return null
    return (0L..7L).asSequence().map { now.toLocalDate().plusDays(it).atTime(settings.hour, settings.minute) }
        .first { it.isAfter(now) && it.dayOfWeek in settings.days }
}

object Reminders {
    private const val CHANNEL = "workout-reminders"
    private const val ID = 2

    private fun pending(context: Context) = PendingIntent.getBroadcast(context, 0,
        Intent(context, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun canUseExact(context: Context) = context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    /** Reschedules from the saved settings. Exact when the user allows it, otherwise an inexact window. */
    fun schedule(context: Context) {
        val app = context.applicationContext
        val alarms = app.getSystemService(AlarmManager::class.java)
        val intent = pending(app)
        alarms.cancel(intent)
        val next = nextReminder(Journal(app).reminders, LocalDateTime.now()) ?: return
        val at = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        else alarms.setWindow(AlarmManager.RTC_WAKEUP, at, 10 * 60_000L, intent)
    }

    @SuppressLint("MissingPermission") // Checked immediately before posting.
    fun notify(context: Context) {
        val app = context.applicationContext
        if (app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, app.getString(R.string.workout_reminders), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(app, 1, Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(ID, Notification.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_rest_timer)
            .setContentTitle(app.getString(R.string.reminder_title))
            .setContentText(app.getString(R.string.reminder_text))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build())
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Reminders.notify(context)
        Reminders.schedule(context)
    }
}

/** Alarms are cleared by reboots, updates and clock changes, so restore the next one. */
class ReminderRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
                AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)) Reminders.schedule(context)
    }
}
