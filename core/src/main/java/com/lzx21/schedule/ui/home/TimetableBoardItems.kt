package com.lzx21.schedule.ui.home

import com.lzx21.schedule.domain.model.CourseOccurrence
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.time.TimedItem
import com.lzx21.schedule.domain.time.TimetableLayout
import java.time.LocalDate
import java.time.format.DateTimeFormatter

data class BoardBlock(
    val day: Int,
    val firstRow: Float,
    val endRow: Float,
    val course: CourseOccurrence? = null,
    val event: PersonalEvent? = null,
) {
    val title: String get() = course?.course?.name ?: requireNotNull(event).title
    val tag: String get() = course?.let { "course-${it.rule.id}" } ?: "event-${requireNotNull(event).id}-$day"
    val subtitle: String get() = course?.let { CourseDisplay.compactLocation(it.rule.location) }
        ?: requireNotNull(event).let { it.location.ifBlank {
            val time = DateTimeFormatter.ofPattern("HH:mm")
            "${it.start.format(time)}—${if (it.end.toLocalDate() > it.start.toLocalDate()) "次日" else ""}${it.end.format(time)}"
        } }
}

/** Split events at real midnights, then project each visible part onto the compact display axis. */
fun boardItems(monday: LocalDate, courses: List<CourseOccurrence>, events: List<PersonalEvent>, axis: CompactTimetableAxis) =
    (0..6).flatMap { day ->
        val date = monday.plusDays(day.toLong())
        val from = date.atStartOfDay()
        val until = date.plusDays(1).atStartOfDay()
        val lessons = courses.filter { it.start.toLocalDate() == date }.map { course ->
            val span = axis.span(course.rule)
            TimedItem("course:${course.rule.id}", course.start, course.end,
                BoardBlock(day, span.firstRow.toFloat(), span.endRow.toFloat(), course = course))
        }
        val personal = events.filter { it.start < until && it.end > from }.mapNotNull { event ->
            val start = maxOf(from, event.start)
            val end = minOf(until, event.end)
            val firstRow = axis.position(start.toLocalTime().toSecondOfDay() / 60)
            val endRow = axis.position(if (end == until) 1440 else end.toLocalTime().toSecondOfDay() / 60)
            if (endRow <= firstRow) null else TimedItem("event:${event.occurrenceId}", start, end,
                BoardBlock(day, firstRow, endRow, event = event))
        }
        TimetableLayout.place(lessons + personal)
    }

/** Events overlapping the shown week that fall completely inside collapsed axis intervals. */
fun hiddenBoardEvents(monday: LocalDate, events: List<PersonalEvent>, axis: CompactTimetableAxis): List<PersonalEvent> {
    val weekStart = monday.atStartOfDay()
    val weekEnd = monday.plusDays(7).atStartOfDay()
    val visibleKeys = boardItems(monday, emptyList(), events, axis)
        .mapNotNull { it.item.value.event?.occurrenceId }
        .toSet()
    return events.filter { it.start < weekEnd && it.end > weekStart && it.occurrenceId !in visibleKeys }
}
