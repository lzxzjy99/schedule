package com.lzx21.schedule.ui.events

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.model.EventRepeat
import com.lzx21.schedule.domain.model.Semester
import com.lzx21.schedule.domain.time.SchoolEnvironment
import com.lzx21.schedule.ui.common.DisplayTime
import com.lzx21.schedule.core.R
import java.time.LocalDateTime

internal fun eventTime(start: LocalDateTime, end: LocalDateTime) = DisplayTime.range(start, end)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EventEditorDialog(state: EventEditorState, onTitle: (String) -> Unit, onLocation: (String) -> Unit,
    onDuration: (Int, Int) -> Unit, onSave: (Boolean) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit,
    presets: List<String> = emptyList(), onStart: (LocalDateTime) -> Unit = {}, semester: Semester = SchoolEnvironment.calendar.semester,
    dialogTitle: String? = null, saveLabel: String? = null, allowDelete: Boolean = true, note: String? = null,
    compact: Boolean = false, onRepeat: ((EventRepeat) -> Unit)? = null) {
    val event = state.event
    var confirmDelete by remember(event.id) { mutableStateOf(false) }
    var editStart by remember(event.id) { mutableStateOf(false) }
    var customDuration by remember(event.id) { mutableStateOf(false) }
    var editRepeat by remember(event.id) { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 20.dp),
        title = { Text(dialogTitle ?: when {
            event.revision > 0 && event.repeat.active -> "编辑重复日程"
            else -> stringResource(if (event.revision == 0L) R.string.event_new else R.string.event_edit)
        }) }, text = {
        Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            if (compact) {
                FilledTonalButton(onClick = { editStart = true }, enabled = !state.busy,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    modifier = Modifier.fillMaxWidth().testTag("event-start")) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(if (event.repeat.active) "首次开始时间" else "开始时间", style = MaterialTheme.typography.labelLarge)
                            Text(if (state.startConfirmed) DisplayTime.start(event.start, event.end) else "请选择日期和时刻",
                                style = MaterialTheme.typography.titleMedium)
                        }
                        Text(if (state.startConfirmed) "修改 ›" else "选择 ›")
                    }
                }
                if (state.startConfirmed) Text("结束  " + DisplayTime.end(event.start, event.end),
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("event-end"))
            }
            if (event.revision > 0 && (state.openedOccurrence != null || event.repeat.active)) {
                Text("这次修改会应用到整个系列。", style = MaterialTheme.typography.bodySmall)
            }
            if (!compact) {
                TextButton(onClick = { editStart = true }, enabled = !state.busy, modifier = Modifier.testTag("event-start")) {
                    Text(if (!state.startConfirmed) "补充开始时间 · 待补充" else stringResource(R.string.event_start, DisplayTime.start(event.start, event.end)))
                }
                if (state.startConfirmed) Text(stringResource(R.string.event_end, DisplayTime.end(event.start, event.end)), modifier = Modifier.testTag("event-end"))
            }
            if (!compact && event.revision == 0L && presets.isNotEmpty()) {
                Text(stringResource(R.string.event_presets), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    presets.forEach { preset -> AssistChip(onClick = { onTitle(preset) }, enabled = !state.busy, label = { Text(preset) }) }
                }
            }
            OutlinedTextField(value = event.title, onValueChange = onTitle, label = { Text(stringResource(R.string.event_title)) },
                isError = state.error == EventEditorError.TITLE_REQUIRED,
                supportingText = { if (state.error == EventEditorError.TITLE_REQUIRED) Text(stringResource(R.string.event_title_required)) },
                singleLine = true, enabled = !state.busy, modifier = Modifier.fillMaxWidth().testTag("event-title"))
            if (compact) {
                if (event.revision == 0L && presets.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        presets.forEach { preset ->
                            AssistChip(onClick = { onTitle(preset) }, enabled = !state.busy, label = { Text(preset) })
                        }
                    }
                }
                Text("时长", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val durations = listOf(15, 30, 45, 60)
                    durations.forEach { minutes ->
                        FilterChip(event.durationMinutes == minutes, onClick = { onDuration(minutes / 60, minutes % 60); customDuration = false },
                            label = { Text("$minutes 分") }, enabled = !state.busy)
                    }
                    FilterChip(customDuration || event.durationMinutes !in durations, onClick = { customDuration = !customDuration },
                        label = { Text(if (event.durationMinutes in durations) "自定" else "自定 · ${event.durationMinutes} 分") },
                        enabled = !state.busy)
                }
                if (customDuration) DurationWheel(event.durationMinutes, !state.busy, onDuration)
            }
            OutlinedTextField(value = event.location, onValueChange = onLocation, label = { Text(stringResource(R.string.event_location)) },
                singleLine = true, enabled = !state.busy, modifier = Modifier.fillMaxWidth())
            if (onRepeat != null) OutlinedButton(onClick = { editRepeat = true }, enabled = !state.busy,
                modifier = Modifier.fillMaxWidth().testTag("event-repeat")) {
                Text(if (event.repeat.active) "重复 · ${event.repeat.frequency.label} · 共 ${event.repeat.count} 次" else "重复 · 不重复")
            }
            if (!compact) {
                Text(stringResource(R.string.event_duration), style = MaterialTheme.typography.titleSmall)
                DurationWheel(event.durationMinutes, !state.busy, onDuration)
            }
            if (event.durationMinutes == 0) Text(stringResource(R.string.event_duration_minimum), color = MaterialTheme.colorScheme.error)
            if (state.conflicts.isNotEmpty()) {
                Text(stringResource(R.string.event_overlap), color = MaterialTheme.colorScheme.error)
                state.conflicts.forEach { Text("${it.title}\n${eventTime(it.start, it.end)}", style = MaterialTheme.typography.bodySmall) }
                Text(stringResource(R.string.event_overlap_help), style = MaterialTheme.typography.bodySmall)
            }
            state.error?.takeUnless { it == EventEditorError.TITLE_REQUIRED || (it == EventEditorError.DURATION_INVALID && event.durationMinutes == 0) }?.let {
                Text(stringResource(when (it) {
                    EventEditorError.START_REQUIRED -> R.string.event_start_required
                    EventEditorError.TITLE_REQUIRED -> R.string.event_title_required
                    EventEditorError.DURATION_INVALID -> R.string.event_duration_invalid
                    EventEditorError.REPEAT_INVALID -> R.string.event_repeat_invalid
                    EventEditorError.INVALID -> R.string.event_invalid
                    EventEditorError.STALE -> R.string.event_stale
                    EventEditorError.SAVE_FAILED -> R.string.event_save_failed
                    EventEditorError.DELETE_FAILED -> R.string.event_delete_failed
                }), color = MaterialTheme.colorScheme.error)
            }
            if (allowDelete && event.revision > 0) TextButton(onClick = { confirmDelete = true }, enabled = !state.busy) {
                Text(if (state.openedOccurrence != null || event.repeat.active) "删除整个系列" else stringResource(R.string.event_delete),
                    color = MaterialTheme.colorScheme.error)
            }
        }
    }, confirmButton = {
        TextButton(onClick = { onSave(state.conflicts.isNotEmpty()) },
            enabled = !state.busy && event.title.isNotBlank() && event.durationMinutes > 0) {
            Text(if (!state.busy && state.conflicts.isEmpty() && saveLabel != null) saveLabel else stringResource(if (state.busy) R.string.action_saving else if (state.conflicts.isNotEmpty()) R.string.event_save_anyway else R.string.action_save))
        }
    }, dismissButton = { TextButton(onClick = onDismiss, enabled = !state.busy) { Text(stringResource(R.string.action_cancel)) } })
    if (editStart) EventStartDialog(event.start,
        semester.weekOneMonday..semester.weekOneMonday.plusWeeks(SchoolEnvironment.calendar.MAX_SUPPORTED_WEEK.toLong()).minusDays(1),
        enabled = !state.busy, onConfirm = { onStart(it); editStart = false }, onDismiss = { editStart = false })
    if (editRepeat && onRepeat != null) EventRepeatDialog(event.repeat,
        onConfirm = { onRepeat(it); editRepeat = false }, onDismiss = { editRepeat = false })
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false }, title = { Text(stringResource(R.string.event_delete_title)) },
        text = { Text(if (state.openedOccurrence != null || event.repeat.active) "将删除「${event.title}」整个系列及对应提醒。"
            else stringResource(R.string.event_delete_body, event.title)) }, confirmButton = {
            TextButton(onClick = { confirmDelete = false; onDelete() }) { Text(stringResource(R.string.action_delete)) }
        }, dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } })
}

@Composable
fun EventListDialog(events: List<PersonalEvent>, onSelect: (PersonalEvent) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.event_list_title)) }, text = {
        Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (events.isEmpty()) Text(stringResource(R.string.event_list_empty))
            else {
                Text(stringResource(R.string.event_list_help), style = MaterialTheme.typography.bodySmall)
                events.forEach { event ->
                    TextButton(onClick = { onSelect(event) }, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth()) {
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
