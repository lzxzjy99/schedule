package com.lzx21.schedule.domain.model

import com.lzx21.schedule.domain.time.EventRules
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

data class DeadlineAt(val date: LocalDate, val time: LocalTime? = null) {
    fun isValid() = date.year in EventRules.MIN_YEAR..EventRules.MAX_YEAR &&
        (time == null || time.second == 0 && time.nano == 0)

    fun hasPassed(now: LocalDateTime) = if (time == null) now.toLocalDate() > date else now >= date.atTime(time)
}

data class DeadlineTask(
    val id: String,
    val title: String,
    val due: DeadlineAt,
    val done: Boolean = false,
    val revision: Long = 0,
) {
    fun isValid() = id.isNotBlank() && id.length <= 100 && title.isNotBlank() &&
        title.length <= EventRules.MAX_TITLE && title == title.trim() && due.isValid() && revision in 0 until Long.MAX_VALUE
}
