package com.lzx21.schedule.ui.home

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

data class TimetableHighlight(val day: Int, val activeRow: Int? = null, val breakBoundary: Int? = null)

/** Highlight real dates and half-open slots; a collapsed break is a boundary, never a class. */
fun timetableHighlight(monday: LocalDate, now: LocalDateTime, axis: CompactTimetableAxis): TimetableHighlight? {
    val day = ChronoUnit.DAYS.between(monday, now.toLocalDate())
    if (day !in 0L..6L) return null
    val time = now.toLocalTime()
    val activeRow = axis.slots.indexOfFirst { time >= it.start && time < it.end }.takeIf { it >= 0 }
    val boundary = if (activeRow == null && time >= axis.slots.first().start && time < axis.slots.last().end) {
        axis.slots.indexOfFirst { time < it.start }.takeIf { it > 0 }
    } else null
    return TimetableHighlight(day.toInt(), activeRow, boundary)
}
