package com.lzx21.schedule.platform.reminder

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import androidx.core.net.toUri
import android.os.Build
import android.os.PowerManager
import com.lzx21.schedule.core.R
import com.lzx21.schedule.CoreAppHost
import androidx.activity.ComponentActivity
import com.lzx21.schedule.domain.reminder.TimedReminder
import java.time.Instant

class AndroidReminders(private val context: Context) : ReminderDevice {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    init { ensureChannel(context) }

    override fun access() = ReminderAccess(
        notifications.areNotificationsEnabled() && notifications.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE &&
            (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED),
        Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms(),
        context.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM),
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName),
        Build.VERSION.SDK_INT >= 28 && context.getSystemService(ActivityManager::class.java).isBackgroundRestricted)

    private fun alarmIntent() = Intent(context, CourseReminderReceiver::class.java).setAction(ACTION_FIRE)
        .setData("lighttimetable://reminder/next".toUri())

    override fun schedule(at: Instant) {
        check(access().exact) { "Exact alarm access required" }
        val operation = PendingIntent.getBroadcast(context, ALARM_ID, alarmIntent().putExtra(EXTRA_TRIGGER, at.toEpochMilli()),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val settingsActivity = (context.applicationContext as? CoreAppHost)?.coreContainer?.settingsActivityClass
            ?: ComponentActivity::class.java
        val show = PendingIntent.getActivity(context, ALARM_ID, Intent(context, settingsActivity),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at.toEpochMilli(), show), operation)
    }

    override fun cancel() {
        val operation = PendingIntent.getBroadcast(context, ALARM_ID, alarmIntent(), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
        if (operation != null) { alarms.cancel(operation); operation.cancel() }
    }

    override fun syncRinging(items: List<TimedReminder>, allowStart: Boolean): Boolean {
        if (items.isEmpty()) { context.stopService(Intent(context, ReminderRingingService::class.java)); return true }
        if (!allowStart && !ReminderRingingService.running) return false
        return runCatching { context.startForegroundService(Intent(context, ReminderRingingService::class.java)); true }.getOrDefault(false)
    }

    override fun syncNotified(valid: List<TimedReminder>, deliver: List<TimedReminder>) = QuietNotifications(context).sync(valid, deliver)

    companion object {
        const val CHANNEL = "ringing-reminders-v1"
        const val ACTION_FIRE = "com.lzx21.schedule.COURSE_REMINDER"
        const val EXTRA_TRIGGER = "reminder-trigger"
        const val ALARM_ID = 2730
        fun ensureChannel(context: Context) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.ringing_channel), NotificationManager.IMPORTANCE_HIGH).apply {
                    description = context.getString(R.string.ringing_channel_help)
                    setSound(null, null) // A looping alarm player owns the sound, independently of notification volume.
                })
        }
    }
}
