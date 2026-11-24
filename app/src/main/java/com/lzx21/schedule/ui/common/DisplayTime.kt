package com.lzx21.schedule.ui.common

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Presentation only. Teaching-week and duration calculations remain in the domain. */
internal object DisplayTime {
    private val shortDate = DateTimeFormatter.ofPattern("M月d日")
    private val fullDate = DateTimeFormatter.ofPattern("yyyy年M月d日")
    private val clock = DateTimeFormatter.ofPattern("HH:mm")
    fun date(value: LocalDate, includeYear: Boolean = false): String = value.format(if (includeYear) fullDate else shortDate)
    fun dateTime(value: LocalDateTime, includeYear: Boolean = false): String = "${date(value.toLocalDate(), includeYear)} ${value.format(clock)}"
    fun start(start: LocalDateTime, end: LocalDateTime): String = dateTime(start, start.year != end.year)
    fun end(start: LocalDateTime, end: LocalDateTime): String =
        (if (end.toLocalDate() == start.toLocalDate().plusDays(1)) "次日 " else "") + dateTime(end, start.year != end.year)
    fun range(start: LocalDateTime, end: LocalDateTime): String = "${this.start(start, end)}—${
        if (start.toLocalDate() == end.toLocalDate()) end.format(clock) else this.end(start, end)}"
}
