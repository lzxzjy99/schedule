package com.lzx21.schedule.ui.settings

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lzx21.schedule.domain.model.RefreshOutcome
import com.lzx21.schedule.domain.model.RefreshStatus
import com.lzx21.schedule.domain.model.SettingsIssue
import com.lzx21.schedule.core.R
import com.lzx21.schedule.ui.common.DisplayTime
import com.lzx21.schedule.domain.time.SchoolEnvironment
import com.lzx21.schedule.platform.reminder.ReminderStatus
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

@Composable
fun SettingsScreen(state: SettingsUiState, onChange: ((SettingsDraft) -> SettingsDraft) -> Unit,
    onSave: () -> Unit, onReload: () -> Unit, onCheck: () -> Unit, onSchool: () -> Unit, onClose: () -> Unit,
    reminderStatus: ReminderStatus = ReminderStatus(), onNotifications: () -> Unit = {}, onExact: () -> Unit = {},
    onTestReminder: () -> Unit = {}, onRetryReminders: () -> Unit = {}, onDelayedTest: () -> Unit = {},
    onStop: () -> Unit = {}, onSound: () -> Unit = {}, onBattery: () -> Unit = {}, onApp: () -> Unit = {},
    syncPercent: Int? = null, syncMessage: String? = null, onCancelSync: () -> Unit = {}, schoolActions: Boolean = true) {
    val context = LocalContext.current
    val targets = remember { List(5) { BringIntoViewRequester() } }
    val issue = state.validationIssue
    val presetIssue = issue in setOf(SettingsIssue.PRESET_COUNT, SettingsIssue.PRESET_LENGTH, SettingsIssue.PRESET_DUPLICATE)
    LaunchedEffect(issue) {
        val target = when (issue) {
            SettingsIssue.YEAR -> 0
            SettingsIssue.START, SettingsIssue.TERM -> 1
            SettingsIssue.PRESET_COUNT, SettingsIssue.PRESET_LENGTH, SettingsIssue.PRESET_DUPLICATE -> 2
            SettingsIssue.INTERVAL -> 3
            SettingsIssue.REMINDER, SettingsIssue.EVENT_REMINDER -> 4
            else -> null
        }
        target?.let { targets[it].bringIntoView() }
    }
    Scaffold(modifier = Modifier.statusBarsPadding().navigationBarsPadding().imePadding(), topBar = {
        Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onClose, enabled = !state.busy) { Text(stringResource(R.string.action_back)) }
            Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp))
            TextButton(onClick = onSave, enabled = !state.busy && state.draft != null) { Text(stringResource(if (state.busy) R.string.action_saving else R.string.action_save)) }
        }
        state.message?.let { SettingsFeedback(it, Modifier.padding(horizontal = 20.dp, vertical = 4.dp).testTag("settings-feedback")) }
        if (issue == SettingsIssue.REVISION) Text(stringResource(validationText(issue)), color = MaterialTheme.colorScheme.error)
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val draft = state.draft
            if (draft != null) {
                Text(stringResource(R.string.settings_semester), style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(value = draft.year, onValueChange = { value -> onChange { it.copy(year = value.take(4)) } },
                    label = { Text(stringResource(R.string.settings_year)) }, placeholder = { Text(stringResource(R.string.settings_year_example)) },
                    isError = issue == SettingsIssue.YEAR,
                    supportingText = { if (issue == SettingsIssue.YEAR) Text(stringResource(validationText(issue))) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    enabled = !state.busy, singleLine = true, modifier = Modifier.fillMaxWidth().bringIntoViewRequester(targets[0]).testTag("settings-year"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1 to R.string.settings_term_first, 2 to R.string.settings_term_second).forEach { (number, name) ->
                        FilterChip(selected = draft.term == number, onClick = { onChange { it.copy(term = number) } }, label = { Text(stringResource(name)) }, enabled = !state.busy)
                    }
                }
                if (issue == SettingsIssue.TERM) Text(stringResource(validationText(issue)), color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = {
                    DatePickerDialog(context, { _, year, month, day ->
                        val date = LocalDate.of(year, month + 1, day).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                        onChange { it.copy(monday = date) }
                    }, draft.monday.year, draft.monday.monthValue - 1, draft.monday.dayOfMonth).show()
                }, enabled = !state.busy, modifier = Modifier.fillMaxWidth().bringIntoViewRequester(targets[1]).testTag("settings-monday")) {
                    Text(stringResource(R.string.settings_start, DisplayTime.date(draft.monday, includeYear = true)))
                }
                Text(stringResource(if (issue == SettingsIssue.START) validationText(issue) else R.string.settings_start_help),
                    color = if (issue == SettingsIssue.START) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall)
                HorizontalDivider()
                ReminderSettings(draft, state.busy, reminderStatus, onChange, onNotifications, onExact, onTestReminder, onRetryReminders,
                    modifier = Modifier.bringIntoViewRequester(targets[4]), issue = issue,
                    onDelayedTest = onDelayedTest, onStop = onStop, onSound = onSound, onBattery = onBattery, onApp = onApp)
                HorizontalDivider()
                Text(stringResource(R.string.settings_presets), style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(value = draft.presets, onValueChange = { value -> onChange { it.copy(presets = value) } },
                    label = { Text(stringResource(R.string.settings_presets_label)) }, isError = presetIssue,
                    supportingText = { Text(stringResource(if (presetIssue) validationText(requireNotNull(issue)) else R.string.settings_presets_help)) },
                    minLines = 3, maxLines = 6, enabled = !state.busy, modifier = Modifier.fillMaxWidth().bringIntoViewRequester(targets[2]).testTag("settings-presets"))
                if (schoolActions) {
                    HorizontalDivider()
                    Text(stringResource(R.string.settings_refresh), style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(value = draft.interval, onValueChange = { value -> onChange { it.copy(interval = value.take(5)) } },
                        label = { Text(stringResource(R.string.settings_interval)) }, isError = issue == SettingsIssue.INTERVAL,
                        supportingText = { Text(stringResource(if (issue == SettingsIssue.INTERVAL) validationText(issue) else R.string.settings_interval_help)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true, enabled = !state.busy, modifier = Modifier.fillMaxWidth().bringIntoViewRequester(targets[3]).testTag("settings-interval"))
                    Text(stringResource(R.string.settings_refresh_help),
                        style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.settings_refresh_protection), style = MaterialTheme.typography.bodySmall)
                    val status = state.status.takeIf { it.semesterId == draft.value()?.semester?.id } ?: RefreshStatus()
                    if (syncMessage != null) com.lzx21.schedule.ui.common.SyncProgressPanel(syncMessage, onCancelSync, percent = syncPercent)
                    else Text(refreshMessage(status), style = MaterialTheme.typography.bodyMedium)
                    status.attemptedAt?.let { Text(stringResource(R.string.settings_checked_at,
                        DisplayTime.dateTime(Instant.ofEpochMilli(it).atZone(SchoolEnvironment.calendar.zone).toLocalDateTime(), includeYear = true)), style = MaterialTheme.typography.bodySmall) }
                    status.succeededAt?.let { Text(stringResource(R.string.settings_succeeded_at,
                        DisplayTime.dateTime(Instant.ofEpochMilli(it).atZone(SchoolEnvironment.calendar.zone).toLocalDateTime(), includeYear = true)), style = MaterialTheme.typography.bodySmall) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onCheck, enabled = !state.checking && !state.busy) { Text(stringResource(if (state.checking) R.string.settings_checking else R.string.settings_check)) }
                        TextButton(onClick = onSchool) { Text(stringResource(if (status.outcome == RefreshOutcome.LOGIN_REQUIRED) R.string.settings_login else R.string.settings_school)) }
                    }
                }
            }
            if (state.dirty) Text(stringResource(R.string.settings_reload_help), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onReload, enabled = !state.busy) { Text(stringResource(R.string.settings_reload)) }
            Spacer(Modifier.height(16.dp))
        }
    }
}
