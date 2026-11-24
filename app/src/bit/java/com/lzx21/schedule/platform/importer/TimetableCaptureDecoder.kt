package com.lzx21.schedule.platform.importer

import com.lzx21.schedule.domain.importer.SnapshotIssue
import com.lzx21.schedule.domain.importer.SnapshotValidation
import com.lzx21.schedule.domain.importer.SnapshotValidator
import com.lzx21.schedule.domain.importer.TimetableSnapshot
import com.lzx21.schedule.platform.web.JavascriptReplyDecoder
import org.json.JSONArray

sealed interface CaptureResult {
    data class Success(val snapshot: TimetableSnapshot, val semesterLabels: List<String>? = null) : CaptureResult
    data class Failure(val issue: CaptureIssue) : CaptureResult
}

enum class CaptureIssue {
    WRONG_PAGE,
    UNSUPPORTED_LAYOUT,
    MULTIPLE_TABLES,
    TOO_LARGE,
    EMPTY,
    INVALID_RESPONSE,
    NAVIGATION_CHANGED,
    TIMEOUT,
    WEB_ERROR,
    BLOCKED_LINK,
    SSL_ERROR,
}

object TimetableCaptureDecoder {
    const val MAX_CALLBACK_CHARS = 600_000

    fun decodeJavascriptResult(callback: String): CaptureResult {
        if (callback.length > MAX_CALLBACK_CHARS) return failure(CaptureIssue.TOO_LARGE)
        val response = JavascriptReplyDecoder.decodeObject(callback, MAX_CALLBACK_CHARS)
            ?: return failure(CaptureIssue.INVALID_RESPONSE)
        val status = response.opt("status")
        if (status !is String) return failure(CaptureIssue.INVALID_RESPONSE)
        return when (status) {
            "unsupported" -> failure(CaptureIssue.UNSUPPORTED_LAYOUT)
            "multiple" -> failure(CaptureIssue.MULTIPLE_TABLES)
            "too_large" -> failure(CaptureIssue.TOO_LARGE)
            "empty" -> failure(CaptureIssue.EMPTY)
            "ok" -> decodeRows(response.opt("rows"))
            else -> failure(CaptureIssue.INVALID_RESPONSE)
        }
    }

    private fun decodeRows(value: Any?): CaptureResult {
        if (value !is JSONArray) return failure(CaptureIssue.INVALID_RESPONSE)
        val rows = value
        if (rows.length() > SnapshotValidator.MAX_ROWS) return failure(CaptureIssue.TOO_LARGE)
        val decoded = ArrayList<List<String>>(rows.length())
        for (rowIndex in 0 until rows.length()) {
            val row = rows.opt(rowIndex)
            if (row !is JSONArray) return failure(CaptureIssue.INVALID_RESPONSE)
            if (row.length() > SnapshotValidator.MAX_COLUMNS) return failure(CaptureIssue.TOO_LARGE)
            val cells = ArrayList<String>(row.length())
            for (cellIndex in 0 until row.length()) {
                val cell = row.opt(cellIndex)
                if (cell !is String) return failure(CaptureIssue.INVALID_RESPONSE)
                if (cell.length > SnapshotValidator.MAX_CELL_CHARS) return failure(CaptureIssue.TOO_LARGE)
                cells.add(cell)
            }
            decoded.add(cells)
        }
        return when (val validation = SnapshotValidator.validate(decoded)) {
            is SnapshotValidation.Accepted -> CaptureResult.Success(validation.snapshot)
            is SnapshotValidation.Rejected -> failure(
                when (validation.issue) {
                    SnapshotIssue.EMPTY -> CaptureIssue.EMPTY
                    SnapshotIssue.TOO_LARGE -> CaptureIssue.TOO_LARGE
                    SnapshotIssue.NOT_TIMETABLE -> CaptureIssue.UNSUPPORTED_LAYOUT
                },
            )
        }
    }

    private fun failure(issue: CaptureIssue) = CaptureResult.Failure(issue)
}
