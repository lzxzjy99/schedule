package com.lzx21.schedule.ui.home

import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimetableHighlightTest {
    private val monday = LocalDate.of(2026, 10, 19)
    private val axis = CompactTimetableAxis()

    @Test fun `today is highlighted by actual date only within the visible week`() {
        assertNull(timetableHighlight(monday.minusWeeks(1), monday.atTime(10, 0), axis))
        assertNull(timetableHighlight(monday.plusWeeks(1), monday.atTime(10, 0), axis))
        for (day in 0..6) {
            assertEquals(day, timetableHighlight(monday, monday.plusDays(day.toLong()).atTime(10, 0), axis)?.day)
        }
    }

    @Test fun `all school early and evening slots include start and exclude end`() {
        axis.slots.forEachIndexed { row, slot ->
            assertEquals(row, at(slot.start)?.activeRow)
            assertEquals(row, at(slot.end.minusNanos(1))?.activeRow)
            val next = axis.slots.getOrNull(row + 1)
            assertEquals(if (next?.start == slot.end) row + 1 else null, at(slot.end)?.activeRow)
        }
    }

    @Test fun `all folded breaks use their boundary instead of an active class`() {
        axis.slots.zipWithNext().forEachIndexed { index, (previous, next) ->
            if (previous.end < next.start) {
                assertEquals(TimetableHighlight(0, breakBoundary = index + 1), at(previous.end))
                assertEquals(TimetableHighlight(0, breakBoundary = index + 1), at(next.start.minusNanos(1)))
            }
        }
        assertEquals(TimetableHighlight(0, breakBoundary = 7), at(LocalTime.NOON.plusMinutes(45)))
    }

    @Test fun `outside displayed hours keeps today without clamping into a slot`() {
        listOf(LocalTime.MIDNIGHT, LocalTime.of(6, 59), LocalTime.of(23, 0), LocalTime.MAX).forEach {
            assertEquals(TimetableHighlight(0), at(it))
        }
    }

    @Test fun `midnight moves today and crossing Sunday removes highlight from the old week`() {
        assertEquals(TimetableHighlight(1), timetableHighlight(monday, monday.plusDays(1).atTime(LocalTime.MAX), axis))
        assertEquals(TimetableHighlight(2), timetableHighlight(monday, monday.plusDays(2).atStartOfDay(), axis))
        assertEquals(TimetableHighlight(6), timetableHighlight(monday, monday.plusDays(6).atTime(LocalTime.MAX), axis))
        assertNull(timetableHighlight(monday, monday.plusDays(7).atStartOfDay(), axis))
        assertEquals(TimetableHighlight(0), timetableHighlight(monday.plusWeeks(1), monday.plusWeeks(1).atStartOfDay(), axis))
    }

    private fun at(time: LocalTime) = timetableHighlight(monday, monday.atTime(time), axis)
}
