package com.lzx21.schedule.ui.importer

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lzx21.schedule.core.R
import com.lzx21.schedule.platform.importer.CaptureIssue

@Composable
fun BitImportScreen(
    viewModel: BitImportViewModel,
    onOpenVerification: () -> Unit = {},
    onClose: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.saved) { if (state.saved) onClose() }
    BackHandler {
        if (state.saving) return@BackHandler
        if (state.snapshot != null) viewModel.returnToPage() else onClose()
    }

    Scaffold(
        topBar = {
            Column(modifier = Modifier.statusBarsPadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onClose, enabled = !state.saving) {
                        Text(stringResource(R.string.import_close))
                    }
                    Text(
                        stringResource(R.string.import_title),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Text(
                    state.semester.name,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                )
                if (state.reading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) else HorizontalDivider()
            }
        },
        bottomBar = {
            if (state.snapshot != null) {
                Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(16.dp)) {
                    state.saveResult?.let { ImportSaveMessage(it) }
                    val plan = state.plan
                    Button(
                        onClick = viewModel::requestSave,
                        enabled = !state.saving && state.storageReady && plan != null &&
                            !state.semesterMismatch && plan.isValidForSave() &&
                            (state.reviewedWarnings || (!state.semesterUnverified && plan.unresolved.isEmpty() && plan.conflicts.isEmpty())),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.course_save_button))
                    }
                    TextButton(
                        onClick = viewModel::returnToPage,
                        enabled = !state.saving,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("重新同步或切换账号")
                    }
                }
            }
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            if (state.snapshot != null) {
                ImportPlanPreview(state, viewModel::reviewWarnings)
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                ) {
                    Text("核对并导入北理工课表", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "可直接从教学中心拉取当前学期课表并预览冲突与课程变更，确认后再写入本地课表。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.loginRequired) {
                        Text(
                            "需要重新验证学校统一身份认证（如密码变更、图形验证码或短信二次验证）。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    state.issue?.let { issue ->
                        Text(
                            stringResource(issueText(issue)),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Button(
                        onClick = viewModel::fetchNow,
                        enabled = !state.reading,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (state.reading) stringResource(R.string.import_reading) else "立即读取教学中心课表")
                    }
                    OutlinedButton(
                        onClick = onOpenVerification,
                        enabled = !state.reading,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("账号验证登录")
                    }
                }
            }
        }
    }
    state.confirmation?.let {
        ImportSaveDialog(it, state.saving, viewModel::confirmSave, viewModel::dismissConfirmation)
    }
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
