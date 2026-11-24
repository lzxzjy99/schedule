package com.lzx21.schedule.ui.importer

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lzx21.schedule.FakeSettingsRepository
import com.lzx21.schedule.FakeTimetableRepository
import com.lzx21.schedule.coursePlan
import com.lzx21.schedule.courseText
import com.lzx21.schedule.domain.importer.CourseImportPlan
import com.lzx21.schedule.domain.login.*
import com.lzx21.schedule.domain.model.RefreshOutcome
import com.lzx21.schedule.domain.model.SavedTimetable
import com.lzx21.schedule.domain.repository.*
import com.lzx21.schedule.platform.importer.*
import com.lzx21.schedule.platform.refresh.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SchoolVerificationViewModelTest {
    private val store = ViewModelStore()
    private val settings = FakeSettingsRepository()
    private val credentials = object : CredentialStore {
        override suspend fun load() = CredentialsRead.Empty
        override suspend fun save(credentials: LoginCredentials) = true
        override suspend fun clear() = true
    }
    private val plan = coursePlan(courseText())
    @Before fun setup() { Dispatchers.setMain(Dispatchers.Unconfined) }
    @After fun cleanup() { store.clear(); Dispatchers.resetMain() }

    private fun model(repository: TimetableRepository): SchoolVerificationViewModel {
        // Recreated Activities use a new owner with the retained ViewModelStore.
        val owner = object : ViewModelStoreOwner { override val viewModelStore = store }
        return ViewModelProvider(owner, viewModelFactory {
            initializer { SchoolVerificationViewModel(settings, credentials,
                TimetableRefresher(settings, repository, { error("Capture must reuse its labels") })) }
        })[SchoolVerificationViewModel::class.java]
    }

    @Test fun `retained owner keeps an in flight save and does not save twice`() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val completed = CompletableDeferred<Unit>()
        val repository = FakeTimetableRepository()
        val delayed = object : TimetableRepository by repository {
            override suspend fun replaceSchoolImport(plan: CourseImportPlan, expectedRevision: Long?, reviewedWarnings: Boolean): ImportSaveResult {
                entered.complete(Unit)
                release.await()
                return repository.replaceSchoolImport(plan, expectedRevision, reviewedWarnings).also { completed.complete(Unit) }
            }
        }
        val before = model(delayed)
        val expected = before.expected
        before.offeredLogin = true
        before.hasSavedLogin = true
        val capture = CaptureResult.Success(plan.snapshot, listOf("2026-2027-1"))
        before.saveCapture(capture)
        withTimeout(5_000) { entered.await() }
        val after = model(delayed)
        assertSame(before, after)
        assertTrue(after.saving)
        assertEquals(expected, after.expected)
        assertTrue(after.hasSavedLogin)
        assertTrue(after.offeredLogin)
        assertEquals(SyncStage.SAVING, after.progress.stage)
        after.saveCapture(capture)
        release.complete(Unit)
        withTimeout(5_000) {
            completed.await()
            while (after.saving) delay(10)
        }
        assertEquals(1, repository.saves)
        assertEquals(RefreshOutcome.UPDATED, after.result)
        assertEquals(100, after.progress.percent)
    }

    @Test fun `retained owner preserves review and issue state until explicit retry`() = runBlocking {
        val repository = FakeTimetableRepository()
        repository.state.value = TimetableRead.Ready(SavedTimetable(plan.semester, plan.courses, plan.meetings, 1))
        val before = model(repository)
        val moved = coursePlan(courseText(schedule = "1-16周,星期三,第1节,教室A"))
        before.saveCapture(CaptureResult.Success(moved.snapshot, listOf("2026-2027-2")))
        withTimeout(5_000) { while (before.saving) delay(10) }
        before.issue = CaptureIssue.WEB_ERROR
        val progress = before.progress
        val after = model(repository)
        after.onPageChanged(BitBrowserState(isLoginPage = true))
        assertEquals(RefreshOutcome.REVIEW_REQUIRED, after.result)
        assertEquals(CaptureIssue.WEB_ERROR, after.issue)
        assertEquals(progress, after.progress)
        assertEquals(0, repository.saves)
        after.retry()
        assertNull(after.result)
        assertNull(after.issue)
        assertEquals(SyncStage.CONNECTING, after.progress.stage)
    }

    @Test fun `unavailable saved login is surfaced explicitly`() = runBlocking {
        val unavailableCredentials = object : CredentialStore {
            override suspend fun load() = CredentialsRead.Unavailable
            override suspend fun save(credentials: LoginCredentials) = true
            override suspend fun clear() = true
        }
        val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        val viewModel = ViewModelProvider(owner, viewModelFactory {
            initializer { SchoolVerificationViewModel(settings, unavailableCredentials,
                TimetableRefresher(settings, FakeTimetableRepository(), { error("unused") })) }
        })[SchoolVerificationViewModel::class.java]
        withTimeout(5_000) { while (!viewModel.ready) delay(10) }
        assertFalse(viewModel.hasSavedLogin)
        assertTrue(viewModel.savedLoginUnavailable)
    }
}
