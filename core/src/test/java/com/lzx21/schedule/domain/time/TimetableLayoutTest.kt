package com.lzx21.schedule.domain.time

import com.lzx21.schedule.coursePlan
import com.lzx21.schedule.courseText
import com.lzx21.schedule.domain.model.SavedTimetable
import com.lzx21.schedule.domain.model.CourseOccurrence
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimetableLayoutTest {
    private fun occurrence() = coursePlan(courseText()).let { plan ->
        SchoolEnvironment.calendar.occurrences(SavedTimetable(SchoolEnvironment.calendar.semester, plan.courses, plan.meetings, 1), 8).single()
    }
    private fun placeDay(courses: List<CourseOccurrence>) = TimetableLayout.place(courses.map { TimedItem(it.rule.id, it.start, it.end, it) })

    @Test fun `overlapping courses have distinct lanes`() {
        val first = occurrence()
        val second = first.copy(rule = first.rule.copy(id = "other"), start = first.start.plusMinutes(10))
        val layout = placeDay(listOf(second, first))
        assertEquals(setOf(0, 1), layout.map { it.lane }.toSet())
        assertTrue(layout.all { it.laneCount == 2 })
    }

    @Test fun `touching courses share full width`() {
        val first = occurrence()
        val second = first.copy(rule = first.rule.copy(id = "other"), start = first.end, end = first.end.plusHours(1))
        val layout = placeDay(listOf(first, second))
        assertTrue(layout.all { it.lane == 0 && it.laneCount == 1 })
    }

    @Test fun `chain overlaps reuse a lane and unrelated group regains full width`() {
        val base = occurrence()
        fun item(id: String, start: String, end: String) = base.copy(rule = base.rule.copy(id = id),
            start = base.start.toLocalDate().atTime(LocalTime.parse(start)), end = base.start.toLocalDate().atTime(LocalTime.parse(end)))
        val layout = placeDay(listOf(item("a", "09:00", "10:00"), item("b", "09:30", "10:30"),
            item("c", "10:00", "11:00"), item("d", "12:00", "13:00")))
        assertEquals(listOf(0, 1, 0, 0), layout.map { it.lane })
        assertEquals(listOf(2, 2, 2, 1), layout.map { it.laneCount })
        assertTrue(placeDay(emptyList()).isEmpty())
    }
}
