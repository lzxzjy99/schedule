package com.lzx21.schedule.platform.reminder

import android.app.*
import android.content.Context
import android.content.Intent
import com.lzx21.schedule.core.R
import com.lzx21.schedule.domain.reminder.TestReminder
import com.lzx21.schedule.domain.reminder.TimedReminder
import com.lzx21.schedule.domain.time.SchoolEnvironment
import com.lzx21.schedule.domain.time.AcademicCalendar
import java.time.format.DateTimeFormatter

object RingingNotification {
    const val ID = 2731
    const val STOP = "com.lzx21.schedule.STOP_RINGING"
    fun title(context: Context, item: TimedReminder) = if (item is TestReminder) context.getString(R.string.ringing_test) else item.title
    fun text(context: Context, items: List<TimedReminder>, calendar: AcademicCalendar = SchoolEnvironment.calendar): String = items.joinToString("\n") { item ->
        val time = item.start.atZone(calendar.zone).format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
        val location = if (calendar.campusLocationPrefix.isNotEmpty()) item.location.removePrefix(calendar.campusLocationPrefix) else item.location
        if (item is TestReminder) title(context, item) else "$time ${title(context, item)} $location".trim()
    }
    fun build(context: Context, items: List<TimedReminder> = emptyList(), failed: Boolean = false): Notification {
        AndroidReminders.ensureChannel(context)
        val stop = PendingIntent.getBroadcast(context, ID, Intent(context, CourseReminderReceiver::class.java).setAction(STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(context, ID, Intent(context, ReminderRingingActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val title = if (failed) context.getString(R.string.ringing_sound_failed) else items.singleOrNull()?.let { title(context, it) }
            ?: context.getString(R.string.ringing_title)
        val body = if (items.isEmpty()) context.getString(R.string.ringing_loading) else text(context, items)
        return Notification.Builder(context, AndroidReminders.CHANNEL).setSmallIcon(R.drawable.ic_course_reminder)
            .setContentTitle(title).setContentText(body).setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(open).setDeleteIntent(stop).addAction(Notification.Action.Builder(null,
                context.getString(R.string.ringing_stop), stop).build()).setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true).setOnlyAlertOnce(true).build()
    }
}
