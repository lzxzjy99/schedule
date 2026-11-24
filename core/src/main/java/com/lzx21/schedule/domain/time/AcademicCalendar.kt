package com.lzx21.schedule.domain.time

import com.lzx21.schedule.domain.model.CourseOccurrence
import com.lzx21.schedule.domain.model.SavedTimetable
import com.lzx21.schedule.domain.model.Semester
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

data class TimeSlot(val label: String, val start: LocalTime, val end: LocalTime, val period: Int? = null)

/** Week and occurrence rules shared by the school distributions. */
open class AcademicCalendar(val schoolId: String, val SOURCE_ID: String,
    val defaultWeekOneMonday: LocalDate, periodTimes: List<Pair<String, String>>,
    morning: List<Pair<String, String>>, evening: List<Pair<String, String>>,
    val campusLocationPrefix: String = "") {
    val MAX_SUPPORTED_WEEK = 60
    val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    val defaultSemester: Semester get() = Semester("$schoolId-2026-fall", "2026—2027 学年第一学期", defaultWeekOneMonday)
    val semester: Semester get() = defaultSemester
    val periods = periodTimes.mapIndexed { index, (start, end) ->
        TimeSlot("${index + 1}", LocalTime.parse(start), LocalTime.parse(end), index + 1)
    }
    val slots = morning.map { (start, end) -> TimeSlot("早间", LocalTime.parse(start), LocalTime.parse(end)) } +
        periods + evening.map { (start, end) -> TimeSlot("晚间", LocalTime.parse(start), LocalTime.parse(end)) }

    fun weekOf(date: LocalDate, semester: Semester = this.semester): Int =
        ChronoUnit.WEEKS.between(semester.weekOneMonday,
            date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))).toInt() + 1

    fun monday(week: Int, semester: Semester = this.semester): LocalDate = semester.weekOneMonday.plusWeeks(week.toLong() - 1)

    fun occurrences(timetable: SavedTimetable, week: Int): List<CourseOccurrence> {
        val courses = timetable.courses.associateBy { it.id }
        return timetable.meetings.filter { week in it.weeks }.mapNotNull { rule ->
            val course = courses[rule.courseId] ?: return@mapNotNull null
            val first = periods.getOrNull(rule.firstPeriod - 1) ?: return@mapNotNull null
            val last = periods.getOrNull(rule.lastPeriod - 1) ?: return@mapNotNull null
            val date = monday(week, timetable.semester).plusDays(rule.weekday.toLong() - 1)
            CourseOccurrence(course, rule, date.atTime(first.start), date.atTime(last.end))
        }.sortedWith(compareBy({ it.start }, { it.course.name }, { it.rule.id }))
    }
}
