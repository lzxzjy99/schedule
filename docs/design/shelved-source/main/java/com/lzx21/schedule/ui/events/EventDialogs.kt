package com.lzx21.schedule.ui.events

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.AssistChip
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.model.Semester
import com.lzx21.schedule.domain.time.BitAcademicCalendar
import com.lzx21.schedule.ui.common.DisplayTime
import com.lzx21.schedule.R
import java.time.LocalDateTime

internal fun eventTime(start: LocalDateTime, end: LocalDateTime) = DisplayTime.range(start, end)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EventEditorDialog(state: EventEditorState, onTitle: (String) -> Unit, onLocation: (String) -> Unit,
    onDuration: (Int, Int) -> Unit, onSave: (Boolean) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit,
    presets: List<String> = emptyList(), onStart: (LocalDateTime) -> Unit = {}, semester: Semester = BitAcademicCalendar.semester) {
    val event = state.event
    var confirmDelete by remember(event.id) { mutableStateOf(false) }
    var editStart by remember(event.id) { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 20.dp),
        title = {
            Column {
                Text(stringResource(R.string.brand_moment_entry), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                Text(stringResource(if (event.revision == 0L) R.string.event_new else R.string.event_edit))
            }
        }, text = {
        Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { editStart = true }, enabled = !state.busy, modifier = Modifier.testTag("event-start")) {
                Text(stringResource(R.string.event_start, DisplayTime.start(event.start, event.end)))
            }
            Text(stringResource(R.string.event_end, DisplayTime.end(event.start, event.end)), modifier = Modifier.testTag("event-end"))
            if (event.revision == 0L && presets.isNotEmpty()) {
                Text(stringResource(R.string.event_presets), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    presets.forEach { preset -> AssistChip(onClick = { onTitle(preset) }, enabled = !state.busy, label = { Text(preset) },
                        colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            labelColor = MaterialTheme.colorScheme.onTertiaryContainer)) }
                }
            }
            OutlinedTextField(value = event.title, onValueChange = onTitle, label = { Text(stringResource(R.string.event_title)) },
                isError = state.error == EventEditorError.TITLE_REQUIRED,
                supportingText = { if (state.error == EventEditorError.TITLE_REQUIRED) Text(stringResource(R.string.event_title_required)) },
                singleLine = true, enabled = !state.busy, modifier = Modifier.fillMaxWidth().testTag("event-title"))
            OutlinedTextField(value = event.location, onValueChange = onLocation, label = { Text(stringResource(R.string.event_location)) },
                singleLine = true, enabled = !state.busy, modifier = Modifier.fillMaxWidth())
            Text(stringResource(R.string.event_duration), style = MaterialTheme.typography.titleSmall)
            DurationWheel(event.durationMinutes, !state.busy, onDuration)
            if (event.durationMinutes == 0) Text(stringResource(R.string.event_duration_minimum), color = MaterialTheme.colorScheme.error)
            if (state.conflicts.isNotEmpty()) {
                Text(stringResource(R.string.event_overlap), color = MaterialTheme.colorScheme.error)
                state.conflicts.forEach { Text("${it.title}\n${eventTime(it.start, it.end)}", style = MaterialTheme.typography.bodySmall) }
                Text(stringResource(R.string.event_overlap_help), style = MaterialTheme.typography.bodySmall)
            }
            state.error?.takeUnless { it == EventEditorError.TITLE_REQUIRED || (it == EventEditorError.DURATION_INVALID && event.durationMinutes == 0) }?.let {
                Text(stringResource(when (it) {
                    EventEditorError.TITLE_REQUIRED -> R.string.event_title_required
                    EventEditorError.DURATION_INVALID -> R.string.event_duration_invalid
                    EventEditorError.INVALID -> R.string.event_invalid
                    EventEditorError.STALE -> R.string.event_stale
                    EventEditorError.SAVE_FAILED -> R.string.event_save_failed
                    EventEditorError.DELETE_FAILED -> R.string.event_delete_failed
                }), color = MaterialTheme.colorScheme.error)
            }
            if (event.revision > 0) TextButton(onClick = { confirmDelete = true }, enabled = !state.busy) {
                Text(stringResource(R.string.event_delete), color = MaterialTheme.colorScheme.error)
            }
        }
    }, confirmButton = {
        Button(onClick = { onSave(state.conflicts.isNotEmpty()) },
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary, contentColor = MaterialTheme.colorScheme.onTertiary),
            enabled = !state.busy && event.title.isNotBlank() && event.durationMinutes > 0) {
            Text(stringResource(if (state.busy) R.string.action_saving else if (state.conflicts.isNotEmpty()) R.string.event_save_anyway else R.string.action_save))
        }
    }, dismissButton = { TextButton(onClick = onDismiss, enabled = !state.busy) { Text(stringResource(R.string.action_cancel)) } })
    if (editStart) EventStartDialog(event.start,
        semester.weekOneMonday..semester.weekOneMonday.plusWeeks(BitAcademicCalendar.MAX_SUPPORTED_WEEK.toLong()).minusDays(1),
        enabled = !state.busy, onConfirm = { onStart(it); editStart = false }, onDismiss = { editStart = false })
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false }, title = { Text(stringResource(R.string.event_delete_title)) },
        text = { Text(stringResource(R.string.event_delete_body, event.title)) }, confirmButton = {
            TextButton(onClick = { confirmDelete = false; onDelete() }) { Text(stringResource(R.string.action_delete)) }
        }, dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } })
}

@Composable
fun EventListDialog(events: List<PersonalEvent>, onSelect: (PersonalEvent) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = {
        Column {
            Text(stringResource(R.string.brand_moment_entry), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
            Text(stringResource(R.string.event_list_title))
        }
    }, text = {
        Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (events.isEmpty()) Text(stringResource(R.string.event_list_empty))
            else {
                Text(stringResource(R.string.event_list_help), style = MaterialTheme.typography.bodySmall)
                events.forEach { event ->
                    Surface(onClick = { onSelect(event) }, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = .55f)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Text(event.title, style = MaterialTheme.typography.titleSmall)
                            Text(eventTime(event.start, event.end), style = MaterialTheme.typography.bodySmall)
                            if (event.location.isNotBlank()) Text(event.location, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_done)) } })
}
