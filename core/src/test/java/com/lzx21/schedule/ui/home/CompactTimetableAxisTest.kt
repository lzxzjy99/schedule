package com.lzx21.schedule.ui.home

import com.lzx21.schedule.coursePlan
import com.lzx21.schedule.courseText
import com.lzx21.schedule.domain.time.SchoolEnvironment
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompactTimetableAxisTest {
    private val axis = CompactTimetableAxis()

    @Test fun `only school and early evening slots remain`() {
        assertEquals(SchoolEnvironment.calendar.slots, axis.slots)
        assertEquals(17, axis.rowCount)
        assertEquals(18, axis.boundaries.size)
        assertTrue(axis.slots.none { it.start == LocalTime.of(12, 20) || it.start == LocalTime.of(9, 35) })
    }

    @Test fun `break endpoints share one boundary without adding a row`() {
        assertEquals(listOf(LocalTime.of(9, 35), LocalTime.of(9, 55)), axis.boundaries[4].times)
        assertEquals(listOf(LocalTime.of(12, 20), LocalTime.of(13, 20)), axis.boundaries[7].times)
        assertEquals(listOf(LocalTime.of(20, 55), LocalTime.of(21, 15)), axis.boundaries[15].times)
    }

    @Test fun `contiguous time labels are deduplicated and outer endpoints retained`() {
        assertEquals(listOf(LocalTime.of(7, 0)), axis.boundaries.first().times)
        assertEquals(listOf(LocalTime.of(7, 30)), axis.boundaries[1].times)
        assertEquals(listOf(LocalTime.of(23, 0)), axis.boundaries.last().times)
    }

    @Test fun `multi period courses cover exactly their retained rows`() {
        val rule = coursePlan(courseText()).meetings.single()
        assertEquals(SlotSpan(4, 6), axis.span(rule))
        assertEquals(SlotSpan(6, 8), axis.span(rule.copy(firstPeriod = 5, lastPeriod = 6)))
        assertEquals(SlotSpan(14, 15), axis.span(rule.copy(firstPeriod = 13, lastPeriod = 13)))
    }

    @Test fun `compact location removes only leading campus identification`() {
        assertEquals("文萃楼F202", CourseDisplay.compactLocation("良乡校区文萃楼F202"))
        assertEquals("文萃楼F202", CourseDisplay.compactLocation(" 良乡校区： 文萃楼F202 "))
        assertEquals("中关村校区教室A", CourseDisplay.compactLocation("中关村校区教室A"))
        assertEquals("-1层B101", CourseDisplay.compactLocation("-1层B101"))
        assertEquals("教室旁良乡校区地图", CourseDisplay.compactLocation("教室旁良乡校区地图"))
        assertEquals("良乡校区", CourseDisplay.compactLocation("良乡校区"))
    }
}
