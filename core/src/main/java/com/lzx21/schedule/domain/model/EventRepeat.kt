package com.lzx21.schedule.domain.model

import java.time.DayOfWeek

enum class RepeatFrequency(val label: String) {
    NONE("不重复"), DAILY("每天"), WEEKDAYS("每个工作日"), WEEKLY("每周"), MONTHLY("每月")
}

data class EventRepeat(val frequency: RepeatFrequency = RepeatFrequency.NONE, val count: Int = 1) {
    companion object { const val MAX_COUNT = 365 }
    val active get() = frequency != RepeatFrequency.NONE
    fun isValid() = if (active) count in 2..MAX_COUNT else count == 1
}

fun PersonalEvent.occurrences(): List<PersonalEvent> {
    val anchor = series()
    if (!anchor.repeat.active) return listOf(anchor)
    val first = anchor.start
    var weekday = first
    return List(anchor.repeat.count) { index ->
        val date = when (anchor.repeat.frequency) {
            RepeatFrequency.DAILY -> first.plusDays(index.toLong())
            RepeatFrequency.WEEKLY -> first.plusWeeks(index.toLong())
            RepeatFrequency.MONTHLY -> first.plusMonths(index.toLong())
            RepeatFrequency.WEEKDAYS -> {
                if (index > 0) {
                    do { weekday = weekday.plusDays(1) } while (weekday.dayOfWeek.value >= DayOfWeek.SATURDAY.value)
                }
                weekday
            }
            RepeatFrequency.NONE -> first
        }
        anchor.copy(start = date, seriesStart = first)
    }
}
