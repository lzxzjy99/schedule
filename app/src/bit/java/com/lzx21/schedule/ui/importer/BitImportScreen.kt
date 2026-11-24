package com.lzx21.schedule.ui.importer

import android.view.View
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.lzx21.schedule.core.R
import com.lzx21.schedule.platform.importer.BitWebSession
import com.lzx21.schedule.platform.importer.CaptureIssue
import com.lzx21.schedule.platform.importer.AutoImportStatus

@Composable
fun BitImportScreen(viewModel: BitImportViewModel, onClose: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val session = remember(viewModel) {
        BitWebSession(
            onPageChanged = viewModel::onPageChanged,
            onIssue = viewModel::onIssue,
            onAutomaticCapture = viewModel::onCapture,
            onAutomationChanged = viewModel::onAutomationChanged,
        )
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val showingPage = state.snapshot == null
    DisposableEffect(lifecycle, session, showingPage) {
        fun updateActive() {
            val active = showingPage && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            session.setAutomationActive(active)
        }
        val observer = LifecycleEventObserver { _, _ ->
            updateActive()
        }
        lifecycle.addObserver(observer)
        updateActive()
        onDispose {
            lifecycle.removeObserver(observer)
            session.setAutomationActive(false)
        }
    }
    LaunchedEffect(state.saved) { if (state.saved) onClose() }
    BackHandler {
        if (state.snapshot != null) viewModel.returnToPage()
        else if (!session.goBack()) onClose()
    }

    Scaffold(
        topBar = {
            Column(modifier = Modifier.statusBarsPadding()) {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onClose, enabled = !state.saving) { Text(stringResource(R.string.import_close)) }
                    Text(stringResource(R.string.import_title), modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (state.snapshot == null) {
                        TextButton(onClick = session::reload, enabled = !state.reading) { Text(stringResource(R.string.import_reload)) }
                    }
                }
                Text(
                    "${state.semester.name} · ${state.browser.host ?: stringResource(R.string.import_school_page)}",
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                )
                if (state.browser.loading && state.snapshot == null) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                else HorizontalDivider()
            }
        },
        bottomBar = {
            Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(16.dp)) {
                if (state.snapshot != null) {
                    state.saveResult?.let { ImportSaveMessage(it) }
                    val plan = state.plan
                    Button(onClick = viewModel::requestSave, enabled = !state.saving && state.storageReady && plan != null &&
                        !state.semesterMismatch && plan.isValidForSave() &&
                        (state.reviewedWarnings || (!state.semesterUnverified && plan.unresolved.isEmpty() && plan.conflicts.isEmpty())),
                        modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.course_save_button))
                    }
                    TextButton(onClick = viewModel::returnToPage, enabled = !state.saving, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.import_return_to_page))
                    }
                } else {
                    state.issue?.let { issue ->
                        Text(stringResource(issueText(issue)), color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                    val autoRunning = state.automation in setOf(AutoImportStatus.OPENING, AutoImportStatus.WAITING_LOGIN, AutoImportStatus.READING)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(automationText(state.automation)), modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { if (autoRunning) session.stopAutomation() else session.retryAutomation() },
                            enabled = !state.reading) {
                            Text(stringResource(if (autoRunning) R.string.import_auto_stop else R.string.import_auto_retry))
                        }
                    }
                    Text(stringResource(R.string.import_instructions), style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(bottom = 8.dp))
                    Button(
                        onClick = { session.stopAutomation(); if (viewModel.beginRead()) session.read(viewModel::onCapture) },
                        enabled = state.browser.canRead && !state.browser.loading && !state.reading && state.automation != AutoImportStatus.READING,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(if (state.reading) R.string.import_reading else R.string.import_read))
                    }
                }
            }
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            AndroidView(
                factory = { session.create(it) },
                modifier = Modifier.fillMaxSize(),
                onReset = null,
                onRelease = session::release,
                update = {
                    val visibility = if (state.snapshot == null) View.VISIBLE else View.GONE
                    if (it.visibility != visibility) it.visibility = visibility
                },
            )
            if (state.snapshot != null) ImportPlanPreview(state, viewModel::reviewWarnings)
        }
    }
    state.confirmation?.let { ImportSaveDialog(it, state.saving, viewModel::confirmSave, viewModel::dismissConfirmation) }
}

@StringRes
internal fun automationText(status: AutoImportStatus): Int = when (status) {
    AutoImportStatus.OPENING -> R.string.import_auto_opening
    AutoImportStatus.WAITING_LOGIN -> R.string.import_auto_login
    AutoImportStatus.READING -> R.string.import_auto_reading
    AutoImportStatus.PAUSED -> R.string.import_auto_paused
    AutoImportStatus.STOPPED -> R.string.import_auto_stopped
    AutoImportStatus.FAILED -> R.string.import_auto_failed
    AutoImportStatus.COMPLETE -> R.string.import_auto_complete
}

@StringRes
internal fun issueText(issue: CaptureIssue): Int = when (issue) {
    CaptureIssue.WRONG_PAGE -> R.string.import_error_wrong_page
    CaptureIssue.UNSUPPORTED_LAYOUT -> R.string.import_error_unsupported
    CaptureIssue.MULTIPLE_TABLES -> R.string.import_error_multiple
    CaptureIssue.TOO_LARGE -> R.string.import_error_too_large
    CaptureIssue.EMPTY -> R.string.import_error_empty
    CaptureIssue.INVALID_RESPONSE -> R.string.import_error_response
    CaptureIssue.NAVIGATION_CHANGED -> R.string.import_error_navigation
    CaptureIssue.TIMEOUT -> R.string.import_error_timeout
    CaptureIssue.WEB_ERROR -> R.string.import_error_web
    CaptureIssue.BLOCKED_LINK -> R.string.import_error_blocked
    CaptureIssue.SSL_ERROR -> R.string.import_error_ssl
}
