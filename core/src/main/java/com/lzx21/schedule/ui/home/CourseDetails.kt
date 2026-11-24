package com.lzx21.schedule.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lzx21.schedule.core.R
import com.lzx21.schedule.domain.importer.WeekPatternParser
import com.lzx21.schedule.domain.model.CourseOccurrence
import com.lzx21.schedule.domain.model.MeetingRule
import com.lzx21.schedule.domain.model.SavedTimetable
import com.lzx21.schedule.domain.time.SchoolEnvironment
import com.lzx21.schedule.domain.time.AcademicCalendar
import com.lzx21.schedule.ui.common.DisplayTime
import java.time.LocalDate
import java.time.format.DateTimeFormatter

object CourseDisplay {
    val weekdays = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
    private val time = DateTimeFormatter.ofPattern("HH:mm")
    fun time(rule: MeetingRule): String = "${SchoolEnvironment.calendar.periods[rule.firstPeriod - 1].start.format(time)}—${SchoolEnvironment.calendar.periods[rule.lastPeriod - 1].end.format(time)}"

    fun compactLocation(location: String, calendar: AcademicCalendar = SchoolEnvironment.calendar): String {
        val original = location.trim()
        val prefix = calendar.campusLocationPrefix
        if (prefix.isEmpty() || !original.startsWith(prefix)) return original
        return original.removePrefix(prefix).trimStart(' ', '，', ',', '：', ':', '-', '—').ifBlank { original }
    }
}

@Composable
fun CourseDetailDialog(item: CourseOccurrence, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(item.course.name) }, text = {
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${DisplayTime.date(item.start.toLocalDate(), includeYear = item.start.year != LocalDate.now(SchoolEnvironment.calendar.zone).year)} ${CourseDisplay.weekdays[item.rule.weekday - 1]}")
                Text(CourseDisplay.time(item.rule))
                Text(item.rule.location)
                Text(WeekPatternParser.format(item.rule.weeks))
                if (item.rule.teacher.isNotBlank()) Text(stringResource(R.string.course_teacher, item.rule.teacher))
                Text(stringResource(R.string.course_code, item.course.code, item.course.classNumber))
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_done)) } })
}

@Composable
fun SavedReviewNotes(saved: SavedTimetable, onDismiss: () -> Unit) {
    val unarranged = saved.courses.filter { course -> saved.meetings.none { it.courseId == course.id } }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.saved_notes_title)) }, text = {
        SelectionContainer {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                unarranged.forEach { Text(it.name, style = MaterialTheme.typography.titleSmall) }
                saved.reviewNotes.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_done)) } })
}
