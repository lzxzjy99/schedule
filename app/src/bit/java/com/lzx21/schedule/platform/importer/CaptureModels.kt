package com.lzx21.schedule.platform.importer

import com.lzx21.schedule.domain.importer.CourseImportPlan
import com.lzx21.schedule.domain.importer.TimetableSnapshot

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

sealed interface CaptureResult {
    data class Success(
        val snapshot: TimetableSnapshot,
        val semesterLabels: List<String>? = null,
        val prebuiltPlan: CourseImportPlan? = null,
    ) : CaptureResult

    data class Failure(val issue: CaptureIssue) : CaptureResult
}
