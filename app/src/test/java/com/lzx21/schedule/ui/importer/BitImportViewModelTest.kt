package com.lzx21.schedule.ui.importer

import androidx.lifecycle.ViewModelStore
import com.lzx21.schedule.FakeTimetableRepository
import com.lzx21.schedule.FakeSettingsRepository
import com.lzx21.schedule.coursePlan
import com.lzx21.schedule.courseSnapshot
import com.lzx21.schedule.courseText
import com.lzx21.schedule.domain.model.SavedTimetable
import com.lzx21.schedule.domain.repository.ImportSaveResult
import com.lzx21.schedule.domain.repository.TimetableRead
import com.lzx21.schedule.domain.time.BitAcademicCalendar
import com.lzx21.schedule.platform.importer.CaptureResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BitImportViewModelTest {
    private val models = ViewModelStore()
    @Before fun setup() { Dispatchers.setMain(StandardTestDispatcher()) }
    @After fun cleanup() { models.clear(); Dispatchers.resetMain() }

    private fun model(repository: FakeTimetableRepository) = BitImportViewModel(repository, FakeSettingsRepository(), Dispatchers.Main).also { models.put("import", it) }

    @Test fun `matched semester labels allow explicit save without warning review`() = runTest {
        val repository = FakeTimetableRepository()
        val model = model(repository)
        runCurrent()
        model.onCapture(CaptureResult.Success(courseSnapshot(courseText()), listOf("2026-2027-1")))
        runCurrent()
        assertFalse(model.state.value.semesterMismatch)
        assertFalse(model.state.value.semesterUnverified)
        model.requestSave()
        model.confirmSave()
        runCurrent()
        assertEquals(1, repository.saves)
    }

    @Test fun `semester label verification uses the selected settings semester`() = runTest {
        val repository = FakeTimetableRepository()
        val settings = FakeSettingsRepository()
        settings.save(settings.current().copy(term = 2))
        val model = BitImportViewModel(repository, settings, Dispatchers.Main).also { models.put("import", it) }
        runCurrent()
        model.onCapture(CaptureResult.Success(courseSnapshot(courseText()), listOf("2026-2027-2")))
        runCurrent()
        assertFalse(model.state.value.semesterMismatch)
        assertFalse(model.state.value.semesterUnverified)
        model.requestSave()
        assertNotNull(model.state.value.confirmation)
    }

    @Test fun `mismatched and conflicting semester labels block save even after review`() = runTest {
        val repository = FakeTimetableRepository()
        val model = model(repository)
        runCurrent()
        for (labels in listOf(listOf("2026-2027-2"), listOf("2025-2026-1"), listOf("2026-2027-1", "2026-2027-2"))) {
            model.onCapture(CaptureResult.Success(courseSnapshot(courseText()), labels))
            runCurrent()
            assertTrue(model.state.value.semesterMismatch)
            model.reviewWarnings(true)
            model.requestSave()
            model.confirmSave()
            runCurrent()
            assertNull(model.state.value.confirmation)
            assertEquals(0, repository.saves)
            model.returnToPage()
            assertFalse(model.state.value.semesterMismatch)
            assertFalse(model.state.value.semesterUnverified)
        }
    }

    @Test fun `empty unrecognized or invalid labels require review before saving`() = runTest {
        for (labels in listOf(emptyList(), listOf("我的课表"), List(41) { "2026-2027-1" })) {
            val repository = FakeTimetableRepository()
            val model = model(repository)
            runCurrent()
            model.onCapture(CaptureResult.Success(courseSnapshot(courseText()), labels))
            runCurrent()
            assertTrue(model.state.value.semesterUnverified)
            assertFalse(model.state.value.semesterMismatch)
            model.requestSave()
            assertNull(model.state.value.confirmation)
            assertEquals(0, repository.saves)
            model.reviewWarnings(true)
            model.requestSave()
            model.confirmSave()
            runCurrent()
            assertEquals(1, repository.saves)
            assertTrue(repository.reviewed)
        }
    }

    @Test fun `reading produces preview and never saves without explicit confirmation`() = runTest {
        val repository = FakeTimetableRepository()
        val model = model(repository)
        model.onCapture(CaptureResult.Success(courseSnapshot(courseText())))
        runCurrent()
        assertEquals(1, model.state.value.plan?.courses?.size)
        assertFalse(model.state.value.semesterMismatch)
        assertFalse(model.state.value.semesterUnverified)
        assertEquals(0, repository.saves)
        model.requestSave()
        assertNotNull(model.state.value.confirmation)
        assertEquals(0, repository.saves)
        model.dismissConfirmation()
        assertNull(model.state.value.confirmation)
    }

    @Test fun `confirmation freezes reviewed revision and double tap saves once`() = runTest {
        val repository = FakeTimetableRepository()
        val plan = coursePlan(courseText())
        repository.state.value = TimetableRead.Ready(SavedTimetable(BitAcademicCalendar.semester, plan.courses, plan.meetings, 7))
        val model = model(repository)
        model.onCapture(CaptureResult.Success(plan.snapshot))
        runCurrent()
        model.requestSave()
        assertEquals(7L, model.state.value.confirmation?.previous?.revision)
        model.confirmSave()
        model.confirmSave()
        runCurrent()
        assertEquals(1, repository.saves)
        assertEquals(7L, repository.revision)
        assertTrue(model.state.value.saved)
    }

    @Test fun `warnings block confirmation until reviewed and survive into save`() = runTest {
        val repository = FakeTimetableRepository()
        val model = model(repository)
        model.onCapture(CaptureResult.Success(courseSnapshot(courseText(), "未识别内容")))
        runCurrent()
        model.requestSave()
        assertNull(model.state.value.confirmation)
        model.reviewWarnings(true)
        model.requestSave()
        model.confirmSave()
        runCurrent()
        assertTrue(repository.reviewed)
        assertTrue(model.state.value.saved)
    }

    @Test fun `failed or stale save preserves preview for retry`() = runTest {
        val repository = FakeTimetableRepository().apply { result = ImportSaveResult.STALE }
        val model = model(repository)
        model.onCapture(CaptureResult.Success(courseSnapshot(courseText())))
        runCurrent()
        model.requestSave()
        model.confirmSave()
        runCurrent()
        assertFalse(model.state.value.saved)
        assertNotNull(model.state.value.plan)
        assertEquals(ImportSaveResult.STALE, model.state.value.saveResult)
        assertFalse(model.state.value.saving)
    }

    @Test fun `returning to website cancels queued parser and resets review state`() = runTest {
        val model = model(FakeTimetableRepository())
        model.onCapture(CaptureResult.Success(courseSnapshot(courseText())))
        model.returnToPage()
        runCurrent()
        assertNull(model.state.value.snapshot)
        assertNull(model.state.value.plan)
        assertFalse(model.state.value.reading)
    }
    @Test fun `manual confirmed import clears a stale login required update status`() = runTest {
        val settings = FakeSettingsRepository()
        settings.recordRefresh(settings.current(), com.lzx21.schedule.domain.model.RefreshOutcome.LOGIN_REQUIRED, 1)
        val model = BitImportViewModel(FakeTimetableRepository(), settings, Dispatchers.Main).also { models.put("import", it) }
        model.onCapture(CaptureResult.Success(courseSnapshot(courseText())))
        runCurrent()
        model.requestSave()
        model.confirmSave()
        runCurrent()
        assertTrue(model.state.value.saved)
        assertEquals(com.lzx21.schedule.domain.model.RefreshOutcome.UPDATED, settings.refreshStatus.value.outcome)
    }
}
