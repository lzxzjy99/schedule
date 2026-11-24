package com.lzx21.schedule.domain.time

import com.lzx21.schedule.coursePlan
import com.lzx21.schedule.courseText
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.model.SavedTimetable
import java.time.LocalDateTime
import org.junit.Assert.*
import org.junit.Test

class EventRulesTest {
    private val event = PersonalEvent("id", "自习", "图书馆", LocalDateTime.parse("2026-10-19T21:15"), 80)

    @Test fun `duration controls end including midnight and invalid input is rejected`() {
        assertEquals(LocalDateTime.parse("2026-10-19T22:35"), event.end)
        assertEquals(LocalDateTime.parse("2026-10-20T00:15"), event.copy(durationMinutes = 180).end)
        assertTrue(EventRules.isValid(event))
        listOf(event.copy(title = " "), event.copy(title = " 自习"), event.copy(durationMinutes = 0),
            event.copy(durationMinutes = 1440), event.copy(start = event.start.plusSeconds(1)),
            event.copy(title = "字".repeat(81)), event.copy(revision = -1)).forEach { assertFalse(EventRules.isValid(it)) }
        assertTrue(EventRules.isValidStart(LocalDateTime.parse("1970-01-01T00:00")))
        assertTrue(EventRules.isValidStart(LocalDateTime.parse("9998-12-31T23:59")))
        listOf(LocalDateTime.parse("1969-12-31T23:59"), LocalDateTime.parse("9999-01-01T00:00"),
            event.start.plusNanos(1)).forEach { assertFalse(EventRules.isValidStart(it)) }
    }

    @Test fun `conflicts use real half open intervals and exclude the event being edited`() {
        val after = event.copy(id = "after", start = event.end)
        val before = event.copy(id = "before", start = event.start.minusMinutes(80))
        val overlap = event.copy(id = "overlap", start = event.end.minusMinutes(1), revision = 2)
        val conflicts = EventRules.conflicts(event, listOf(before, after, event, overlap), null)
        assertEquals(listOf("event:overlap:2"), conflicts.map { it.key })
    }

    @Test fun `Sunday overnight conflicts query the following teaching week`() {
        val plan = coursePlan(courseText(schedule = "6周,星期一,第1节,教室A"))
        val saved = SavedTimetable(SchoolEnvironment.calendar.semester, plan.courses, plan.meetings, 1)
        val overnight = event.copy(start = LocalDateTime.parse("2026-10-25T22:15"), durationMinutes = 660)
        val conflicts = EventRules.conflicts(overnight, emptyList(), saved)
        assertEquals(1, conflicts.size)
        assertEquals(LocalDateTime.parse("2026-10-26T08:00"), conflicts.single().start)
        assertTrue(EventRules.conflicts(overnight.copy(durationMinutes = 585), emptyList(), saved).isEmpty())
    }

    @Test fun `hidden lunch breaks still participate in conflicts`() {
        val plan = coursePlan(courseText(schedule = "5周,星期一,第5节-第6节,教室A"))
        val saved = SavedTimetable(SchoolEnvironment.calendar.semester, plan.courses, plan.meetings, 1)
        val lunch = event.copy(start = LocalDateTime.parse("2026-10-19T12:30"), durationMinutes = 15)
        assertEquals(1, EventRules.conflicts(lunch, emptyList(), saved).size)
    }
}
