package com.lzx21.schedule.tju

import com.lzx21.schedule.domain.importer.CourseImportPlan
import com.lzx21.schedule.domain.importer.SnapshotValidation
import com.lzx21.schedule.domain.importer.SnapshotValidator
import com.lzx21.schedule.domain.importer.WeekPatternParser
import com.lzx21.schedule.domain.importer.importId
import com.lzx21.schedule.domain.model.AppSettings
import com.lzx21.schedule.domain.model.Course
import com.lzx21.schedule.domain.model.MeetingRule
import com.lzx21.schedule.domain.time.TjuAcademicCalendar

/**
 * Reads the EAMS data declarations as text without running their JavaScript.
 * Android compiles these patterns with ICU, which rejects a bare `}` or `]` that the JVM accepts,
 * so literal brackets and braces are always escaped (checked by TjuRegexPortabilityTest).
 */
internal object TjuCourseParser {
    private val semesterEntry = Regex("""\bid\s*:\s*(\d+)\s*,\s*schoolYear\s*:\s*["'](\d{4})-(\d{4})["']\s*,\s*name\s*:\s*["']([12])["']""")
    private val tableForm = Regex("""\bfunction\s+searchTable\s*\([^)]*\)\s*\{([\s\S]*?)\bbg\.form\.submit\s*\(""")
    private val studentBranch = Regex(
        """\bif\s*\(\s*(?:jQuery|\x24)\s*\(\s*["']#courseTableType["']\s*\)\s*\.\s*val\s*\(\s*\)\s*={2,3}\s*["']std["']\s*\)\s*\{([^{}]*)\}"""
    )
    private val idInput = Regex(
        """\bbg\.form\.addInput\s*\(\s*[\w.]+\s*,\s*["']ids["']\s*,\s*["'](\d+(?:\s*,\s*\d+)*)["']\s*\)"""
    )
    private val script = Regex("""<script\b[^>]*>([\s\S]*?)</script\s*>""", RegexOption.IGNORE_CASE)
    private val activity = Regex("""\bactivity\s*=\s*new\s+TaskActivity\s*\(""")
    private val constructor = Regex("""\bnew\s+TaskActivity\s*\(""")
    private val declaredUnitCount = Regex("""\bunitCount\s*=\s*(\d+)\s*;""")
    private val indexAssignment = Regex("""\bindex\s*=\s*(\d+)\s*\*\s*unitCount\s*\+\s*(\d+)\s*;""")
    private val indexStart = Regex("""\bindex\s*=""")
    private val fillTable = Regex("""\bfillTable\s*\(""")
    private val quoted = """(?:"(?:[^"\\\r\n]|\\.)*+"|'(?:[^'\\\r\n]|\\.)*+')"""
    private val expression = """(?:[\w.]+\.join\(\s*$quoted\s*\)|$quoted)"""
    private val activityFields = Regex(
        """\s*$expression\s*,\s*($expression)\s*,\s*($quoted)\s*,\s*($quoted)\s*,\s*(?:$quoted|\d+|null)\s*,\s*($quoted)\s*,\s*($quoted)\s*(?=[,)])"""
    )
    private val teacherArray = Regex("""\bvar\s+actTeachers\s*=\s*\[([\s\S]*?)\]\s*;""")
    private val teacherName = Regex("""\bname\s*:\s*($quoted)""")
    private val escape = Regex("""\\(u[0-9a-fA-F]{4}|x[0-9a-fA-F]{2}|[\\'"nrt])""")
    private val courseRef = Regex("""(\d+)\(([^()]{1,100})\)""")

    fun semesterId(body: String, settings: AppSettings): String = semesterEntry.findAll(body).mapNotNull {
        val (id, year, next, term) = it.destructured
        id.takeIf { year.toInt() == settings.academicYear && next.toInt() == settings.academicYear + 1 && term.toInt() == settings.term }
    }.distinct().toList().singleOrNull() ?: throw TjuFailure(TjuProblem.SEMESTER)

    fun studentId(body: String): String {
        val scripts = script.findAll(body).map { it.groupValues[1] }.toList().ifEmpty { listOf(body) }
        val forms = scripts.flatMap { code -> tableForm.findAll(code).map { it.groupValues[1] }.toList() }
        if (forms.size > 1) formatFailure(TjuFormatPart.STUDENT)
        val sources = forms.ifEmpty { scripts }
        val branches = sources.flatMap { text -> studentBranch.findAll(text).map { it.groupValues[1] }.toList() }
        if (branches.size > 1 || (branches.isEmpty() && sources.any { "#courseTableType" in it }))
            formatFailure(TjuFormatPart.STUDENT)
        return (branches.ifEmpty { sources }).flatMap { code ->
            idInput.findAll(code).map { it.groupValues[1].filterNot(Char::isWhitespace) }.toList()
        }.distinct().singleOrNull()?.takeIf { it.length <= 128 } ?: formatFailure(TjuFormatPart.STUDENT)
    }

    fun parse(body: String, settings: AppSettings): CourseImportPlan {
        val courses = linkedMapOf<String, Course>()
        val meetings = linkedMapOf<String, MeetingRule>()
        val blocks = script.findAll(body).map { it.groupValues[1] }.filter { constructor.containsMatchIn(it) }.toList()
        if (blocks.isEmpty()) formatFailure(TjuFormatPart.TABLE)
        for (code in blocks) {
            val declarations = activity.findAll(code).take(1_001).toList()
            if (declarations.size > 1_000) formatFailure(TjuFormatPart.LIMIT)
            if (declarations.isEmpty() || constructor.findAll(code).count() != declarations.size) formatFailure(TjuFormatPart.TABLE)
            if (declaredUnitCount.findAll(code).any { it.groupValues[1].toIntOrNull() != TjuAcademicCalendar.periods.size })
                formatFailure(TjuFormatPart.SLOTS)
            val end = fillTable.find(code, declarations.last().range.last + 1)?.range?.first ?: formatFailure(TjuFormatPart.TABLE)
            declarations.forEachIndexed { position, declaration ->
                val start = declaration.range.last + 1
                val stop = declarations.getOrNull(position + 1)?.range?.first ?: end
                val row = code.substring(start, stop)
                val fields = activityFields.find(row)?.takeIf { it.range.first == 0 } ?: formatFailure(TjuFormatPart.COURSE)
                val ref = literal(fields.groupValues[2]).trim()
                val name = literal(fields.groupValues[3]).trim()
                val room = literal(fields.groupValues[4]).trim().ifBlank { "地点待定" }
                if (ref.isBlank() || ref.length > 160 || name.isBlank() || name.length > 180 || room.length > 180)
                    formatFailure(TjuFormatPart.COURSE)
                val courseId = importId(settings.semester.id, ref)
                val known = courseRef.matchEntire(ref)
                val course = Course(courseId, known?.groupValues?.get(2) ?: ref, name, known?.groupValues?.get(1) ?: ref)
                if (courses.putIfAbsent(courseId, course)?.let { it != course } == true) formatFailure(TjuFormatPart.COURSE)
                val rawTeacher = fields.groupValues[1]
                val teacher = if (rawTeacher.startsWith('"') || rawTeacher.startsWith('\'')) literal(rawTeacher)
                    else {
                        val before = code.substring(declarations.getOrNull(position - 1)?.range?.last?.plus(1) ?: 0, declaration.range.first)
                        val teachers = teacherArray.findAll(before).lastOrNull()?.groupValues?.get(1).orEmpty()
                        teacherName.findAll(teachers).joinToString("、") { literal(it.groupValues[1]) }
                    }
                val mask = literal(fields.groupValues[5])
                if (mask.length !in 2..TjuAcademicCalendar.MAX_SUPPORTED_WEEK + 1 ||
                    mask.first() != '0' || mask.any { it != '0' && it != '1' }) formatFailure(TjuFormatPart.WEEKS)
                val weeks = mask.indices.filter { mask[it] == '1' }.toSet()
                if (weeks.isEmpty()) formatFailure(TjuFormatPart.WEEKS)
                val slots = row.substring(fields.range.last + 1)
                val indexes = indexAssignment.findAll(slots).toList()
                if (indexes.isEmpty() || indexStart.findAll(slots).count() != indexes.size) formatFailure(TjuFormatPart.SLOTS)
                val groups = indexes.map {
                    val day = it.groupValues[1].toIntOrNull() ?: formatFailure(TjuFormatPart.SLOTS)
                    val period = it.groupValues[2].toIntOrNull() ?: formatFailure(TjuFormatPart.SLOTS)
                    if (day !in 0..6 || period !in TjuAcademicCalendar.periods.indices) formatFailure(TjuFormatPart.SLOTS)
                    (day + 1) to (period + 1)
                }.groupBy({ it.first }, { it.second })
                for ((day, periods) in groups) {
                    val ordered = periods.distinct().sorted()
                    var first = ordered.first()
                    ordered.forEachIndexed { i, last ->
                        if (ordered.getOrNull(i + 1) != last + 1) {
                            val id = importId(courseId, day.toString(), first.toString(), last.toString(), weeks.joinToString(","), room, teacher)
                            meetings[id] = MeetingRule(id, courseId, teacher, day, first, last, weeks, room)
                            // A hole starts a separate meeting at the next observed period.
                            ordered.getOrNull(i + 1)?.let { first = it }
                        }
                    }
                }
            }
        }
        if (courses.isEmpty() || meetings.isEmpty()) formatFailure(TjuFormatPart.TABLE)
        if (courses.size > 300 || meetings.size > 1_000) formatFailure(TjuFormatPart.LIMIT)
        // Store a normalized timetable preview using the shared Room snapshot format.
        val byDay = (1..7).map { day -> meetings.values.filter { it.weekday == day }.map { rule ->
            val course = courses.getValue(rule.courseId)
            val periods = if (rule.firstPeriod == rule.lastPeriod) "第" + rule.firstPeriod + "节"
                else "第" + rule.firstPeriod + "–" + rule.lastPeriod + "节"
            listOf(course.name, rule.teacher, WeekPatternParser.format(rule.weeks), periods, rule.location)
                .filter { it.isNotBlank() }.joinToString("\n")
        } }
        val header = "一二三四五六日".map { "周$it" }
        val rows = listOf(header) + (0 until byDay.maxOf { it.size }).map { row -> byDay.map { it.getOrNull(row).orEmpty() } }
        val snapshot = (SnapshotValidator.validate(rows) as? SnapshotValidation.Accepted)?.snapshot ?: formatFailure(TjuFormatPart.LIMIT)
        return CourseImportPlan(courses.values.toList(), meetings.values.toList(), emptyList(), snapshot, settings.semester)
    }

    private fun literal(value: String) = escape.replace(value.substring(1, value.length - 1)) { match ->
        val token = match.groupValues[1]
        when {
            token.startsWith("u") && token.length == 5 -> token.substring(1).toInt(16).toChar().toString()
            token.startsWith("x") && token.length == 3 -> token.substring(1).toInt(16).toChar().toString()
            token == "n" -> "\n"
            token == "r" -> "\r"
            token == "t" -> "\t"
            else -> token
        }
    }
}
