package com.lzx21.schedule.domain.model

import java.time.DayOfWeek
import java.time.LocalDate

data class AppSettings(
    val academicYear: Int = 2026,
    val term: Int = 1,
    val weekOneMonday: LocalDate = com.lzx21.schedule.domain.time.SchoolEnvironment.calendar.defaultWeekOneMonday,
    val eventPresets: List<String> = listOf("写作业", "开会", "自习", "运动"),
    val refreshMinutes: Int = 0,
    val revision: Long = 0,
    val remindersEnabled: Boolean = true,
    val reminderMinutes: Int = 30,
    val eventRemindersEnabled: Boolean = true,
    val eventReminderMinutes: Int = 10,
) {
    val semester: Semester get() = Semester("${com.lzx21.schedule.domain.time.SchoolEnvironment.calendar.schoolId}-$academicYear-${if (term == 1) "fall" else "spring"}",
        "$academicYear—${academicYear + 1} 学年${if (term == 1) "第一" else "第二"}学期", weekOneMonday)
    fun validationIssue(): SettingsIssue? = when {
        academicYear !in 2000..2100 -> SettingsIssue.YEAR
        term !in 1..2 -> SettingsIssue.TERM
        weekOneMonday.year !in academicYear..academicYear + 1 || weekOneMonday.dayOfWeek != DayOfWeek.MONDAY -> SettingsIssue.START
        eventPresets.size > 12 -> SettingsIssue.PRESET_COUNT
        eventPresets.any { it.isBlank() || it != it.trim() || it.length > 20 } -> SettingsIssue.PRESET_LENGTH
        eventPresets.distinct().size != eventPresets.size -> SettingsIssue.PRESET_DUPLICATE
        refreshMinutes != 0 && refreshMinutes !in 15..43200 -> SettingsIssue.INTERVAL
        reminderMinutes !in 1..1440 -> SettingsIssue.REMINDER
        eventReminderMinutes !in 0..1440 -> SettingsIssue.EVENT_REMINDER
        revision !in 0 until Long.MAX_VALUE -> SettingsIssue.REVISION
        else -> null
    }
    fun isValid() = validationIssue() == null
}

enum class SettingsIssue { YEAR, TERM, START, PRESET_COUNT, PRESET_LENGTH, PRESET_DUPLICATE, INTERVAL, REMINDER, EVENT_REMINDER, REVISION }

enum class RefreshOutcome { NEVER, RUNNING, UPDATED, UNCHANGED, LOGIN_REQUIRED, REVIEW_REQUIRED, FAILED }
data class RefreshStatus(val semesterId: String = "", val outcome: RefreshOutcome = RefreshOutcome.NEVER,
    val attemptedAt: Long? = null, val succeededAt: Long? = null)
