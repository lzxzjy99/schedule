package com.lzx21.schedule.domain.time

import com.lzx21.schedule.coursePlan
import com.lzx21.schedule.courseText
import com.lzx21.schedule.domain.model.SavedTimetable
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BitAcademicCalendarTest {
    @Test fun `corrected fifth week spans Monday through Sunday`() {
        assertEquals(5, BitAcademicCalendar.weekOf(LocalDate.of(2026, 10, 19)))
        assertEquals(5, BitAcademicCalendar.weekOf(LocalDate.of(2026, 10, 25)))
        assertEquals(6, BitAcademicCalendar.weekOf(LocalDate.of(2026, 10, 26)))
        assertEquals(LocalDate.of(2026, 10, 19), BitAcademicCalendar.monday(5))
    }

    @Test fun `date before semester is not silently assigned first week`() {
        assertEquals(0, BitAcademicCalendar.weekOf(LocalDate.of(2026, 9, 20)))
        assertEquals(1, BitAcademicCalendar.weekOf(LocalDate.of(2026, 9, 21)))
    }

    @Test fun `course uses first actual start and last actual end including break`() {
        val plan = coursePlan(courseText())
        val saved = SavedTimetable(BitAcademicCalendar.semester, plan.courses, plan.meetings, 1)
        val actual = BitAcademicCalendar.occurrences(saved, 5).single()
        assertEquals(LocalDate.of(2026, 10, 19), actual.start.toLocalDate())
        assertEquals(LocalTime.of(9, 55), actual.start.toLocalTime())
        assertEquals(LocalTime.of(11, 30), actual.end.toLocalTime())
        assertTrue(BitAcademicCalendar.occurrences(saved, 17).isEmpty())
    }

    @Test fun `teacher segments activate exactly in their specified weeks`() {
        val plan = coursePlan(courseText(teacher = "教师甲", schedule = "2周,星期一,第3节-第4节,F202") + "\n" +
            courseText(teacher = "教师乙", schedule = "1周,3-16周,星期一,第3节-第4节,F202"))
        val saved = SavedTimetable(BitAcademicCalendar.semester, plan.courses, plan.meetings, 1)
        assertEquals("教师甲", BitAcademicCalendar.occurrences(saved, 2).single().rule.teacher)
        assertEquals("教师乙", BitAcademicCalendar.occurrences(saved, 1).single().rule.teacher)
        assertEquals("教师乙", BitAcademicCalendar.occurrences(saved, 8).single().rule.teacher)
    }

    @Test fun `all confirmed periods and early evening slots stay ordered`() {
        assertEquals(13, BitAcademicCalendar.periods.size)
        assertEquals(LocalTime.of(8, 0), BitAcademicCalendar.periods.first().start)
        assertEquals(LocalTime.of(20, 55), BitAcademicCalendar.periods.last().end)
        assertEquals(LocalTime.of(7, 0), BitAcademicCalendar.slots.first().start)
        assertEquals(LocalTime.of(21, 15), BitAcademicCalendar.slots.first { it.label == "晚间" }.start)
        assertTrue(BitAcademicCalendar.slots.zipWithNext().all { (first, second) -> first.end <= second.start })
    }
}
