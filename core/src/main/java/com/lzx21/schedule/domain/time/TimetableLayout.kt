package com.lzx21.schedule.domain.time

import java.time.LocalDateTime

data class TimedItem<T>(val key: String, val start: LocalDateTime, val end: LocalDateTime, val value: T)
data class PlacedItem<T>(val item: TimedItem<T>, val lane: Int, val laneCount: Int)

/** Partition overlapping courses/events into lanes so that conflicting cards never hide each other. */
object TimetableLayout {
    fun <T> place(items: List<TimedItem<T>>): List<PlacedItem<T>> {
        val sorted = items.sortedWith(compareBy({ it.start }, { it.end }, { it.key }))
        val result = mutableListOf<PlacedItem<T>>()
        var index = 0
        while (index < sorted.size) {
            val group = mutableListOf(sorted[index++])
            var end = group.first().end
            while (index < sorted.size && sorted[index].start < end) {
                val next = sorted[index++]
                group += next
                if (next.end > end) end = next.end
            }
            val laneEnds = mutableListOf<LocalDateTime>()
            val lanes = group.map { item ->
                val free = laneEnds.indexOfFirst { it <= item.start }
                val lane = if (free < 0) laneEnds.size.also { laneEnds += item.end }
                    else free.also { laneEnds[it] = item.end }
                item to lane
            }
            result += lanes.map { (item, lane) -> PlacedItem(item, lane, laneEnds.size) }
        }
        return result
    }
}
