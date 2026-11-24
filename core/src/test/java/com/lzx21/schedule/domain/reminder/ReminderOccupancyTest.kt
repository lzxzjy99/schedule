package com.lzx21.schedule.domain.reminder

import com.lzx21.schedule.coursePlan
import com.lzx21.schedule.courseText
import com.lzx21.schedule.domain.model.*
import java.time.Instant
import java.time.LocalDateTime
import org.junit.Assert.*
import org.junit.Test

class ReminderOccupancyTest {
    private val settings = AppSettings()
    private val parsed = coursePlan(courseText(schedule = "5周,星期一,第3节-第4节,F202"))
    private val saved = SavedTimetable(settings.semester, parsed.courses, parsed.meetings, 1)
    private val source = ReminderSource(settings, saved)
    private val course = ReminderRules.plan(source).single()
    private val busy = PersonalEvent("busy", "早间安排", "", LocalDateTime.parse("2026-10-19T09:00"), 30)

    @Test fun `active event silences class reminder even with event reminder switch off`() {
        val state = source.copy(events = listOf(busy), settings = settings.copy(eventRemindersEnabled = false))
        assertTrue(ReminderRules.notificationOnly(course, state, course.trigger))
        assertFalse(ReminderRules.notificationOnly(course, state, busy.end.atZone(com.lzx21.schedule.domain.time.SchoolEnvironment.calendar.zone).toInstant()))
        assertTrue(ReminderRules.notificationOnly(course, state, busy.start.atZone(com.lzx21.schedule.domain.time.SchoolEnvironment.calendar.zone).toInstant()))
    }
    @Test fun `active school course silences personal event even when course reminders are disabled`() {
        val event = PersonalEvent("next", "开会", "", LocalDateTime.parse("2026-10-19T10:30"), 30)
        val item = EventReminder(event, Instant.parse("2026-10-19T02:20:00Z"))
        assertTrue(ReminderRules.notificationOnly(item, source.copy(settings = settings.copy(remindersEnabled = false)), item.trigger))
        assertFalse(ReminderRules.notificationOnly(item, source, Instant.parse("2026-10-19T03:30:00Z")))
    }
    @Test fun `actual late delivery checks occupancy then and does not silence the target itself`() {
        assertFalse(ReminderRules.notificationOnly(course, source, course.start.plusSeconds(60)))
        val event = busy.copy(id = "target")
        val own = EventReminder(event, Instant.parse("2026-10-19T00:50:00Z"))
        assertFalse(ReminderRules.notificationOnly(own, source.copy(events = listOf(event)), own.start.plusSeconds(10)))
        val later = busy.copy(start = busy.start.plusMinutes(27))
        assertFalse(ReminderRules.notificationOnly(course, source.copy(events = listOf(later)), course.trigger))
        assertTrue(ReminderRules.notificationOnly(course, source.copy(events = listOf(later)), course.trigger.plusSeconds(180)))
    }
    @Test fun `cross midnight events block notifications and test ringing remains available`() {
        val overnight = busy.copy(start = LocalDateTime.parse("2026-10-18T23:30"), durationMinutes = 600)
        val state = source.copy(events = listOf(overnight))
        assertTrue(ReminderRules.notificationOnly(course, state, course.trigger))
        assertFalse(ReminderRules.notificationOnly(TestReminder(course.trigger), state, course.trigger))
    }
}
