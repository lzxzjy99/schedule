package com.lzx21.schedule.ui.settings

import androidx.annotation.StringRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.lzx21.schedule.R
import com.lzx21.schedule.domain.model.RefreshOutcome
import com.lzx21.schedule.domain.model.RefreshStatus
import com.lzx21.schedule.domain.model.SettingsIssue

@Composable
fun refreshMessage(status: RefreshStatus): String = stringResource(when (status.outcome) {
    RefreshOutcome.NEVER -> R.string.refresh_never
    RefreshOutcome.RUNNING -> R.string.refresh_running
    RefreshOutcome.UPDATED -> R.string.refresh_updated
    RefreshOutcome.UNCHANGED -> R.string.refresh_unchanged
    RefreshOutcome.LOGIN_REQUIRED -> R.string.refresh_login
    RefreshOutcome.REVIEW_REQUIRED -> R.string.refresh_review
    RefreshOutcome.FAILED -> R.string.refresh_failed
})

@StringRes
internal fun validationText(issue: SettingsIssue): Int = when (issue) {
    SettingsIssue.YEAR -> R.string.settings_invalid_year
    SettingsIssue.TERM -> R.string.settings_invalid_term
    SettingsIssue.START -> R.string.settings_invalid_start
    SettingsIssue.PRESET_COUNT -> R.string.settings_invalid_preset_count
    SettingsIssue.PRESET_LENGTH -> R.string.settings_invalid_preset_length
    SettingsIssue.PRESET_DUPLICATE -> R.string.settings_invalid_preset_duplicate
    SettingsIssue.INTERVAL -> R.string.settings_invalid_interval
    SettingsIssue.REMINDER -> R.string.settings_invalid_reminder
    SettingsIssue.EVENT_REMINDER -> R.string.settings_invalid_event_reminder
    SettingsIssue.REVISION -> R.string.settings_invalid_revision
}

@Composable
internal fun SettingsFeedback(message: SettingsMessage, modifier: Modifier = Modifier) {
    val resource = when (message) {
        SettingsMessage.READ_FAILED -> R.string.settings_read_failed
        SettingsMessage.STATUS_FAILED -> R.string.settings_status_failed
        SettingsMessage.SAVED -> R.string.settings_saved
        SettingsMessage.SCHEDULE_FAILED -> R.string.settings_schedule_failed
        SettingsMessage.STALE -> R.string.settings_stale
        SettingsMessage.SAVE_FAILED -> R.string.settings_save_failed
        SettingsMessage.READBACK_FAILED -> R.string.settings_readback_failed
        SettingsMessage.SAVE_FIRST -> R.string.settings_save_first
        SettingsMessage.CHECK_FAILED -> R.string.refresh_failed
    }
    val color = when (message) {
        SettingsMessage.SAVED -> MaterialTheme.colorScheme.primary
        SettingsMessage.SAVE_FIRST -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.error
    }
    Text(stringResource(resource), modifier, color = color, style = MaterialTheme.typography.bodySmall)
}
