package com.lzx21.schedule.ui.events

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.lzx21.schedule.core.R
import com.lzx21.schedule.ui.common.DisplayTime
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@Composable
fun EventStartDialog(initial: LocalDateTime, dates: ClosedRange<LocalDate>, enabled: Boolean,
    onConfirm: (LocalDateTime) -> Unit, onDismiss: () -> Unit) {
    var draft by remember(initial) { mutableStateOf(initial) }
    val context = LocalContext.current
    // Keep an existing carry from the day before the visible calendar editable as well.
    val first = minOf(dates.start, initial.toLocalDate())
    val last = maxOf(dates.endInclusive, initial.toLocalDate())
    AlertDialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 20.dp),
        title = { Text(stringResource(R.string.event_start_title)) }, text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = {
                    DatePickerDialog(context, { _, year, month, day ->
                        val selected = LocalDate.of(year, month + 1, day)
                        if (selected in first..last) draft = selected.atTime(draft.toLocalTime())
                    }, draft.year, draft.monthValue - 1, draft.dayOfMonth).apply {
                        datePicker.maxDate = last.atStartOfDay(com.lzx21.schedule.domain.time.SchoolEnvironment.calendar.zone).toInstant().toEpochMilli()
                        datePicker.minDate = first.atStartOfDay(com.lzx21.schedule.domain.time.SchoolEnvironment.calendar.zone).toInstant().toEpochMilli()
                        datePicker.updateDate(draft.year, draft.monthValue - 1, draft.dayOfMonth)
                    }.show()
                }, enabled = enabled, modifier = Modifier.fillMaxWidth().testTag("event-start-date")) {
                    Text(DisplayTime.date(draft.toLocalDate(), includeYear = true))
                }
                StartTimeWheel(draft.toLocalTime(), enabled) { draft = draft.toLocalDate().atTime(it) }
                Text(stringResource(R.string.event_start_range, DisplayTime.date(first, includeYear = true), DisplayTime.date(last, includeYear = true)), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.event_start_help), style = MaterialTheme.typography.bodySmall)
            }
        }, confirmButton = { TextButton(onClick = { onConfirm(draft) }, enabled = enabled, modifier = Modifier.testTag("event-start-confirm")) { Text(stringResource(R.string.action_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.testTag("event-start-cancel")) { Text(stringResource(R.string.action_cancel)) } })
}
