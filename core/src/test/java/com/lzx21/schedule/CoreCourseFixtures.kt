package com.lzx21.schedule

import com.lzx21.schedule.domain.importer.*
import com.lzx21.schedule.domain.model.*
import com.lzx21.schedule.domain.time.SchoolEnvironment

/** Small fixture grammar for repository/UI tests; the school parser is tested in :app. */
fun courseText(
    code: String = "MTH10013", name: String = "数学分析I（拔尖班）", teacher: String = "教师甲",
    schedule: String = "1-16周,星期一,第3节-第4节,良乡校区文萃楼F202", classNumber: String = "01",
) = "本$code\u00a0$name[$classNumber]\n$teacher\n$schedule"

fun courseSnapshot(vararg cells: String) = TimetableSnapshot(listOf(
    listOf("节次", "周一", "周二", "周三", "周四", "周五", "周六", "周日"), cells.toList(),
))

fun coursePlan(vararg cells: String) = fixtureCoursePlan(courseSnapshot(*cells))

fun fixtureCoursePlan(snapshot: TimetableSnapshot, semester: Semester = SchoolEnvironment.calendar.defaultSemester): CourseImportPlan {
    val courses = linkedMapOf<String, Course>()
    val meetings = linkedMapOf<String, MeetingRule>()
    val unresolved = mutableListOf<UnparsedCourseText>()
    val heading = Regex("^本(\\S+)\\s+(.+)\\[([^]]+)]$")
    val schedule = Regex("^(.+),星期([一二三四五六日]),第(\\d+)节(?:-第(\\d+)节)?,(.+)$")
    snapshot.rows.drop(1).forEachIndexed { row, cells -> cells.forEachIndexed { column, text ->
        if (text.isBlank() || text.all { it.isDigit() }) return@forEachIndexed
        val lines = text.replace('\u00a0', ' ').lines()
        val title = heading.matchEntire(lines.first())
        val time = lines.getOrNull(2)?.let(schedule::matchEntire)
        if (title == null || time == null) {
            unresolved += UnparsedCourseText(text, CourseParseIssue.UNKNOWN_FORMAT, row + 1, column)
        } else {
            val (code, name, number) = title.destructured
            val (weekText, day, first, last, location) = time.destructured
            val teacher = lines[1]
            val weeks = (WeekPatternParser.parse(weekText) as WeekPatternResult.Accepted).weeks
            val courseId = importId(SchoolEnvironment.calendar.SOURCE_ID, semester.id, code, number)
            courses[courseId] = Course(courseId, code, name, number)
            val weekday = "一二三四五六日".indexOf(day) + 1
            val end = last.ifEmpty { first }
            val id = importId(courseId, teacher, "$weekday", first, end, weeks.sorted().joinToString(","), location)
            meetings[id] = MeetingRule(id, courseId, teacher, weekday, first.toInt(), end.toInt(), weeks, location)
        }
    } }
    return CourseImportPlan(courses.values.toList(), meetings.values.toList(), unresolved, snapshot, semester)
}
