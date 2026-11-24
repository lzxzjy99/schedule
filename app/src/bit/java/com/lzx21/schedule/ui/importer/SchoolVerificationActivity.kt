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
import com.lzx21.schedule.platform.refresh.SyncProgress
import com.lzx21.schedule.platform.refresh.SyncStage
import com.lzx21.schedule.domain.model.AppSettings
import com.lzx21.schedule.domain.model.RefreshOutcome
import com.lzx21.schedule.platform.importer.*
import com.lzx21.schedule.platform.refresh.SchoolFetch
import com.lzx21.schedule.ui.common.showSyncSuccess
import com.lzx21.schedule.ui.theme.ScheduleTheme
import kotlinx.coroutines.*
import kotlin.coroutines.resume

/** Authentication stays entirely in the official page; only approved timetable replies leave the engine. */
class SchoolVerificationActivity : ComponentActivity() {
    private var browser by mutableStateOf(BitBrowserState())
    private var automation by mutableStateOf(AutoImportStatus.OPENING)
    private var issue by mutableStateOf<CaptureIssue?>(null)
    private var saving by mutableStateOf(false)
    private var result by mutableStateOf<RefreshOutcome?>(null)
    private lateinit var session: BitWebSession
    private lateinit var expected: AppSettings
    private var progress by mutableStateOf(SyncProgress().advance(SyncStage.PREPARING))
    private var loginDialog by mutableStateOf(false)
    private var loginBusy by mutableStateOf(false)
    private var loginError by mutableStateOf(false)
    private var hasSavedLogin by mutableStateOf(false)
    private var offeredLogin = false
    private var captchaNotice by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycleScope.launch {
            try {
                expected = (application as ScheduleApplication).container.settings.current()
                hasSavedLogin = (application as ScheduleApplication).container.credentials.load() is CredentialsRead.Saved
                session = BitWebSession(onPageChanged = {
                    browser = it
                    progress = progress.advance(when {
                        it.isLoginPage -> SyncStage.LOGIN
                        it.canRead -> SyncStage.READING
                        else -> SyncStage.CONNECTING
                    })
                }, onIssue = { issue = it },
                    onLoginChanged = {
                        if (it == SchoolLoginState.CAPTCHA) captchaNotice = true
                        if (it == SchoolLoginState.REQUIRED && !hasSavedLogin && !offeredLogin) {
                            offeredLogin = true; loginDialog = true
                        }
                    },
                    onAutomationChanged = { automation = it }, onAutomaticCapture = ::saveCapture)
                setContent { ScheduleTheme { VerificationPage() } }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                Toast.makeText(this@SchoolVerificationActivity, R.string.verify_failed, Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    private fun saveCapture(capture: CaptureResult) {
        if (saving || result == RefreshOutcome.REVIEW_REQUIRED) return
        if (capture is CaptureResult.Failure) { issue = capture.issue; return }
        capture as CaptureResult.Success
        saving = true
        issue = null
        progress = progress.advance(SyncStage.SAVING)
        lifecycleScope.launch {
            try {
                val labels = withTimeoutOrNull(6_000) {
                    suspendCancellableCoroutine<List<String>?> { continuation ->
                        session.readSemesterLabels { if (continuation.isActive) continuation.resume(it) }
                    }
                }
                result = if (labels == null) RefreshOutcome.FAILED else
                    (application as ScheduleApplication).container.refresher.run(
                        captured = SchoolFetch.Captured(capture.snapshot, labels), expectedSettings = expected)
                        ?: RefreshOutcome.FAILED
                if (result in setOf(RefreshOutcome.UPDATED, RefreshOutcome.UNCHANGED)) {
                    progress = progress.copy(percent = 100)
                    showSyncSuccess(result)
                    finish()
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { result = RefreshOutcome.FAILED }
            finally { saving = false }
        }
    }

    @Composable
    private fun VerificationPage() {
        BackHandler { if (!saving && !loginDialog) finish() }
        if (loginDialog) RememberSchoolLoginDialog(loginBusy, loginError, onSave = { value ->
            loginBusy = true; loginError = false
            lifecycleScope.launch {
                try {
                    if ((application as ScheduleApplication).container.credentials.save(value)) {
                        hasSavedLogin = true; loginDialog = false; session.setCredentials(value)
                    } else loginError = true
                } finally { loginBusy = false }
            }
        }, onDismiss = { loginDialog = false })
        if (captchaNotice) AlertDialog(onDismissRequest = { captchaNotice = false },
            title = { Text(stringResource(R.string.browser_captcha_title)) },
            text = { Text(stringResource(R.string.browser_captcha_message)) },
            confirmButton = { TextButton(onClick = { captchaNotice = false }) { Text(stringResource(R.string.browser_captcha_continue)) } })
        DisposableEffect(session) {
            fun updateActive() {
                session.setAutomationActive(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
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
                        issue = null; result = null; progress = SyncProgress().advance(SyncStage.CONNECTING); session.reload()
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
                    issue != null -> issueText(issue!!)
                    browser.isLoginPage -> R.string.verify_login
                    browser.host == "jxzxehall.bit.edu.cn" && automation != AutoImportStatus.FAILED -> R.string.verify_portal
                    else -> automationText(automation)
                }
                Text("${progress.percent}% · ${stringResource(message)}", style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(progress = { progress.percent / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                if (!saving && browser.isLoginPage) {
                    Row {
                        if (hasSavedLogin) TextButton(onClick = { lifecycleScope.launch {
                            val saved = (application as ScheduleApplication).container.credentials.load() as? CredentialsRead.Saved
                            session.setCredentials(saved?.credentials)
                        } }) { Text(stringResource(R.string.browser_login_use_saved)) }
                        TextButton(onClick = { loginError = false; loginDialog = true }) { Text(stringResource(R.string.browser_login_title)) }
                        if (hasSavedLogin) TextButton(onClick = { lifecycleScope.launch {
                            if ((application as ScheduleApplication).container.credentials.clear()) {
                                hasSavedLogin = false; session.setCredentials(null)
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
                    TextButton(onClick = { issue = null; result = null; progress = SyncProgress().advance(SyncStage.CONNECTING); session.reload() }) {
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
