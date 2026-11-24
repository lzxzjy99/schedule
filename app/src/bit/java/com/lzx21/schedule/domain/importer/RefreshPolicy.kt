package com.lzx21.schedule.domain.importer

import com.lzx21.schedule.domain.model.SavedTimetable

enum class RefreshDecision { UNCHANGED, APPLY, REVIEW }
object RefreshPolicy {
    /** An entirely recognized school table can sync without a preview; unknown/empty data never replaces it. */
    fun decide(previous: SavedTimetable?, plan: CourseImportPlan): RefreshDecision {
        if (previous != null && previous.semester != plan.semester || !plan.isValidForSave() ||
            plan.unresolved.isNotEmpty() || plan.conflicts.isNotEmpty()) return RefreshDecision.REVIEW
        if (previous != null && (previous.courses.any { old -> plan.courses.none { it.id == old.id } } ||
            plan.meetings.size < previous.meetings.size)) return RefreshDecision.REVIEW
        return if (previous != null && previous.courses.toSet() == plan.courses.toSet() && previous.meetings.toSet() == plan.meetings.toSet() && previous.reviewNotes.isEmpty())
            RefreshDecision.UNCHANGED else RefreshDecision.APPLY
    }
}
