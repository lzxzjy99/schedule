package com.lzx21.schedule.ui.home

import androidx.lifecycle.ViewModelStore
import com.lzx21.schedule.FakeTimetableRepository
import com.lzx21.schedule.FakeEventRepository
import com.lzx21.schedule.FakeSettingsRepository
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.repository.EventRead
import java.time.LocalDateTime
import com.lzx21.schedule.coursePlan
import com.lzx21.schedule.courseText
import com.lzx21.schedule.domain.model.SavedTimetable
import com.lzx21.schedule.domain.repository.TimetableRead
import com.lzx21.schedule.domain.time.SchoolEnvironment
import java.time.Clock
import java.time.Instant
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TimetableViewModelTest {
    private val models = ViewModelStore()
    private val clock = Clock.fixed(Instant.parse("2026-10-20T00:00:00Z"), SchoolEnvironment.calendar.zone)
    @Before fun setup() { Dispatchers.setMain(StandardTestDispatcher()) }
    @After fun cleanup() { models.clear(); Dispatchers.resetMain() }

    @Test fun `current week uses confirmed anchor and switching filters actual schedules`() = runTest {
        val repository = FakeTimetableRepository()
        val plan = coursePlan(courseText(schedule = "5周,星期一,第3节-第4节,F202"))
        repository.state.value = TimetableRead.Ready(SavedTimetable(SchoolEnvironment.calendar.semester, plan.courses, plan.meetings, 1))
        val model = TimetableViewModel(repository, FakeEventRepository(), FakeSettingsRepository(), clock).also { models.put("home", it) }
        runCurrent()
        assertEquals(5, model.state.value.week)
        assertEquals(1, model.state.value.occurrences.size)
        model.moveWeek(1)
        assertTrue(model.state.value.occurrences.isEmpty())
        model.returnToCurrentWeek()
        assertEquals(1, model.state.value.occurrences.size)
        assertEquals(5, model.state.value.week)
    }

    @Test fun `unavailable storage is visible rather than shown as empty timetable`() = runTest {
        val repository = FakeTimetableRepository().apply { state.value = TimetableRead.Unavailable }
        val model = TimetableViewModel(repository, FakeEventRepository(), FakeSettingsRepository(), clock).also { models.put("home", it) }
        runCurrent()
        assertTrue(model.state.value.unavailable)
        assertFalse(model.state.value.loading)
        repository.state.value = TimetableRead.Ready(null)
        runCurrent()
        assertFalse(model.state.value.unavailable)
    }

    @Test fun `week navigation cannot leave supported range`() = runTest {
        val model = TimetableViewModel(FakeTimetableRepository(), FakeEventRepository(), FakeSettingsRepository(), clock).also { models.put("home", it) }
        runCurrent()
        model.moveWeek(-4)
        assertEquals(1, model.state.value.week)
        model.moveWeek(-1)
        assertEquals(1, model.state.value.week)
        model.moveWeek(59)
        assertEquals(60, model.state.value.week)
        model.moveWeek(1)
        assertEquals(60, model.state.value.week)
    }

    @Test fun `events span week boundaries and storage errors remain visible`() = runTest {
        val events = FakeEventRepository()
        val crossing = PersonalEvent("cross", "跨周日程", "", LocalDateTime.parse("2026-10-18T22:15"), 600, 1)
        val next = crossing.copy(id = "next", start = crossing.start.plusWeeks(1))
        events.state.value = EventRead.Ready(listOf(crossing, next))
        val model = TimetableViewModel(FakeTimetableRepository(), events, FakeSettingsRepository(), clock).also { models.put("home", it) }
        runCurrent()
        assertEquals(listOf(crossing, next), model.state.value.events)
        assertFalse(model.state.value.eventsLoading)
        model.moveWeek(1)
        runCurrent()
        assertEquals(listOf(next), model.state.value.events)
        events.state.value = EventRead.Unavailable
        runCurrent()
        assertTrue(model.state.value.eventsUnavailable)
        events.state.value = EventRead.Ready(emptyList())
        model.retry()
        runCurrent()
        assertFalse(model.state.value.eventsUnavailable)
        assertTrue(model.state.value.events.isEmpty())
    }

    @Test fun `custom calendar controls current week return while preset edits preserve browsing week`() = runTest {
        val settings = FakeSettingsRepository()
        settings.state.value = settings.state.value.copy(weekOneMonday = java.time.LocalDate.of(2026, 9, 28))
        val model = TimetableViewModel(FakeTimetableRepository(), FakeEventRepository(), settings, clock).also { models.put("home", it) }
        runCurrent()
        assertEquals(4, model.state.value.week)
        model.moveWeek(1)
        settings.state.value = settings.state.value.copy(eventPresets = listOf("新预设"), revision = 1)
        runCurrent()
        assertEquals(5, model.state.value.week)
        assertEquals(listOf("新预设"), model.state.value.settings.eventPresets)
        model.returnToCurrentWeek()
        runCurrent()
        assertEquals(4, model.state.value.week)
    }

    @Test fun `saved date navigation uses active calendar and does not reset the same week or leave supported range`() = runTest {
        val settings = FakeSettingsRepository()
        settings.state.value = settings.state.value.copy(weekOneMonday = java.time.LocalDate.of(2026, 9, 28))
        val model = TimetableViewModel(FakeTimetableRepository(), FakeEventRepository(), settings, clock).also { models.put("home", it) }
        runCurrent()
        model.showDate(java.time.LocalDate.of(2026, 10, 26)); runCurrent()
        assertEquals(5, model.state.value.week)
        assertFalse(model.state.value.eventsLoading)
        model.showDate(java.time.LocalDate.of(2026, 10, 27))
        assertFalse(model.state.value.eventsLoading)
        model.showDate(settings.state.value.weekOneMonday.plusWeeks(60)); runCurrent()
        assertEquals(5, model.state.value.week)
    }
}
