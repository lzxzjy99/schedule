package com.lzx21.schedule.ui.home

import com.lzx21.schedule.coursePlan
import com.lzx21.schedule.courseText
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.model.SavedTimetable
import com.lzx21.schedule.domain.time.SchoolEnvironment
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class TimetableBoardItemsTest {
    private val axis = CompactTimetableAxis()
    private val monday = LocalDate.of(2026, 10, 19)

    @Test fun `partial events interpolate within rows while breaks have zero height`() {
        assertEquals(4f, axis.position(9 * 60 + 40), .001f)
        assertEquals(4f, axis.position(9 * 60 + 55), .001f)
        assertEquals(16 + 20f / 45, axis.position(22 * 60 + 35), .001f)
        assertEquals(0f, axis.position(0), .001f)
        assertEquals(17f, axis.position(1440), .001f)
    }

    @Test fun `overnight event splits onto the correct day columns and clips hidden hours`() {
        val event = PersonalEvent("night", "跨日", "", monday.atTime(22, 15), 600, 1)
        val items = boardItems(monday, emptyList(), listOf(event), axis).map { it.item.value }
        assertEquals(listOf(0, 1), items.map { it.day })
        assertEquals(16f, items[0].firstRow, .001f)
        assertEquals(17f, items[0].endRow, .001f)
        assertEquals(0f, items[1].firstRow, .001f)
        assertEquals(2 + 15f / 45, items[1].endRow, .001f)
        assertTrue(items.all { it.event == event })
        assertTrue(boardItems(monday, emptyList(), listOf(event.copy(start = monday.atTime(0, 15), durationMinutes = 60)), axis).isEmpty())
    }

    @Test fun `overlapping courses and events use a shared lane allocator`() {
        val plan = coursePlan(courseText())
        val courses = SchoolEnvironment.calendar.occurrences(SavedTimetable(SchoolEnvironment.calendar.semester, plan.courses, plan.meetings, 1), 5)
        val event = PersonalEvent("study", "重叠日程", "", courses.single().start, 45, 1)
        val items = boardItems(monday, courses, listOf(event), axis)
        assertEquals(setOf(0, 1), items.map { it.lane }.toSet())
        assertTrue(items.all { it.laneCount == 2 })
        val touching = event.copy(start = courses.single().end)
        assertTrue(boardItems(monday, courses, listOf(touching), axis).all { it.laneCount == 1 })
    }

    @Test fun `hiddenBoardEvents surfaces events wholly inside collapsed intervals`() {
        val early = PersonalEvent("early", "晨跑", "", monday.atTime(6, 15), 45, 1)
        val lunch = PersonalEvent("lunch", "午饭", "", monday.plusDays(1).atTime(12, 20), 40, 1)
        val visible = PersonalEvent("visible", "正课外讨论", "", monday.plusDays(2).atTime(14, 0), 45, 1)
        val hidden = hiddenBoardEvents(monday, listOf(early, lunch, visible), axis)
        assertEquals(listOf(early, lunch), hidden)
    }
}
