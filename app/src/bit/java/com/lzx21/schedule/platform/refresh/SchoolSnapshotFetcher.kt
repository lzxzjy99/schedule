package com.lzx21.schedule.platform.refresh

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import com.lzx21.schedule.domain.login.CredentialStore
import com.lzx21.schedule.domain.login.CredentialsRead
import com.lzx21.schedule.domain.importer.BitPagePolicy
import com.lzx21.schedule.domain.importer.TimetableSnapshot
import com.lzx21.schedule.platform.importer.*
import kotlinx.coroutines.*
import kotlin.coroutines.resume

sealed interface SchoolFetch {
    data class Captured(val snapshot: TimetableSnapshot, val semesterLabels: List<String> = emptyList()) : SchoolFetch
    data object LoginRequired : SchoolFetch
    data object Failed : SchoolFetch
}

/** Gecko cookies first, then at most one saved-credential submission through the official form. */
class SchoolSnapshotFetcher(private val context: Context,
    private val credentials: CredentialStore,
    private val createView: (BitWebSession) -> View = {
        it.create(context.applicationContext, BitPagePolicy.TIMETABLE_URL, headless = true)
    },
    private val sessionFactory: (
        (BitBrowserState) -> Unit, (CaptureIssue) -> Unit, (CaptureResult) -> Unit,
        (AutoImportStatus) -> Unit, (SchoolLoginState) -> Unit
    ) -> BitWebSession = { page, issue, capture, status, login ->
        BitWebSession(page, issue, capture, status, login)
    }) {
    suspend fun fetch(onStage: (SyncStage) -> Unit = {}): SchoolFetch = withContext(Dispatchers.Main.immediate) {
        onStage(SyncStage.PREPARING)
        val saved = (credentials.load() as? CredentialsRead.Saved)?.credentials
        onStage(SyncStage.CONNECTING)
        suspendCancellableCoroutine { continuation ->
            val handler = Handler(Looper.getMainLooper())
            var finished = false
            var view: View? = null
            lateinit var session: BitWebSession
            fun cleanup() {
                handler.removeCallbacksAndMessages(null)
                view?.let(session::release)
                view = null
            }
            fun finish(result: SchoolFetch) {
                if (finished) return
                finished = true
                cleanup()
                if (continuation.isActive) continuation.resume(result)
            }
            session = sessionFactory({ page ->
                if (page.isLoginPage) onStage(SyncStage.LOGIN)
                else onStage(if (page.canRead) SyncStage.READING else SyncStage.CONNECTING)
            }, { finish(SchoolFetch.Failed) }, { result ->
                if (result !is CaptureResult.Success) finish(SchoolFetch.Failed)
                else if (result.semesterLabels != null) finish(SchoolFetch.Captured(result.snapshot, result.semesterLabels))
                else session.readSemesterLabels { labels ->
                    if (labels == null) finish(SchoolFetch.Failed)
                    else finish(SchoolFetch.Captured(result.snapshot, labels))
                }
            }, { if (it == AutoImportStatus.FAILED) finish(SchoolFetch.Failed) }, { status ->
                if (status == SchoolLoginState.SUBMITTED) onStage(SyncStage.LOGIN)
                else finish(SchoolFetch.LoginRequired)
            })
            session.setCredentials(saved)
            continuation.invokeOnCancellation {
                handler.post { if (!finished) { finished = true; cleanup() } }
            }
            try {
                view = createView(session).also {
                    it.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY))
                    it.layout(0, 0, 1080, 1920)
                }
                if (finished) cleanup() else {
                    session.setAutomationActive(true)
                    handler.postDelayed({ finish(SchoolFetch.Failed) }, 120_000)
                }
            } catch (_: Exception) { finish(SchoolFetch.Failed) }
        }
    }
}
