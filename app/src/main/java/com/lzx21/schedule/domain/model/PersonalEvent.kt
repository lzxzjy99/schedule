package com.lzx21.schedule.domain.model

import java.time.LocalDateTime

/** End is always derived from start and duration, never edited independently. */
data class PersonalEvent(
    val id: String,
    val title: String,
    val location: String,
    val start: LocalDateTime,
    val durationMinutes: Int,
    val revision: Long = 0,
    val repeat: EventRepeat = EventRepeat(),
    val seriesStart: LocalDateTime? = null,
) {
    val end: LocalDateTime get() = start.plusMinutes(durationMinutes.toLong())
    val occurrenceId: String get() = if (seriesStart == null) id else "$id@$start"
    fun series() = seriesStart?.let { copy(start = it, seriesStart = null) } ?: this
}

data class ScheduleConflict(val key: String, val title: String, val start: LocalDateTime, val end: LocalDateTime)
