package com.lzx21.schedule.domain.importer

import com.lzx21.schedule.domain.model.Course
import com.lzx21.schedule.domain.model.MeetingRule
import com.lzx21.schedule.domain.model.Semester
import com.lzx21.schedule.domain.time.BitAcademicCalendar

/** Parses explicit day/period/week text; never infers coordinates from table cell position. */
object BitCourseParser {
    private val title = Regex("^(本?[A-Za-z][A-Za-z0-9_-]*[0-9][A-Za-z0-9_-]*)\\s+(.+?)(?:\\[([^]\\n]+)])?$")
    private val schedule = Regex("^(.+?)[,，]\\s*(?:星期|周)([一二三四五六日天])\\s*[,，]\\s*第?(\\d+)节(?:\\s*[-—–至]\\s*第?(\\d+)节)?(?:\\s*[,，]\\s*(.*))?$")
    private val weekdays = mapOf('一' to 1, '二' to 2, '三' to 3, '四' to 4, '五' to 5, '六' to 6, '日' to 7, '天' to 7)
    private val axis = Regex("^[\\d\\s:：/\\-—–年月日节第上下午夜间早晚时分课次（）()]+$")

    fun parse(snapshot: TimetableSnapshot, semester: Semester = BitAcademicCalendar.semester): CourseImportPlan {
        val courses = linkedMapOf<String, Course>()
        val meetings = linkedMapOf<String, MeetingRule>()
        val unresolved = mutableListOf<UnparsedCourseText>()
        snapshot.rows.forEachIndexed { row, cells ->
            if (cells.count { cell -> cell.lineSequence().any { it.trim() in SnapshotValidator.weekdayLabels } } >= 5) return@forEachIndexed
            cells.forEachIndexed cellLoop@{ column, raw ->
                val text = raw.replace('\u00a0', ' ').replace('\u3000', ' ').trim()
                if (text.isEmpty() || isAxis(text)) return@cellLoop
                val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
                var index = 0
                while (index < lines.size) {
                    val heading = title.matchEntire(lines[index])
                    if (heading == null) {
                        val end = ((index + 1) until lines.size).firstOrNull { title.matches(lines[it]) } ?: lines.size
                        unresolved += UnparsedCourseText(lines.subList(index, end).joinToString("\n"), CourseParseIssue.UNKNOWN_FORMAT, row, column)
                        index = end
                        continue
                    }
                    val code = heading.groupValues[1].removePrefix("本")
                    val name = heading.groupValues[2].trim()
                    val classNumber = heading.groupValues[3].trim()
                    val courseId = importId(BitAcademicCalendar.SOURCE_ID, semester.id, code, classNumber)
                    courses[courseId] = Course(courseId, code, name, classNumber)
                    val begin = index++
                    var teacher = ""
                    if (index < lines.size && !title.matches(lines[index]) && !schedule.matches(lines[index])) {
                        teacher = lines[index++].removePrefix("教师：").removePrefix("教师:").trim()
                    }
                    var foundSchedule = false
                    while (index < lines.size && !title.matches(lines[index])) {
                        val line = lines[index++]
                        val match = schedule.matchEntire(line)
                        if (match == null) {
                            unresolved += UnparsedCourseText(lines.subList(begin, index).joinToString("\n"), CourseParseIssue.UNKNOWN_FORMAT, row, column)
                            continue
                        }
                        foundSchedule = true
                        val weeks = WeekPatternParser.parse(match.groupValues[1])
                        val first = match.groupValues[3].toIntOrNull() ?: 0
                        val end = match.groupValues[4]
                        val last = if (end.isEmpty()) first else end.toIntOrNull() ?: 0
                        val location = match.groupValues[5].trim()
                        val issue = when {
                            weeks !is WeekPatternResult.Accepted -> CourseParseIssue.INVALID_WEEKS
                            first !in 1..BitAcademicCalendar.periods.size || last !in first..BitAcademicCalendar.periods.size -> CourseParseIssue.INVALID_PERIODS
                            location.isEmpty() -> CourseParseIssue.MISSING_LOCATION
                            else -> null
                        }
                        if (issue != null) {
                            unresolved += UnparsedCourseText(lines.subList(begin, index).joinToString("\n"), issue, row, column)
                            continue
                        }
                        val days = (weeks as WeekPatternResult.Accepted).weeks
                        val weekday = weekdays.getValue(match.groupValues[2].single())
                        val id = importId(courseId, teacher, "$weekday", "$first", "$last", days.sorted().joinToString(","), location)
                        meetings[id] = MeetingRule(id, courseId, teacher, weekday, first, last, days, location)
                    }
                    if (!foundSchedule) unresolved += UnparsedCourseText(lines.subList(begin, index).joinToString("\n"), CourseParseIssue.UNKNOWN_FORMAT, row, column)
                }
            }
        }
        return CourseImportPlan(courses.values.toList(), meetings.values.toList(), unresolved.distinct(), snapshot, semester)
    }

    private fun isAxis(text: String): Boolean = text in setOf("节次", "时间", "上课时间", "课程表") ||
        text.lines().all { it.trim() in SnapshotValidator.weekdayLabels || axis.matches(it.trim()) }
}
