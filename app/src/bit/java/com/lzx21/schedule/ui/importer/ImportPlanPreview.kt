package com.lzx21.schedule.ui.importer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lzx21.schedule.core.R
import com.lzx21.schedule.domain.importer.CourseParseIssue
import com.lzx21.schedule.domain.importer.WeekPatternParser
import com.lzx21.schedule.ui.home.CourseDisplay

@Composable
fun ImportPlanPreview(state: BitImportUiState, onReviewWarnings: (Boolean) -> Unit) {
    val plan = state.plan
    var showRaw by remember(state.snapshot) { mutableStateOf(false) }
    Surface(modifier = Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(stringResource(R.string.course_preview_title), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.course_preview_scope), style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp))
            }
            if (plan == null) {
                item { CircularProgressIndicator() }
            } else {
                item {
                    Text(stringResource(R.string.course_preview_count, plan.courses.size, plan.meetings.size), style = MaterialTheme.typography.titleMedium)
                    plan.calendarBeforeSync?.let {
                        Text("教务系统第 1 周周一为 ${plan.semester.weekOneMonday}，保存后将校准周次。",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    if (!plan.isValidForSave()) Text(stringResource(R.string.course_preview_nothing), color = MaterialTheme.colorScheme.error)
                    if (!state.storageReady) Text(stringResource(R.string.course_preview_storage_wait), color = MaterialTheme.colorScheme.error)
                    if (state.semesterMismatch) Text(stringResource(R.string.course_preview_semester_mismatch), color = MaterialTheme.colorScheme.error)
                    if (state.semesterUnverified) Text(stringResource(R.string.course_preview_semester_unverified), color = MaterialTheme.colorScheme.error)
                }
                if (state.semesterUnverified || plan.unresolved.isNotEmpty() || plan.conflicts.isNotEmpty()) {
                    item {
                        Text(stringResource(R.string.course_preview_warnings, plan.unresolved.size, plan.conflicts.size), color = MaterialTheme.colorScheme.error)
                        Row {
                            Checkbox(checked = state.reviewedWarnings, onCheckedChange = onReviewWarnings)
                            Text(stringResource(R.string.course_preview_reviewed), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                items(plan.courses, key = { it.id }) { course ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(course.name, style = MaterialTheme.typography.titleMedium)
                            plan.meetings.filter { it.courseId == course.id }.forEach { rule ->
                                Column {
                                    Text("${CourseDisplay.weekdays[rule.weekday - 1]} · ${CourseDisplay.time(rule)}")
                                    Text(rule.location)
                                    Text(WeekPatternParser.format(rule.weeks), style = MaterialTheme.typography.bodySmall)
                                    if (rule.teacher.isNotBlank()) Text(stringResource(R.string.course_teacher, rule.teacher), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
                items(plan.unresolved) { unresolved ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            val reason = when (unresolved.issue) {
                                CourseParseIssue.UNKNOWN_FORMAT -> R.string.parse_issue_format
                                CourseParseIssue.INVALID_WEEKS -> R.string.parse_issue_weeks
                                CourseParseIssue.INVALID_PERIODS -> R.string.parse_issue_periods
                                CourseParseIssue.MISSING_LOCATION -> R.string.parse_issue_location
                            }
                            Text(stringResource(reason), color = MaterialTheme.colorScheme.error)
                            SelectionContainer { Text(unresolved.text, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
                items(plan.conflicts) { (first, second) ->
                    val courses = plan.courses.associateBy { it.id }
                    Text(stringResource(R.string.course_conflict_pair, courses[first.courseId]?.name.orEmpty(),
                        courses[second.courseId]?.name.orEmpty(), CourseDisplay.weekdays[first.weekday - 1],
                        WeekPatternParser.format(first.weeks.intersect(second.weeks))), color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            item {
                TextButton(onClick = { showRaw = !showRaw }) {
                    Text(stringResource(if (showRaw) R.string.course_hide_raw else R.string.course_show_raw))
                }
            }
            if (showRaw) items(state.snapshot?.rows.orEmpty()) { row ->
                SelectionContainer { Text(row.filter { it.isNotBlank() }.joinToString("\n\n"), style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}
