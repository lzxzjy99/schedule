package com.lzx21.schedule.ui.home

import com.lzx21.schedule.domain.model.MeetingRule
import com.lzx21.schedule.domain.time.SchoolEnvironment
import com.lzx21.schedule.domain.time.TimeSlot
import java.time.LocalTime

data class SlotSpan(val firstRow: Int, val endRow: Int)
data class SlotBoundary(val row: Int, val times: List<LocalTime>)

/** Display coordinates only: omitted breaks have no height and never change real course times. */
class CompactTimetableAxis(val slots: List<TimeSlot> = SchoolEnvironment.calendar.slots) {
    init {
        require(slots.isNotEmpty() && slots.all { it.start < it.end })
        require(slots.zipWithNext().all { (first, second) -> first.end <= second.start })
        val periods = slots.mapNotNull { it.period }
        require(periods.distinct().size == periods.size)
    }

    val rowCount: Int get() = slots.size
    val boundaries: List<SlotBoundary> = (0..rowCount).map { row ->
        SlotBoundary(row, listOfNotNull(slots.getOrNull(row - 1)?.end, slots.getOrNull(row)?.start).distinct())
    }

    fun span(rule: MeetingRule): SlotSpan {
        val first = slots.indexOfFirst { it.period == rule.firstPeriod }
        val last = slots.indexOfFirst { it.period == rule.lastPeriod }
        require(first >= 0 && last >= first)
        return SlotSpan(first, last + 1)
    }

    /** Interpolate within retained slots; hidden breaks collapse to their shared boundary. */
    fun position(minuteOfDay: Int): Float {
        slots.forEachIndexed { row, slot ->
            val start = slot.start.toSecondOfDay() / 60
            val end = slot.end.toSecondOfDay() / 60
            if (minuteOfDay <= start) return row.toFloat()
            if (minuteOfDay < end) return row + (minuteOfDay - start).toFloat() / (end - start)
        }
        return rowCount.toFloat()
    }
}
