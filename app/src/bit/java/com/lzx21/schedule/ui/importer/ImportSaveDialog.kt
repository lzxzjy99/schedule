package com.lzx21.schedule.ui.importer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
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
import com.lzx21.schedule.domain.repository.ImportSaveResult
import com.lzx21.schedule.ui.home.CourseDisplay

@Composable
fun ImportSaveDialog(confirmation: ImportConfirmation, saving: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val newIds = confirmation.plan.meetings.map { it.id }.toSet()
    val removed = confirmation.previous?.meetings.orEmpty().filter { it.id !in newIds }
    val previousCourses = confirmation.previous?.courses.orEmpty().associateBy { it.id }
    AlertDialog(onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(stringResource(R.string.course_save_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.course_save_summary, confirmation.plan.courses.size, confirmation.plan.meetings.size))
                Text(stringResource(R.string.course_save_replace), style = MaterialTheme.typography.bodySmall)
                if (removed.isNotEmpty()) {
                    Text(stringResource(R.string.course_save_removed, removed.size), color = MaterialTheme.colorScheme.error)
                    removed.forEach { rule ->
                        Text("${previousCourses[rule.courseId]?.name.orEmpty()}\n${CourseDisplay.weekdays[rule.weekday - 1]} ${CourseDisplay.time(rule)} · ${WeekPatternParser.format(rule.weeks)}",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onConfirm, enabled = !saving) {
            Text(stringResource(if (saving) R.string.course_saving else R.string.course_save_confirm))
        } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text(stringResource(R.string.course_save_cancel)) } })
}

@Composable
fun ImportSaveMessage(result: ImportSaveResult) {
    val resource = when (result) {
        ImportSaveResult.SAVED -> R.string.course_save_success
        ImportSaveResult.STALE -> R.string.course_save_stale
        ImportSaveResult.INVALID -> R.string.course_preview_nothing
        ImportSaveResult.REVIEW_REQUIRED -> R.string.course_preview_reviewed
        ImportSaveResult.FAILED -> R.string.course_save_failed
    }
    Text(stringResource(resource), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}
