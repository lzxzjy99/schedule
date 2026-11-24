package com.lzx21.schedule.ui.importer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lzx21.schedule.domain.login.CredentialStore
import com.lzx21.schedule.domain.login.CredentialsRead
import com.lzx21.schedule.domain.model.AppSettings
import com.lzx21.schedule.domain.model.RefreshOutcome
import com.lzx21.schedule.domain.repository.SettingsRepository
import com.lzx21.schedule.platform.importer.BitBrowserState
import com.lzx21.schedule.platform.importer.CaptureIssue
import com.lzx21.schedule.platform.importer.CaptureResult
import com.lzx21.schedule.platform.refresh.SchoolFetch
import com.lzx21.schedule.platform.refresh.SyncProgress
import com.lzx21.schedule.platform.refresh.SyncStage
import com.lzx21.schedule.platform.refresh.TimetableRefresher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Retains save work and review state without retaining the Activity or browser session. */
class SchoolVerificationViewModel(
    settings: SettingsRepository,
    credentials: CredentialStore,
    private val refresher: TimetableRefresher,
) : ViewModel() {
    var saving by mutableStateOf(false)
        private set
    var result by mutableStateOf<RefreshOutcome?>(null)
        private set
    var issue by mutableStateOf<CaptureIssue?>(null)
    var progress by mutableStateOf(SyncProgress().advance(SyncStage.PREPARING))
        private set
    var expected: AppSettings? = null
        private set
    var hasSavedLogin by mutableStateOf(false)
    var savedLoginUnavailable by mutableStateOf(false)
    var offeredLogin = false
    var ready by mutableStateOf(false)
        private set
    var initializationFailed by mutableStateOf(false)
        private set

    init {
        viewModelScope.launch {
            try {
                expected = settings.current()
                val read = credentials.load()
                hasSavedLogin = read is CredentialsRead.Saved
                savedLoginUnavailable = read is CredentialsRead.Unavailable
                ready = true
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { initializationFailed = true }
        }
    }

    fun onPageChanged(page: BitBrowserState) {
        if (saving || result != null) return
        progress = progress.advance(when {
            page.isLoginPage -> SyncStage.LOGIN
            page.canRead -> SyncStage.READING
            else -> SyncStage.CONNECTING
        })
    }

    fun retry() {
        if (saving) return
        issue = null
        result = null
        progress = SyncProgress().advance(SyncStage.CONNECTING)
    }

    fun saveCapture(capture: CaptureResult) {
        if (!ready || saving || result in setOf(RefreshOutcome.REVIEW_REQUIRED, RefreshOutcome.UPDATED, RefreshOutcome.UNCHANGED)) return
        if (capture is CaptureResult.Failure) { issue = capture.issue; return }
        capture as CaptureResult.Success
        val config = expected ?: return
        saving = true
        issue = null
        progress = progress.advance(SyncStage.SAVING)
        viewModelScope.launch {
            try {
                result = capture.semesterLabels?.let { labels ->
                    refresher.run(captured = SchoolFetch.Captured(capture.snapshot, labels), expectedSettings = config)
                } ?: RefreshOutcome.FAILED
                if (result in setOf(RefreshOutcome.UPDATED, RefreshOutcome.UNCHANGED)) progress = progress.copy(percent = 100)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { result = RefreshOutcome.FAILED }
            finally { saving = false }
        }
    }
}
