package com.lzx21.schedule.domain.reminder

import com.lzx21.schedule.coursePlan
import com.lzx21.schedule.courseText
import com.lzx21.schedule.domain.model.AppSettings
import com.lzx21.schedule.domain.model.SavedTimetable
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class CourseRemindersTest {
    private val settings = AppSettings()
    private val parsed = coursePlan(courseText(schedule = "1周,3-5周,星期一,第3节-第4节,良乡校区F202"))
    private val saved = SavedTimetable(settings.semester, parsed.courses, parsed.meetings, 1)

    @Test fun `default thirty minutes uses explicit weeks and the start of a whole course`() {
        val plan = ReminderRules.plan(ReminderSource(settings, saved))
        assertEquals(4, plan.size)
        assertEquals(Instant.parse("2026-09-21T01:25:00Z"), plan.first().trigger)
        assertEquals(Instant.parse("2026-10-19T01:25:00Z"), plan.last().trigger)
        assertEquals(Instant.parse("2026-10-19T03:30:00Z"), plan.last().end)
        assertTrue(plan.none { (it as CourseReminder).occurrence.start.toLocalDate() == settings.weekOneMonday.plusWeeks(1) })
    }

    @Test fun `disabled missing or different semester does not generate reminders`() {
        assertTrue(ReminderRules.plan(ReminderSource(settings.copy(remindersEnabled = false), saved)).isEmpty())
        assertTrue(ReminderRules.plan(ReminderSource(settings, null)).isEmpty())
        assertTrue(ReminderRules.plan(ReminderSource(settings.copy(term = 2), saved)).isEmpty())
    }

    @Test fun `lead time crosses midnight and calendar changes move the same raw weeks`() {
        val early = saved.copy(meetings = saved.meetings.map { it.copy(firstPeriod = 1, lastPeriod = 1) })
        val dayBefore = ReminderRules.plan(ReminderSource(settings.copy(reminderMinutes = 1440), early)).first()
        assertEquals(Instant.parse("2026-09-20T00:00:00Z"), dayBefore.trigger)
        val shifted = settings.copy(weekOneMonday = settings.weekOneMonday.plusWeeks(1))
        val plan = ReminderRules.plan(ReminderSource(shifted, saved.copy(semester = shifted.semester)))
        assertEquals(Instant.parse("2026-09-28T01:25:00Z"), plan.first().trigger)
    }

    @Test fun `delivery rejects stale early and more than five minutes late alarms`() {
        val plan = ReminderRules.plan(ReminderSource(settings, saved))
        val item = plan.last()
        assertTrue(ReminderRules.due(plan, item.trigger, item.trigger.minusMillis(1)).isEmpty())
        assertEquals(listOf(item), ReminderRules.due(plan, item.trigger, item.trigger))
        assertEquals(listOf(item), ReminderRules.due(plan, item.trigger, item.start.minusMillis(1)))
        assertEquals(listOf(item), ReminderRules.due(plan, item.trigger, item.start))
        assertTrue(ReminderRules.due(plan, item.trigger, item.start.plusSeconds(300)).isEmpty())
        assertTrue(ReminderRules.due(plan, item.trigger.plusSeconds(1), item.trigger.plusSeconds(1)).isEmpty())
        assertEquals(item.trigger, ReminderRules.next(plan, item.trigger))
    }

    @Test fun `simultaneous lessons all deliver and unchanged imports retain stable identities`() {
        val other = coursePlan(courseText(code = "PHY10001", name = "物理", schedule = "5周,星期一,第3节,F203"))
        val both = saved.copy(courses = saved.courses + other.courses, meetings = saved.meetings + other.meetings)
        val plan = ReminderRules.plan(ReminderSource(settings, both))
        val now = Instant.parse("2026-10-19T01:00:00Z")
        val next = ReminderRules.next(plan, now)!!
        assertEquals(2, ReminderRules.due(plan, next, next).size)
        assertEquals(plan, ReminderRules.plan(ReminderSource(settings, both.copy(revision = 20))))
    }
}

