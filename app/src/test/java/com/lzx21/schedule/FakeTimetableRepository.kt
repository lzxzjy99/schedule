package com.lzx21.schedule

import com.lzx21.schedule.domain.importer.CourseImportPlan
import com.lzx21.schedule.domain.repository.ImportSaveResult
import com.lzx21.schedule.domain.repository.TimetableRead
import com.lzx21.schedule.domain.repository.TimetableRepository
import kotlinx.coroutines.flow.MutableStateFlow

class FakeTimetableRepository : TimetableRepository {
    override val state = MutableStateFlow<TimetableRead>(TimetableRead.Ready(null))
    var result = ImportSaveResult.SAVED
    var saves = 0
    var revision: Long? = null
    var reviewed = false
    override suspend fun replaceSchoolImport(plan: CourseImportPlan, expectedRevision: Long?, reviewedWarnings: Boolean): ImportSaveResult {
        saves++
        revision = expectedRevision
        reviewed = reviewedWarnings
        return result
    }
}
