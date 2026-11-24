package com.lzx21.schedule.platform.reminder

import android.app.*
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.lzx21.schedule.coursePlan
import com.lzx21.schedule.courseText
import com.lzx21.schedule.domain.model.AppSettings
import com.lzx21.schedule.domain.model.SavedTimetable
import com.lzx21.schedule.domain.reminder.*
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class AndroidRemindersTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val device = AndroidReminders(context)
    private val parsed = coursePlan(courseText())
    private val settings = AppSettings()
    private val saved = SavedTimetable(settings.semester, parsed.courses, parsed.meetings, 1)
    private val plan = ReminderRules.plan(ReminderSource(settings, saved))

    @Test fun `one immutable alarm clock replaces previous wakeup and cancels cleanly`() {
        val manager = context.getSystemService(AlarmManager::class.java)
        val alarms = shadowOf(manager)
        val first = Instant.parse("2026-10-19T01:25:00Z")
        device.schedule(first)
        device.schedule(first.plusSeconds(60))
        assertEquals(1, alarms.scheduledAlarms.size)
        val alarm = alarms.scheduledAlarms.single()
        assertEquals(AlarmManager.RTC_WAKEUP, alarm.type)
        assertEquals(first.plusSeconds(60).toEpochMilli(), alarm.triggerAtTime)
        assertEquals(first.plusSeconds(60).toEpochMilli(), manager.nextAlarmClock.triggerTime)
        assertTrue(shadowOf(alarm.operation).flags and PendingIntent.FLAG_IMMUTABLE != 0)
        val intent = shadowOf(alarm.operation).savedIntent
        assertEquals(AndroidReminders.ACTION_FIRE, intent.action)
        assertEquals(first.plusSeconds(60).toEpochMilli(), intent.getLongExtra(AndroidReminders.EXTRA_TRIGGER, 0))
        device.cancel()
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }
    @Test fun `ongoing alarm notification has explicit stop broadcast and shared delete intent`() {
        val item = plan.last()
        val note = RingingNotification.build(context, listOf(item))
        assertEquals(item.title, note.extras.getString(Notification.EXTRA_TITLE))
        assertTrue(note.extras.getString(Notification.EXTRA_TEXT)!!.contains("09:55"))
        assertTrue(note.extras.getString(Notification.EXTRA_TEXT)!!.contains("文萃楼F202"))
        assertEquals(Notification.CATEGORY_ALARM, note.category)
        assertEquals(0L, note.timeoutAfter)
        assertTrue(note.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals(RingingNotification.STOP, shadowOf(note.actions.single().actionIntent).savedIntent.action)
        val stop = shadowOf(note.actions.single().actionIntent)
        assertTrue(stop.isBroadcast)
        assertTrue(stop.isImmutable)
        assertEquals(CourseReminderReceiver::class.java.name, stop.savedIntent.component!!.className)
        assertEquals(note.actions.single().actionIntent, note.deleteIntent)
        assertEquals(ReminderRingingActivity::class.java.name, shadowOf(note.contentIntent).savedIntent.component!!.className)
        val channel = context.getSystemService(NotificationManager::class.java).getNotificationChannel(AndroidReminders.CHANNEL)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertNull(channel.sound) // Looping player, rather than channel, produces the alarm audio.
    }
    @Test fun `background reconcile defers service start until exact alarm or foreground entry`() {
        assertFalse(device.syncRinging(plan, false))
        assertTrue(device.syncRinging(plan, true))
        assertEquals(ReminderRingingService::class.java.name, shadowOf(context as android.app.Application).nextStartedService.component!!.className)
        assertTrue(device.syncRinging(emptyList(), false))
    }
    @Test fun `existing course links still resolve current course and reject unrelated links`() {
        val item = plan.last() as CourseReminder
        val intent = ReminderLink.intent(context, item)
        assertEquals(item.occurrence, ReminderLink.parse(intent)?.resolve(saved))
        assertNull(ReminderLink.parse(intent)?.resolve(saved.copy(meetings = emptyList())))
        assertNull(ReminderLink.parse(Intent(Intent.ACTION_VIEW)))
    }
    @Test fun `busy reminders use silent non vibrating channel without starting audio and dismissed notes stay dismissed`() {
        val manager = context.getSystemService(NotificationManager::class.java)
        val item = plan.last()
        device.syncNotified(listOf(item), listOf(item))
        val channel = manager.getNotificationChannel(QuietNotifications.CHANNEL)
        assertNull(channel.sound)
        assertFalse(channel.shouldVibrate())
        val note = manager.activeNotifications.single()
        assertEquals(item.title, note.notification.extras.getString(Notification.EXTRA_TITLE))
        assertNull(note.notification.sound)
        assertEquals(0, note.notification.flags and Notification.FLAG_ONGOING_EVENT)
        assertNull(shadowOf(context as android.app.Application).nextStartedService)
        manager.cancel(note.tag, note.id)
        device.syncNotified(listOf(item), emptyList())
        assertTrue(manager.activeNotifications.isEmpty())
        device.syncNotified(listOf(item), listOf(item))
        device.syncNotified(emptyList(), emptyList())
        assertTrue(manager.activeNotifications.isEmpty())
    }
}
