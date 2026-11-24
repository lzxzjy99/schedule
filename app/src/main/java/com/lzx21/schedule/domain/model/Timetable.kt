package com.lzx21.schedule.domain.model

import java.time.LocalDate
import java.time.LocalDateTime

data class Semester(val id: String, val name: String, val weekOneMonday: LocalDate)

data class Course(val id: String, val code: String, val name: String, val classNumber: String)

data class MeetingRule(
    val id: String,
    val courseId: String,
    val teacher: String,
    val weekday: Int,
    val firstPeriod: Int,
    val lastPeriod: Int,
    val weeks: Set<Int>,
    val location: String,
)

data class CourseOccurrence(val course: Course, val rule: MeetingRule, val start: LocalDateTime, val end: LocalDateTime)

data class SavedTimetable(
    val semester: Semester,
    val courses: List<Course>,
    val meetings: List<MeetingRule>,
    val revision: Long,
    val reviewNotes: List<String> = emptyList(),
) {
    val unresolvedCount: Int get() = reviewNotes.size
}
