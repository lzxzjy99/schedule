package com.lzx21.schedule.ui.importer

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import com.lzx21.schedule.core.R
import com.lzx21.schedule.ScheduleApplication
import com.lzx21.schedule.domain.login.*
import com.lzx21.schedule.domain.model.RefreshOutcome
import com.lzx21.schedule.platform.importer.*
import com.lzx21.schedule.ui.common.showSyncSuccess
import com.lzx21.schedule.ui.theme.ScheduleTheme
import kotlinx.coroutines.*
import kotlin.coroutines.resume

/** Authentication stays entirely in the official page; only approved timetable replies leave the engine. */
class SchoolVerificationActivity : ComponentActivity() {
    private lateinit var model: SchoolVerificationViewModel
    private lateinit var session: BitWebSession

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as ScheduleApplication).container
        model = ViewModelProvider(this, viewModelFactory {
            initializer { SchoolVerificationViewModel(container.settings, container.credentials, container.refresher) }
        })[SchoolVerificationViewModel::class.java]
        setContent {
            ScheduleTheme {
                LaunchedEffect(model.initializationFailed) {
                    if (model.initializationFailed) {
                        Toast.makeText(this@SchoolVerificationActivity, R.string.verify_failed, Toast.LENGTH_LONG).show()
                        finish()
                    }
                }
                LaunchedEffect(model.result) {
                    if (model.result in setOf(RefreshOutcome.UPDATED, RefreshOutcome.UNCHANGED)) {
                        showSyncSuccess(model.result)
                        finish()
                    }
                }
                if (model.ready) VerificationPage()
            }
        }
    }

    private fun onCapture(capture: CaptureResult) {
        if (capture !is CaptureResult.Success || capture.semesterLabels != null) {
            model.saveCapture(capture)
            return
        }
        // Compatibility for captures that predate generation-bound labels. The browser stays in the UI.
        lifecycleScope.launch {
            val labels = withTimeoutOrNull(6_000) {
                suspendCancellableCoroutine<List<String>?> { continuation ->
                    session.readSemesterLabels { if (continuation.isActive) continuation.resume(it) }
                }
            }
            model.saveCapture(if (labels == null) CaptureResult.Failure(CaptureIssue.TIMEOUT)
                else CaptureResult.Success(capture.snapshot, labels))
        }
    }

    @Composable
    private fun VerificationPage() {
        var browser by remember { mutableStateOf(BitBrowserState()) }
        var automation by remember { mutableStateOf(AutoImportStatus.OPENING) }
        var loginDialog by rememberSaveable { mutableStateOf(false) }
        var captchaNotice by rememberSaveable { mutableStateOf(false) }
        var loginBusy by remember { mutableStateOf(false) }
        var loginError by remember { mutableStateOf(false) }
        val saving = model.saving
        val result = model.result
        val issue = model.issue
        val progress = model.progress
        val hasSavedLogin = model.hasSavedLogin
        val savedLoginUnavailable = model.savedLoginUnavailable
        session = remember {
            BitWebSession(onPageChanged = { browser = it; model.onPageChanged(it) },
                onIssue = { model.issue = it },
                onLoginChanged = {
                    if (it == SchoolLoginState.CAPTCHA) captchaNotice = true
                    if (it == SchoolLoginState.REQUIRED && !model.hasSavedLogin && !model.offeredLogin) {
                        model.offeredLogin = true
                        loginDialog = true
                    }
                }, onAutomationChanged = { automation = it }, onAutomaticCapture = ::onCapture)
        }
        BackHandler { if (!saving && !loginDialog) finish() }
        if (loginDialog) RememberSchoolLoginDialog(loginBusy, loginError, onSave = { value ->
            loginBusy = true; loginError = false
            lifecycleScope.launch {
                try {
                    if ((application as ScheduleApplication).container.credentials.save(value)) {
                        model.hasSavedLogin = true; model.savedLoginUnavailable = false; loginDialog = false; session.setCredentials(value)
                    } else loginError = true
                } finally { loginBusy = false }
            }
        }, onDismiss = { loginDialog = false })
        if (captchaNotice) AlertDialog(onDismissRequest = { captchaNotice = false },
            title = { Text(stringResource(R.string.browser_captcha_title)) },
            text = { Text(stringResource(R.string.browser_captcha_message)) },
            confirmButton = { TextButton(onClick = { captchaNotice = false }) { Text(stringResource(R.string.browser_captcha_continue)) } })
        DisposableEffect(session, saving, result) {
            fun updateActive() {
                session.setAutomationActive(!model.saving && model.result == null && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
            }
            val observer = LifecycleEventObserver { _, _ -> updateActive() }
            lifecycle.addObserver(observer)
            updateActive()
            onDispose { lifecycle.removeObserver(observer); session.setAutomationActive(false) }
        }
        Scaffold(topBar = {
            Column(Modifier.statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = ::finish, enabled = !saving) { Text(stringResource(R.string.import_close)) }
                    Text(stringResource(R.string.verify_title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = {
                        model.retry(); session.reload()
                    }, enabled = !saving) { Text(stringResource(R.string.import_reload)) }
                }
                Text(browser.host ?: stringResource(R.string.import_school_page),
                    Modifier.padding(horizontal = 20.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
                if (browser.loading || saving) LinearProgressIndicator(Modifier.fillMaxWidth()) else HorizontalDivider()
            }
        }, bottomBar = {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(16.dp)) {
                val message = when {
                    saving -> R.string.verify_saving
                    result == RefreshOutcome.REVIEW_REQUIRED -> R.string.verify_review
                    result == RefreshOutcome.FAILED -> R.string.verify_failed
                    issue != null -> issueText(issue)
                    browser.isLoginPage -> R.string.verify_login
                    browser.host == "jxzxehall.bit.edu.cn" && automation != AutoImportStatus.FAILED -> R.string.verify_portal
                    else -> automationText(automation)
                }
                Text("${progress.percent}% · ${stringResource(message)}", style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(progress = { progress.percent / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                if (!saving && browser.isLoginPage) {
                    if (savedLoginUnavailable) {
                        Text(
                            stringResource(R.string.browser_login_unavailable),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Row {
                        if (hasSavedLogin) TextButton(onClick = { lifecycleScope.launch {
                            val saved = (application as ScheduleApplication).container.credentials.load() as? CredentialsRead.Saved
                            session.setCredentials(saved?.credentials)
                        } }) { Text(stringResource(R.string.browser_login_use_saved)) }
                        TextButton(onClick = { loginError = false; loginDialog = true }) { Text(stringResource(R.string.browser_login_title)) }
                        if (hasSavedLogin || savedLoginUnavailable) TextButton(onClick = { lifecycleScope.launch {
                            if ((application as ScheduleApplication).container.credentials.clear()) {
                                model.hasSavedLogin = false; model.savedLoginUnavailable = false; session.setCredentials(null)
                            }
                        } }) { Text(stringResource(R.string.browser_login_forget)) }
                    }
                }
                if (result == RefreshOutcome.REVIEW_REQUIRED) {
                    TextButton(onClick = {
                        startActivity(Intent(this@SchoolVerificationActivity, BitImportActivity::class.java)); finish()
                    }) { Text(stringResource(R.string.verify_review_button)) }
                } else if (!saving && (issue != null || result == RefreshOutcome.FAILED ||
                        automation in setOf(AutoImportStatus.FAILED, AutoImportStatus.STOPPED))) {
                    TextButton(onClick = { model.retry(); session.reload() }) {
                        Text(stringResource(R.string.import_auto_retry))
                    }
                }
            }
        }) { padding ->
            AndroidView(factory = { session.create(it) }, onRelease = session::release,
                modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding())
        }
    }
}
