package com.lzx21.schedule.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lzx21.schedule.domain.time.SchoolEnvironment
import com.lzx21.schedule.domain.model.SettingsIssue
import com.lzx21.schedule.core.R
import com.lzx21.schedule.ui.common.DisplayTime
import com.lzx21.schedule.platform.reminder.ReminderMode
import com.lzx21.schedule.platform.reminder.ReminderStatus

@Composable
fun reminderMessage(status: ReminderStatus): String {
    val next = status.nextAt?.atZone(SchoolEnvironment.calendar.zone)?.toLocalDateTime()?.let { DisplayTime.dateTime(it, includeYear = true) }.orEmpty()
    return when (status.mode) {
        ReminderMode.LOADING -> stringResource(R.string.reminder_loading)
        ReminderMode.OFF -> stringResource(R.string.reminder_off)
        ReminderMode.BLOCKED -> stringResource(R.string.reminder_blocked)
        ReminderMode.NO_COURSES -> stringResource(R.string.reminder_no_courses)
        ReminderMode.NO_UPCOMING -> stringResource(R.string.reminder_no_upcoming)
        ReminderMode.SCHEDULED -> stringResource(R.string.reminder_next, next)
        ReminderMode.EXACT_REQUIRED -> stringResource(R.string.reminder_exact_required)
        ReminderMode.RINGING -> stringResource(R.string.ringing_active)
        ReminderMode.FAILED -> stringResource(R.string.reminder_failed)
    }
}

@Composable
fun ReminderSettings(draft: SettingsDraft, busy: Boolean, status: ReminderStatus,
    onChange: ((SettingsDraft) -> SettingsDraft) -> Unit, onNotifications: () -> Unit, onExact: () -> Unit,
    onTest: () -> Unit, onRetry: () -> Unit, modifier: Modifier = Modifier, issue: SettingsIssue? = null,
    onDelayedTest: () -> Unit = {}, onStop: () -> Unit = {}, onSound: () -> Unit = {}, onBattery: () -> Unit = {}, onApp: () -> Unit = {}) {
    Text(stringResource(R.string.reminder_title), style = MaterialTheme.typography.titleMedium)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(R.string.reminder_enabled))
        Switch(checked = draft.remindersEnabled, onCheckedChange = { value -> onChange { it.copy(remindersEnabled = value) } },
            enabled = !busy, modifier = Modifier.testTag("settings-reminders-enabled"))
    }
    OutlinedTextField(value = draft.reminderMinutes, onValueChange = { value -> onChange { it.copy(reminderMinutes = value.take(4)) } },
        label = { Text(stringResource(R.string.reminder_minutes)) }, isError = issue == SettingsIssue.REMINDER,
        supportingText = { Text(stringResource(if (issue == SettingsIssue.REMINDER) validationText(issue) else R.string.reminder_minutes_help)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
        enabled = !busy && draft.remindersEnabled, modifier = (if (issue == SettingsIssue.EVENT_REMINDER) Modifier else modifier).fillMaxWidth().testTag("settings-reminder-minutes"))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(R.string.event_reminder_enabled))
        Switch(checked = draft.eventRemindersEnabled, onCheckedChange = { value -> onChange { it.copy(eventRemindersEnabled = value) } },
            enabled = !busy, modifier = Modifier.testTag("settings-event-reminders-enabled"))
    }
    OutlinedTextField(value = draft.eventReminderMinutes, onValueChange = { value -> onChange { it.copy(eventReminderMinutes = value.take(4)) } },
        label = { Text(stringResource(R.string.event_reminder_minutes)) }, isError = issue == SettingsIssue.EVENT_REMINDER,
        supportingText = { Text(stringResource(if (issue == SettingsIssue.EVENT_REMINDER) validationText(issue) else R.string.event_reminder_help)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
        enabled = !busy && draft.eventRemindersEnabled, modifier = (if (issue == SettingsIssue.EVENT_REMINDER) modifier else Modifier).fillMaxWidth().testTag("settings-event-reminder-minutes"))
    Text(reminderMessage(status), modifier = Modifier.testTag("reminder-status"), style = MaterialTheme.typography.bodyMedium)
    if (status.mode !in setOf(ReminderMode.LOADING, ReminderMode.OFF)) {
        if (!status.access.notifications) OutlinedButton(onClick = onNotifications) { Text(stringResource(R.string.reminder_notifications)) }
        else if (!status.access.exact) OutlinedButton(onClick = onExact) { Text(stringResource(R.string.reminder_exact)) }
    }
    RingtoneSettings(enabled = !busy)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onTest, enabled = status.access.notifications && status.access.exact && !busy) { Text(stringResource(R.string.reminder_test)) }
        OutlinedButton(onClick = onDelayedTest, enabled = status.access.notifications && status.access.exact && !busy) { Text(stringResource(R.string.ringing_test_delayed)) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onStop) { Text(stringResource(R.string.ringing_stop)) }
        TextButton(onClick = onRetry, enabled = !busy) { Text(stringResource(R.string.reminder_retry)) }
    }
    if (status.access.alarmVolume == 0) Text(stringResource(R.string.ringing_volume_zero), color = MaterialTheme.colorScheme.error)
    TextButton(onClick = onSound) { Text(stringResource(R.string.ringing_sound_settings)) }
    Text(stringResource(if (status.access.backgroundRestricted) R.string.ringing_background_restricted else if (!status.access.batteryExempt)
        R.string.ringing_battery_help else R.string.ringing_battery_ok), style = MaterialTheme.typography.bodySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onBattery) { Text(stringResource(R.string.ringing_battery_settings)) }
        TextButton(onClick = onApp) { Text(stringResource(R.string.ringing_app_settings)) }
    }
    Text(stringResource(R.string.reminder_help),
        style = MaterialTheme.typography.bodySmall)
}
