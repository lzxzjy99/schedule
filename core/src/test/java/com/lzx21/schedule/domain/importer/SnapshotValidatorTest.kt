package com.lzx21.schedule.domain.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotValidatorTest {
    private val header = listOf("", "周一", "周二", "周三", "周四", "周五")

    @Test
    fun `trims cells removes blank rows and preserves empty column positions`() {
        val snapshot = accepted(
            listOf(
                listOf(" ", "\n"),
                header.map { " $it " },
                listOf(" 1节 ", "  高等代数  ", "", " \t ", "教室\n教师", ""),
                emptyList(),
            ),
        )

        assertEquals(
            listOf(header, listOf("1节", "高等代数", "", "", "教室\n教师", "")),
            snapshot.rows,
        )
        assertEquals(8, snapshot.nonEmptyCellCount)
    }

    @Test
    fun `weekday header may use full names mixed names and separate date lines`() {
        val datesHeader = listOf(
            "节次", " 星期一 \n10-19", "周二\r\n10-20", "星期三", "周四", "星期五",
        )
        assertEquals(listOf(datesHeader.map { it.trim() }), accepted(listOf(datesHeader)).rows)
    }

    @Test
    fun `empty timetable with weekday header and periods is valid for preview`() {
        val rows = listOf(header, listOf("1节", "", "", "", "", ""))
        assertEquals(rows, accepted(rows).rows)
    }

    @Test
    fun `empty and whitespace only tables are rejected`() {
        rejected(SnapshotIssue.EMPTY, emptyList())
        rejected(SnapshotIssue.EMPTY, listOf(emptyList(), listOf(" ", "\n\t")))
    }

    @Test
    fun `course prose and substring weekday matches do not establish a header`() {
        rejected(
            SnapshotIssue.NOT_TIMETABLE,
            listOf(listOf("周一上课", "周二上课", "周三上课", "周四上课", "周五上课")),
        )
        rejected(
            SnapshotIssue.NOT_TIMETABLE,
            listOf(listOf("星期一 10-19", "星期二 10-20", "星期三", "星期四", "星期五")),
        )
    }

    @Test
    fun `all five weekdays must appear as separate labels in one row`() {
        rejected(SnapshotIssue.NOT_TIMETABLE, listOf(header.dropLast(1)))
        rejected(
            SnapshotIssue.NOT_TIMETABLE,
            listOf(listOf("周一", "周二"), listOf("周三", "周四", "周五")),
        )
        rejected(SnapshotIssue.NOT_TIMETABLE, listOf(listOf("周一\n周二\n周三\n周四\n周五")))
    }

    @Test
    fun `row limit counts blank rows before normalization`() {
        accepted(listOf(header) + List(SnapshotValidator.MAX_ROWS - 1) { emptyList() })
        rejected(
            SnapshotIssue.TOO_LARGE,
            listOf(header) + List(SnapshotValidator.MAX_ROWS) { emptyList() },
        )
    }

    @Test
    fun `column limit counts empty cells before normalization`() {
        accepted(listOf(header + List(SnapshotValidator.MAX_COLUMNS - header.size) { "" }))
        rejected(
            SnapshotIssue.TOO_LARGE,
            listOf(header, List(SnapshotValidator.MAX_COLUMNS + 1) { "" }),
        )
    }

    @Test
    fun `cell size limit is inclusive and excess text is rejected without truncation`() {
        val fullCell = "课".repeat(SnapshotValidator.MAX_CELL_CHARS)
        assertEquals(fullCell, accepted(listOf(header, listOf(fullCell))).rows[1][0])
        rejected(SnapshotIssue.TOO_LARGE, listOf(header, listOf("${fullCell}课")))
        rejected(
            SnapshotIssue.TOO_LARGE,
            listOf(header, listOf(" ".repeat(SnapshotValidator.MAX_CELL_CHARS + 1))),
        )
    }

    @Test
    fun `total text limit includes header and all nonempty cells`() {
        val headerChars = header.sumOf { it.length }
        val fullCells = List(23) { "课".repeat(SnapshotValidator.MAX_CELL_CHARS) }
        val remainder = SnapshotValidator.MAX_TEXT_CHARS - headerChars -
            fullCells.sumOf { it.length }
        val rows = listOf(header, fullCells + "课".repeat(remainder))

        assertEquals(
            SnapshotValidator.MAX_TEXT_CHARS,
            accepted(rows).rows.sumOf { row -> row.sumOf { it.length } },
        )
        rejected(SnapshotIssue.TOO_LARGE, listOf(header, fullCells + "课".repeat(remainder + 1)))
    }

    @Test
    fun `oversized input is rejected even when no timetable header exists`() {
        rejected(
            SnapshotIssue.TOO_LARGE,
            listOf(listOf("课".repeat(SnapshotValidator.MAX_CELL_CHARS + 1))),
        )
    }

    @Test
    fun `accepted snapshot is independent from later input list mutations`() {
        val inputRow = mutableListOf("1节", "高等代数", "", "", "", "")
        val input = mutableListOf(header, inputRow)
        val snapshot = accepted(input)

        inputRow[1] = "已修改"
        input.clear()

        assertEquals(2, snapshot.rows.size)
        assertEquals("高等代数", snapshot.rows[1][1])
    }

    private fun accepted(rows: List<List<String>>): TimetableSnapshot {
        val result = SnapshotValidator.validate(rows)
        assertTrue("Expected accepted snapshot, got $result", result is SnapshotValidation.Accepted)
        return (result as SnapshotValidation.Accepted).snapshot
    }

    private fun rejected(issue: SnapshotIssue, rows: List<List<String>>) {
        assertEquals(SnapshotValidation.Rejected(issue), SnapshotValidator.validate(rows))
    }
}
