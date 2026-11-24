package com.lzx21.schedule.platform.bit

import com.lzx21.schedule.domain.importer.CourseImportPlan
import com.lzx21.schedule.domain.importer.SnapshotValidation
import com.lzx21.schedule.domain.importer.SnapshotValidator
import com.lzx21.schedule.domain.importer.WeekPatternParser
import com.lzx21.schedule.domain.importer.importId
import com.lzx21.schedule.domain.model.Course
import com.lzx21.schedule.domain.model.MeetingRule
import com.lzx21.schedule.domain.model.Semester
import com.lzx21.schedule.domain.time.BitAcademicCalendar
import org.json.JSONObject

internal data class BitParsedSchedule(
    val plan: CourseImportPlan,
    val semesterLabels: List<String>,
)

/** Parses BIT EMAP `wdkbby/modules/xskcb/cxxszhxqkb.do` JSON directly into a validated CourseImportPlan. */
internal object BitJsonCourseParser {
    private val weekdayHeaders = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

    fun parse(body: String, semester: Semester, requestedTerm: String): BitParsedSchedule {
        val root = runCatching { JSONObject(body) }.getOrNull()
            ?: throw BitSyncException(BitAuthFailure.PROTOCOL, "教学中心返回了非 JSON 课表响应")
        val rows = root.optJSONObject("datas")
            ?.optJSONObject("cxxszhxqkb")
            ?.optJSONArray("rows")
            ?: throw BitSyncException(BitAuthFailure.PROTOCOL, "教学中心未返回预期的课表数据（cxxszhxqkb）")

        val courses = linkedMapOf<String, Course>()
        val meetings = linkedMapOf<String, MeetingRule>()
        val labels = linkedSetOf<String>()
        val maxPeriod = BitAcademicCalendar.periods.size
        val maxWeek = BitAcademicCalendar.MAX_SUPPORTED_WEEK

        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index)
                ?: throw BitSyncException(BitAuthFailure.PROTOCOL, "教学中心课表条目格式异常")

            val rowTerm = row.cleanString("XNXQDM")
            if (rowTerm.isNotEmpty()) labels += rowTerm

            val code = row.cleanString("KCH")
            val name = row.cleanString("KCM").ifEmpty { code }
            if (name.isEmpty()) {
                throw BitSyncException(BitAuthFailure.PROTOCOL, "教学中心课程缺少名称与编号")
            }
            val effectiveCode = code.ifEmpty { name }
            val classNumber = row.cleanString("KXH")
                .ifEmpty { row.cleanString("JXBMC") }
                .ifEmpty { row.cleanString("JXBID") }
                .take(32)
            val teacher = row.cleanString("SKJS")
            val location = row.cleanString("JASMC").ifEmpty { "地点待定" }
            val weekMask = row.cleanString("SKZC")
            val weekday = row.optIntFlexible("SKXQ")
            val firstPeriod = row.optIntFlexible("KSJC")
            val lastPeriod = row.optIntFlexible("JSJC")

            if (weekMask.any { it != '0' && it != '1' }) {
                throw BitSyncException(BitAuthFailure.PROTOCOL, "教学中心课程周次位图格式无效")
            }

            val courseId = importId(BitAcademicCalendar.SOURCE_ID, semester.id, effectiveCode, classNumber)
            courses.putIfAbsent(courseId, Course(courseId, effectiveCode, name, classNumber))

            val unscheduled = '1' !in weekMask && weekday == 0 && firstPeriod == 0 && lastPeriod == 0
            if (unscheduled) continue

            val weeks = buildSet {
                weekMask.forEachIndexed { pos, ch ->
                    if (ch == '1') {
                        val weekNumber = pos + 1
                        if (weekNumber > maxWeek) {
                            throw BitSyncException(BitAuthFailure.PROTOCOL, "教学中心课程周次超出支持范围")
                        }
                        add(weekNumber)
                    }
                }
            }
            if (weeks.isEmpty() || weekday !in 1..7 || firstPeriod !in 1..maxPeriod || lastPeriod !in firstPeriod..maxPeriod) {
                throw BitSyncException(BitAuthFailure.PROTOCOL, "教学中心课程节次或星期数据不完整")
            }

            val meetingId = importId(
                courseId,
                teacher,
                "$weekday",
                "$firstPeriod",
                "$lastPeriod",
                weeks.sorted().joinToString(","),
                location,
            )
            meetings[meetingId] = MeetingRule(
                id = meetingId,
                courseId = courseId,
                teacher = teacher,
                weekday = weekday,
                firstPeriod = firstPeriod,
                lastPeriod = lastPeriod,
                weeks = weeks,
                location = location,
            )
        }

        val byDay = (1..7).map { day ->
            meetings.values.filter { it.weekday == day }.map { rule ->
                val course = courses.getValue(rule.courseId)
                val periods = if (rule.firstPeriod == rule.lastPeriod) {
                    "第${rule.firstPeriod}节"
                } else {
                    "第${rule.firstPeriod}-${rule.lastPeriod}节"
                }
                listOf(
                    course.name,
                    rule.teacher,
                    WeekPatternParser.format(rule.weeks),
                    periods,
                    rule.location,
                ).filter { it.isNotBlank() }.joinToString("\n")
            }
        }
        val rowCount = maxOf(1, byDay.maxOf { it.size })
        val snapshotRows = listOf(weekdayHeaders) + (0 until rowCount).map { rowIndex ->
            byDay.map { it.getOrNull(rowIndex).orEmpty() }
        }
        val snapshot = (SnapshotValidator.validate(snapshotRows) as? SnapshotValidation.Accepted)?.snapshot
            ?: throw BitSyncException(BitAuthFailure.PROTOCOL, "教学中心课表规模超出本地限制")

        val resolvedLabels = if (labels.isNotEmpty()) labels.toList() else listOf(requestedTerm)
        return BitParsedSchedule(
            plan = CourseImportPlan(
                courses = courses.values.toList(),
                meetings = meetings.values.toList(),
                unresolved = emptyList(),
                snapshot = snapshot,
                semester = semester,
            ),
            semesterLabels = resolvedLabels,
        )
    }

    private fun JSONObject.cleanString(key: String): String {
        if (isNull(key)) return ""
        return optString(key, "").trim()
    }

    private fun JSONObject.optIntFlexible(key: String): Int {
        if (isNull(key)) return 0
        val raw = opt(key) ?: return 0
        return when (raw) {
            is Number -> raw.toInt()
            is String -> raw.trim().toIntOrNull() ?: 0
            else -> 0
        }
    }
}
