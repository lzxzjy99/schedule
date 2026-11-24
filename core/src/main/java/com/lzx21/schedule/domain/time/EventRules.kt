package com.lzx21.schedule.domain.time

import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.model.SavedTimetable
import com.lzx21.schedule.domain.model.ScheduleConflict
import com.lzx21.schedule.domain.model.RepeatFrequency
import java.time.DayOfWeek
import java.time.LocalDateTime

object EventRules {
    const val MAX_TITLE = 80
    const val MAX_LOCATION = 120
    const val MAX_DURATION = 23 * 60 + 59
    const val MIN_YEAR = 1970
    const val MAX_YEAR = 9998

    fun isValidStart(start: LocalDateTime) = start.year in MIN_YEAR..MAX_YEAR && start.second == 0 && start.nano == 0

    fun validationIssue(event: PersonalEvent): EventIssue? = when {
        event.id.isBlank() || event.id.length > 100 -> EventIssue.IDENTITY
        event.title.isBlank() || event.title != event.title.trim() || event.title.length > MAX_TITLE -> EventIssue.TITLE
        event.location != event.location.trim() || event.location.length > MAX_LOCATION -> EventIssue.LOCATION
        event.durationMinutes !in 1..MAX_DURATION -> EventIssue.DURATION
        event.revision !in 0 until Long.MAX_VALUE -> EventIssue.REVISION
        !isValidStart(event.start) -> EventIssue.START
        !event.repeat.isValid() -> EventIssue.REPEAT
        event.repeat.frequency == RepeatFrequency.WEEKDAYS && event.start.dayOfWeek.value >= DayOfWeek.SATURDAY.value -> EventIssue.REPEAT
        else -> null
    }
    fun isValid(event: PersonalEvent) = validationIssue(event) == null

    fun overlaps(start: LocalDateTime, end: LocalDateTime, otherStart: LocalDateTime, otherEnd: LocalDateTime) =
        start < otherEnd && otherStart < end

    fun conflicts(event: PersonalEvent, others: List<PersonalEvent>, timetable: SavedTimetable?): List<ScheduleConflict> {
        require(isValid(event))
        val personal = others.filter { it.id != event.id && overlaps(event.start, event.end, it.start, it.end) }
            .map { ScheduleConflict("event:${it.occurrenceId}:${it.revision}", it.title, it.start, it.end) }
        val school = timetable?.let { saved ->
            val first = SchoolEnvironment.calendar.weekOf(event.start.toLocalDate(), saved.semester).coerceAtLeast(1)
            val last = SchoolEnvironment.calendar.weekOf(event.end.minusNanos(1).toLocalDate(), saved.semester)
                .coerceAtMost(SchoolEnvironment.calendar.MAX_SUPPORTED_WEEK)
            (first..last).flatMap { SchoolEnvironment.calendar.occurrences(saved, it) }
                .filter { overlaps(event.start, event.end, it.start, it.end) }
                .map { ScheduleConflict("course:${it.rule.id}:${it.start}", it.course.name, it.start, it.end) }
        }.orEmpty()
        return (personal + school).sortedWith(compareBy({ it.start }, { it.key }))
    }
}

enum class EventIssue { IDENTITY, TITLE, LOCATION, DURATION, REVISION, START, REPEAT }
