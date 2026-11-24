package com.lzx21.schedule.domain.importer

import com.lzx21.schedule.domain.time.SchoolEnvironment

sealed interface WeekPatternResult {
    data class Accepted(val weeks: Set<Int>) : WeekPatternResult
    data object Invalid : WeekPatternResult
}

object WeekPatternParser {
    private val token = Regex("^(\\d+)(?:-(\\d+))?周?(?:\\(([单双])周?\\))?$")

    fun parse(raw: String): WeekPatternResult {
        val text = raw.replace('，', ',').replace('、', ',').replace('（', '(').replace('）', ')')
            .replace(Regex("[—–－~～至]"), "-").replace(Regex("[\\s\\u00a0]+"), "")
        if (text.isEmpty() || text.length > 512) return WeekPatternResult.Invalid
        val weeks = sortedSetOf<Int>()
        for (part in text.split(',')) {
            val match = token.matchEntire(part) ?: return WeekPatternResult.Invalid
            val first = match.groupValues[1].toIntOrNull() ?: return WeekPatternResult.Invalid
            val end = match.groupValues[2]
            val last = if (end.isEmpty()) first else end.toIntOrNull() ?: return WeekPatternResult.Invalid
            if (first !in 1..SchoolEnvironment.calendar.MAX_SUPPORTED_WEEK || last !in first..SchoolEnvironment.calendar.MAX_SUPPORTED_WEEK) return WeekPatternResult.Invalid
            val parity = match.groupValues[3]
            weeks += (first..last).filter { parity.isEmpty() || (if (parity == "单") it % 2 == 1 else it % 2 == 0) }
        }
        return if (weeks.isEmpty()) WeekPatternResult.Invalid else WeekPatternResult.Accepted(weeks.toSet())
    }

    fun format(weeks: Set<Int>): String {
        val groups = mutableListOf<String>()
        val sorted = weeks.sorted()
        var index = 0
        while (index < sorted.size) {
            val first = sorted[index]
            var last = first
            while (index + 1 < sorted.size && sorted[index + 1] == last + 1) last = sorted[++index]
            groups += if (first == last) "$first" else "$first-$last"
            index++
        }
        return groups.joinToString(",") + "周"
    }
}
