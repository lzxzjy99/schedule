package com.lzx21.schedule.ui.settings

import androidx.lifecycle.ViewModelStore
import com.lzx21.schedule.FakeSettingsRepository
import com.lzx21.schedule.domain.repository.SettingsSaveResult
import com.lzx21.schedule.domain.model.SettingsIssue
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private val store = ViewModelStore()
    private val repository = FakeSettingsRepository()
    private var scheduled = 0
    private var checked = 0
    private var failCheck = false
    private lateinit var refreshJob: kotlinx.coroutines.Job
    private lateinit var model: SettingsViewModel
    @Before fun setup() {
        Dispatchers.setMain(StandardTestDispatcher())
        model = SettingsViewModel(repository) { scheduled++; true }.also { store.put("settings", it) }
        refreshJob = kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch {
            model.refreshRequests.collect {
                checked++
                model.finishCheck(failCheck)
            }
        }
    }
    @After fun cleanup() { refreshJob.cancel(); store.clear(); Dispatchers.resetMain() }
    @Test fun `saving presets and interval persists and schedules only valid settings`() = runTest {
        runCurrent()
        model.change { it.copy(presets = "写作业\n开会\n实验", interval = "120") }
        model.save(); runCurrent()
        assertEquals(listOf("写作业", "开会", "实验"), repository.current().eventPresets)
        assertEquals(120, repository.current().refreshMinutes)
        assertEquals(1, scheduled)
        assertFalse(model.state.value.dirty)
        model.change { it.copy(interval = "4") }
        model.save(); runCurrent()
        assertEquals(1, scheduled)
        assertEquals(120, repository.current().refreshMinutes)
    }

    @Test fun `each correction exposes only the next invalid field and preserves stored settings`() = runTest {
        runCurrent()
        val original = repository.current()
        model.change { it.copy(year = "bad", presets = "重复\n重复", interval = "bad", reminderMinutes = "0") }
        model.save()
        assertEquals(SettingsIssue.YEAR, model.state.value.validationIssue)
        model.change { it.copy(year = "2026") }; model.save()
        assertEquals(SettingsIssue.PRESET_DUPLICATE, model.state.value.validationIssue)
        model.change { it.copy(presets = "开会") }; model.save()
        assertEquals(SettingsIssue.INTERVAL, model.state.value.validationIssue)
        model.change { it.copy(interval = "90") }; model.save()
        assertEquals(SettingsIssue.REMINDER, model.state.value.validationIssue)
        assertEquals(original, repository.current())
        assertEquals(0, scheduled)
        model.reload(); runCurrent()
        assertNull(model.state.value.validationIssue)
    }

    @Test fun `success unsaved changes and failed save use distinct feedback states`() = runTest {
        runCurrent()
        model.save(); runCurrent()
        assertEquals(SettingsMessage.SAVED, model.state.value.message)
        model.change { it.copy(interval = "90") }
        model.checkNow(); runCurrent()
        assertEquals(SettingsMessage.SAVE_FIRST, model.state.value.message)
        repository.result = SettingsSaveResult.FAILED
        model.save(); runCurrent()
        assertEquals(SettingsMessage.SAVE_FAILED, model.state.value.message)
        assertTrue(model.state.value.dirty)
        assertEquals("90", model.state.value.draft!!.interval)
    }
    @Test fun `unsaved changes block refresh and failed saves retain the draft`() = runTest {
        runCurrent()
        model.change { it.copy(presets = "新主题") }
        model.checkNow(); runCurrent()
        assertEquals(0, checked)
        repository.result = SettingsSaveResult.FAILED
        model.save(); runCurrent()
        assertEquals("新主题", model.state.value.draft!!.presets)
        assertTrue(model.state.value.dirty)
        assertEquals(0, scheduled)
        model.reload(); runCurrent()
        model.checkNow(); runCurrent()
        assertEquals(1, checked)
    }
    @Test fun `invalid year date and duplicate presets are rejected`() = runTest {
        runCurrent()
        model.change { it.copy(year = "bad", presets = "重复\n重复") }
        model.save(); runCurrent()
        assertEquals(0, scheduled)
        assertEquals(com.lzx21.schedule.domain.model.SettingsIssue.YEAR, model.state.value.validationIssue)
        model.reload(); runCurrent()
        assertEquals(LocalDate.of(2026, 9, 21), model.state.value.draft!!.monday)
    }
    @Test fun `reminder lead and switch persist with validation and reload`() = runTest {
        runCurrent()
        assertEquals("30", model.state.value.draft!!.reminderMinutes)
        model.change { it.copy(reminderMinutes = "45", remindersEnabled = false) }
        model.save(); runCurrent()
        assertEquals(45, repository.current().reminderMinutes)
        assertFalse(repository.current().remindersEnabled)
        model.change { it.copy(reminderMinutes = "0", remindersEnabled = true) }
        model.save(); runCurrent()
        assertEquals(45, repository.current().reminderMinutes)
        assertFalse(repository.current().remindersEnabled)
        assertEquals(1, scheduled)
        model.reload(); runCurrent()
        assertEquals("45", model.state.value.draft!!.reminderMinutes)
    }

    @Test fun `refresh failure finishes checking and surfaces check failed message`() = runTest {
        runCurrent()
        failCheck = true
        model.checkNow(); runCurrent()
        assertEquals(1, checked)
        assertFalse(model.state.value.checking)
        assertEquals(SettingsMessage.CHECK_FAILED, model.state.value.message)
    }

    @Test fun `reload does not overwrite edits made while loading`() = runTest {
        runCurrent()
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val slowRepo = object : com.lzx21.schedule.domain.repository.SettingsRepository by repository {
            override suspend fun current() = repository.current().also { gate.await() }
        }
        val slowModel = SettingsViewModel(slowRepo) { true }.also { store.put("slow", it) }
        runCurrent()
        slowModel.reload()
        slowModel.change { it.copy(presets = "并发新输入") }
        gate.complete(Unit)
        runCurrent()
        assertEquals("并发新输入", slowModel.state.value.draft!!.presets)
        assertTrue(slowModel.state.value.dirty)
    }
}
