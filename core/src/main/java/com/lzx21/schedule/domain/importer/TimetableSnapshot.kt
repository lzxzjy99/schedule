package com.lzx21.schedule.domain.importer

/** Visible table text only; acceptance does not establish complete course import. */
data class TimetableSnapshot(val rows: List<List<String>>) {
    val nonEmptyCellCount: Int
        get() = rows.sumOf { row -> row.count { it.isNotBlank() } }
}

sealed interface SnapshotValidation {
    data class Accepted(val snapshot: TimetableSnapshot) : SnapshotValidation
    data class Rejected(val issue: SnapshotIssue) : SnapshotValidation
}

enum class SnapshotIssue {
    EMPTY,
    TOO_LARGE,
    NOT_TIMETABLE,
}

/** Bounds the preview without silently discarding table rows, columns, or text. */
object SnapshotValidator {
    const val MAX_ROWS = 120
    const val MAX_COLUMNS = 32
    const val MAX_CELL_CHARS = 2_000
    const val MAX_TEXT_CHARS = 48_000

    val weekdayLabels = mapOf(
        "星期一" to 1, "周一" to 1,
        "星期二" to 2, "周二" to 2,
        "星期三" to 3, "周三" to 3,
        "星期四" to 4, "周四" to 4,
        "星期五" to 5, "周五" to 5,
    )
    private val requiredWeekdays = weekdayLabels.values.toSet()

    fun validate(rows: List<List<String>>): SnapshotValidation {
        if (rows.size > MAX_ROWS) return rejected(SnapshotIssue.TOO_LARGE)

        var textChars = 0
        val normalized = ArrayList<List<String>>(rows.size)
        for (row in rows) {
            if (row.size > MAX_COLUMNS) return rejected(SnapshotIssue.TOO_LARGE)

            val normalizedRow = ArrayList<String>(row.size)
            for (cell in row) {
                if (cell.length > MAX_CELL_CHARS) return rejected(SnapshotIssue.TOO_LARGE)
                val text = cell.trim()
                textChars += text.length
                if (textChars > MAX_TEXT_CHARS) return rejected(SnapshotIssue.TOO_LARGE)
                normalizedRow.add(text)
            }
            if (normalizedRow.any { it.isNotEmpty() }) normalized.add(normalizedRow)
        }

        if (normalized.isEmpty()) return rejected(SnapshotIssue.EMPTY)
        if (normalized.none(::hasWeekdayHeader)) return rejected(SnapshotIssue.NOT_TIMETABLE)
        return SnapshotValidation.Accepted(TimetableSnapshot(normalized))
    }

    private fun hasWeekdayHeader(row: List<String>): Boolean {
        // A weekday may share a cell with a date, but must occupy its own line.
        // Require separate header cells in one row, rather than matching course prose.
        val weekdays = row.mapNotNull { cell ->
            cell.lineSequence().map { it.trim() }.firstNotNullOfOrNull(weekdayLabels::get)
        }.toSet()
        return weekdays.containsAll(requiredWeekdays)
    }

    private fun rejected(issue: SnapshotIssue) = SnapshotValidation.Rejected(issue)
}
