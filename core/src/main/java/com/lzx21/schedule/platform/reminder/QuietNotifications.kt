package com.lzx21.schedule.platform.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import android.app.Activity
import androidx.activity.ComponentActivity
import com.lzx21.schedule.CoreAppHost
import com.lzx21.schedule.core.R
import com.lzx21.schedule.domain.reminder.CourseReminder
import com.lzx21.schedule.domain.reminder.TimedReminder

/** Reconcile existing notifications, but never recreate one the user already dismissed. */
class QuietNotifications(private val context: Context,
    private val mainActivityClass: Class<out Activity>? = (context.applicationContext as? CoreAppHost)?.coreContainer?.mainActivityClass) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    init {
        manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.quiet_channel), NotificationManager.IMPORTANCE_DEFAULT).apply {
            setSound(null, null)
            enableVibration(false)
        })
    }
    fun sync(valid: List<TimedReminder>, deliver: List<TimedReminder>) {
        val byKey = valid.associateBy { it.key }
        val existing = manager.activeNotifications.filter { it.tag?.startsWith(PREFIX) == true }
        existing.filter { it.tag?.removePrefix(PREFIX) !in byKey }.forEach { manager.cancel(it.tag, it.id) }
        val updateKeys = existing.mapNotNull { it.tag?.removePrefix(PREFIX) }.toSet() + deliver.map { it.key }
        byKey.values.filter { it.key in updateKeys }.forEach { item ->
            val intent = if (item is CourseReminder) ReminderLink.intent(context, item, mainActivityClass)
                else Intent(context, mainActivityClass ?: ComponentActivity::class.java)
            val open = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val body = RingingNotification.text(context, listOf(item)) + "\n" + context.getString(R.string.quiet_reason)
            val note = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_course_reminder)
                .setContentTitle(item.title).setContentText(body).setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(open).setCategory(NotificationCompat.CATEGORY_REMINDER).setAutoCancel(true)
                .setSilent(true).setOnlyAlertOnce(true).setWhen(item.trigger.toEpochMilli()).build()
            manager.notify(PREFIX + item.key, 0, note)
        }
    }
    companion object { const val CHANNEL = "quiet-reminders-v1"; private const val PREFIX = "quiet:" }
}
