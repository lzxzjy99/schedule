package com.lzx21.schedule.ui.events

import androidx.lifecycle.ViewModelStore
import com.lzx21.schedule.FakeEventRepository
import com.lzx21.schedule.domain.model.ScheduleConflict
import com.lzx21.schedule.domain.repository.EventSaveResult
import com.lzx21.schedule.domain.time.SchoolEnvironment
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EventEditorViewModelTest {
    private val models = ViewModelStore()
    private val repository = FakeEventRepository()
    private lateinit var model: EventEditorViewModel
    private val date = LocalDate.of(2026, 10, 19)
    @Before fun setup() {
        Dispatchers.setMain(StandardTestDispatcher())
        model = EventEditorViewModel(repository).also { models.put("editor", it) }
    }
    @After fun cleanup() { models.clear(); Dispatchers.resetMain() }

    @Test fun `every blank slot uses its actual start and default duration`() {
        SchoolEnvironment.calendar.slots.forEach { slot ->
            model.create(date, slot)
            val event = model.state.value!!.event
            assertEquals(date.atTime(slot.start), event.start)
            assertEquals(Duration.between(slot.start, slot.end).toMinutes().toInt(), event.durationMinutes)
        }
    }

    @Test fun `validation identifies title and duration separately and never writes invalid drafts`() {
        model.create(date, SchoolEnvironment.calendar.slots[15])
        model.duration(0, 0)
        model.save()
        assertEquals(EventEditorError.TITLE_REQUIRED, model.state.value!!.error)
        model.title("自习")
        assertNull(model.state.value!!.error)
        model.save()
        assertEquals(EventEditorError.DURATION_INVALID, model.state.value!!.error)
        assertTrue(repository.writes.isEmpty())
    }

    @Test fun `wheel values calculate end and zero duration cannot save`() = runTest {
        model.create(date, SchoolEnvironment.calendar.slots[15])
        model.title(" 自习 ")
        model.duration(0, 0)
        model.save()
        assertTrue(repository.writes.isEmpty())
        model.duration(1, 20)
        assertEquals(date.atTime(22, 35), model.state.value!!.event.end)
        model.save()
        runCurrent()
        assertEquals("自习", repository.writes.single().first.title)
        assertNull(model.state.value)
    }

    @Test fun `conflicts need explicit confirmation and editing resets it`() = runTest {
        model.create(date, SchoolEnvironment.calendar.slots[15])
        model.title("自习")
        val event = model.state.value!!.event
        val conflicts = listOf(ScheduleConflict("other", "原有安排", event.start, event.end))
        repository.saveResult = EventSaveResult.Conflicts(conflicts)
        model.save()
        runCurrent()
        assertEquals(conflicts, model.state.value!!.conflicts)
        model.duration(1, 0)
        assertTrue(model.state.value!!.conflicts.isEmpty())
        model.save(true)
        runCurrent()
        assertTrue(repository.writes.last().second.isEmpty())
        repository.saveResult = EventSaveResult.Saved
        model.save(true)
        runCurrent()
        assertEquals(conflicts, repository.writes.last().second)
        assertNull(model.state.value)
    }

    @Test fun `busy save blocks duplicate requests dismissal and draft replacement`() = runTest {
        model.create(date, SchoolEnvironment.calendar.slots[15])
        model.title("自习")
        repository.saveGate = CompletableDeferred()
        model.save()
        runCurrent()
        val old = model.state.value!!.event
        model.save(); model.dismiss(); model.title("被阻止"); model.start(date.plusDays(1).atTime(8, 0))
        model.create(date.plusDays(1), SchoolEnvironment.calendar.slots[0])
        runCurrent()
        assertEquals(1, repository.writes.size)
        assertEquals(old, model.state.value!!.event)
        repository.saveGate!!.complete(Unit)
        runCurrent()
        assertNull(model.state.value)
    }

    @Test fun `failed save preserves draft and deleting uses original revision`() = runTest {
        model.create(date, SchoolEnvironment.calendar.slots[15])
        model.title("自习")
        repository.saveResult = EventSaveResult.Failed
        model.save()
        runCurrent()
        assertNotNull(model.state.value!!.error)
        val saved = model.state.value!!.event.copy(revision = 3)
        model.edit(saved)
        model.delete()
        runCurrent()
        assertEquals(listOf(saved.id to 3L), repository.deletions)
        assertNull(model.state.value)
    }

    @Test fun `changing start preserves identity revision and duration and recalculates overnight end`() {
        model.create(date, SchoolEnvironment.calendar.slots[15])
        val original = model.state.value!!.event.copy(title = "自习", revision = 3)
        model.edit(original)
        val moved = date.plusDays(1).atTime(23, 50)
        model.start(moved)
        assertEquals(original.copy(start = moved), model.state.value!!.event)
        assertEquals(date.plusDays(2).atTime(0, 35), model.state.value!!.event.end)
        listOf(moved.plusSeconds(1), moved.plusNanos(1), LocalDateTime.parse("1969-12-31T23:59"),
            LocalDateTime.parse("9999-01-01T00:00")).forEach { model.start(it) }
        assertEquals(moved, model.state.value!!.event.start)
    }

    @Test fun `unchanged start preserves current warning while a moved start requires new conflict review`() = runTest {
        model.create(date, SchoolEnvironment.calendar.slots[15]); model.title("自习")
        val event = model.state.value!!.event
        val warning = ScheduleConflict("old", "原有安排", event.start, event.end)
        repository.saveResult = EventSaveResult.Conflicts(listOf(warning))
        model.save(); runCurrent()
        model.start(event.start)
        assertEquals(listOf(warning), model.state.value!!.conflicts)
        model.start(event.start.plusWeeks(1))
        assertTrue(model.state.value!!.conflicts.isEmpty())
        model.save(true); runCurrent()
        assertTrue(repository.writes.last().second.isEmpty())
        assertEquals(event.start.plusWeeks(1), repository.writes.last().first.start)
    }

    @Test fun `navigation follows saved date only after a successful write and failed move retains draft`() = runTest {
        val dates = mutableListOf<LocalDate>()
        val dated = EventEditorViewModel(repository).also { models.put("dated", it) }
        val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            dated.savedDates.collect { dates += it }
        }
        dated.create(date, SchoolEnvironment.calendar.slots[15]); dated.title("自习")
        dated.start(date.plusWeeks(1).atTime(7, 20))
        repository.saveResult = EventSaveResult.Failed
        dated.save(); runCurrent()
        assertTrue(dates.isEmpty())
        assertEquals(date.plusWeeks(1).atTime(7, 20), dated.state.value!!.event.start)
        repository.saveResult = EventSaveResult.Saved
        repository.saveGate = CompletableDeferred()
        dated.save(); runCurrent()
        assertTrue(dates.isEmpty())
        repository.saveGate!!.complete(Unit); runCurrent()
        assertEquals(listOf(date.plusWeeks(1)), dates)
        assertNull(dated.state.value)
        collector.cancel()
    }

    @Test fun `unknown start blocks event confirmation but permits saving an incomplete draft`() = runTest {
        model.create(date, SchoolEnvironment.calendar.slots.first()); model.title("补充事项")
        val event = model.state.value!!.event
        model.edit(event, startConfirmed = false)
        model.save(); runCurrent()
        assertEquals(EventEditorError.START_REQUIRED, model.state.value!!.error)
        assertTrue(repository.writes.isEmpty())
        model.edit(event, startConfirmed = false, allowIncompleteTime = true)
        model.save(); runCurrent()
        assertEquals(1, repository.writes.size)
    }
    @Test fun `explicitly accepting placeholder time makes it known`() = runTest {
        model.create(date, SchoolEnvironment.calendar.slots.first()); model.title("确认事项")
        val event = model.state.value!!.event
        model.edit(event, startConfirmed = false)
        model.start(event.start)
        assertTrue(model.state.value!!.startConfirmed)
        model.save(); runCurrent()
        assertEquals(1, repository.writes.size)
    }
}
