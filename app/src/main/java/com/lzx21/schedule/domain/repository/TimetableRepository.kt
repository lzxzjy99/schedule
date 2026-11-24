package com.lzx21.schedule.domain.repository

import com.lzx21.schedule.domain.importer.CourseImportPlan
import com.lzx21.schedule.domain.model.SavedTimetable
import kotlinx.coroutines.flow.Flow

sealed interface TimetableRead {
    data object Loading : TimetableRead
    data object Unavailable : TimetableRead
    data class Ready(val value: SavedTimetable?) : TimetableRead
}

enum class ImportSaveResult { SAVED, STALE, INVALID, REVIEW_REQUIRED, FAILED }

interface TimetableRepository {
    val state: Flow<TimetableRead>
    suspend fun replaceSchoolImport(plan: CourseImportPlan, expectedRevision: Long?, reviewedWarnings: Boolean): ImportSaveResult
}
