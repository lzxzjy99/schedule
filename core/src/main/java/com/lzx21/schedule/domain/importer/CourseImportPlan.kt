package com.lzx21.schedule.domain.importer

import com.lzx21.schedule.domain.model.Course
import com.lzx21.schedule.domain.model.MeetingRule
import com.lzx21.schedule.domain.model.Semester
import com.lzx21.schedule.domain.time.SchoolEnvironment
import java.security.MessageDigest

enum class CourseParseIssue { UNKNOWN_FORMAT, INVALID_WEEKS, INVALID_PERIODS, MISSING_LOCATION }
data class UnparsedCourseText(val text: String, val issue: CourseParseIssue, val row: Int, val column: Int)
data class CourseImportPlan(
    val courses: List<Course>,
    val meetings: List<MeetingRule>,
    val unresolved: List<UnparsedCourseText>,
    val snapshot: TimetableSnapshot,
    val semester: Semester = SchoolEnvironment.calendar.semester,
    // Set only when the school's verified calendar changes the active term's starting date.
    val calendarBeforeSync: Semester? = null,
) {
    val conflicts: List<Pair<MeetingRule, MeetingRule>> by lazy {
        meetings.flatMapIndexed { index, first ->
            meetings.drop(index + 1).filter { second ->
                first.weekday == second.weekday && first.firstPeriod <= second.lastPeriod &&
                    second.firstPeriod <= first.lastPeriod && first.weeks.any { it in second.weeks }
            }.map { first to it }
        }
    }

    fun isValidForSave(): Boolean {
        val ids = courses.map { it.id }.toSet()
        return courses.isNotEmpty() && meetings.isNotEmpty() && courses.size <= 300 && meetings.size <= 1_000 &&
            ids.size == courses.size && meetings.map { it.id }.toSet().size == meetings.size &&
            courses.all { it.id.isNotBlank() && it.code.isNotBlank() && it.name.isNotBlank() } &&
            meetings.all { it.courseId in ids && it.weekday in 1..7 && it.firstPeriod in 1..SchoolEnvironment.calendar.periods.size &&
                it.lastPeriod in it.firstPeriod..SchoolEnvironment.calendar.periods.size && it.weeks.isNotEmpty() &&
                it.weeks.all { week -> week in 1..SchoolEnvironment.calendar.MAX_SUPPORTED_WEEK } && it.location.isNotBlank() }
    }
}

fun importId(vararg fields: String): String {
    // Length-delimited fields avoid collisions caused by separators inside course text.
    val encoded = fields.joinToString("") { "${it.length}:$it" }.toByteArray(Charsets.UTF_8)
    return MessageDigest.getInstance("SHA-256").digest(encoded).joinToString("") { "%02x".format(it) }
}
