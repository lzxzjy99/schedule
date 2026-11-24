package com.lzx21.schedule.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lzx21.schedule.domain.model.CourseOccurrence
import com.lzx21.schedule.domain.model.SavedTimetable
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.repository.EventRepository
import com.lzx21.schedule.domain.repository.EventRead
import com.lzx21.schedule.domain.repository.SettingsRepository
import com.lzx21.schedule.domain.model.AppSettings
import com.lzx21.schedule.domain.repository.TimetableRead
import com.lzx21.schedule.domain.repository.TimetableRepository
import com.lzx21.schedule.domain.time.SchoolEnvironment
import java.time.Clock
import java.time.LocalDate
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

data class TimetableUiState(
    val loading: Boolean = true,
    val unavailable: Boolean = false,
    val saved: SavedTimetable? = null,
    val week: Int = 1,
    val occurrences: List<CourseOccurrence> = emptyList(),
    val events: List<PersonalEvent> = emptyList(),
    val eventsLoading: Boolean = true,
    val eventsUnavailable: Boolean = false,
    val settings: AppSettings = AppSettings(),
)

class TimetableViewModel(
    private val repository: TimetableRepository,
    private val eventRepository: EventRepository,
    private val settingsRepository: SettingsRepository,
    private val clock: Clock = Clock.system(SchoolEnvironment.calendar.zone),
) : ViewModel() {
    private val mutableState = MutableStateFlow(TimetableUiState(week = currentWeek()))
    val state = mutableState.asStateFlow()
    private var reader: Job? = null
    private var eventReader: Job? = null

    init { retry() }

    fun retry() {
        reader?.cancel()
        reader = viewModelScope.launch {
            combine(repository.state, settingsRepository.state) { read, settings -> read to settings }
                .catch { mutableState.update { it.copy(loading = false, unavailable = true) } }
                .collect { (read, settings) ->
                val changed = state.value.settings.semester != settings.semester
                mutableState.update { old -> when (read) {
                    TimetableRead.Loading -> old.copy(loading = true, unavailable = false)
                    TimetableRead.Unavailable -> old.copy(loading = false, unavailable = true)
                    is TimetableRead.Ready -> {
                        val week = if (changed) currentWeek(settings) else old.week
                        val saved = read.value?.takeIf { it.semester == settings.semester }
                        old.copy(loading = read.value != null && saved == null, unavailable = false, saved = saved, week = week,
                            settings = settings, occurrences = saved?.let { SchoolEnvironment.calendar.occurrences(it, week) }.orEmpty())
                    }
                } }
                if (changed && read is TimetableRead.Ready) observeEvents()
            }
        }
        observeEvents()
    }

    fun moveWeek(delta: Int) = selectWeek(state.value.week + delta)
    fun returnToCurrentWeek() = selectWeek(currentWeek(state.value.settings))
    fun showDate(date: LocalDate) {
        val week = SchoolEnvironment.calendar.weekOf(date, state.value.settings.semester)
        if (week != state.value.week) selectWeek(week)
    }

    private fun selectWeek(week: Int) {
        if (week !in 1..SchoolEnvironment.calendar.MAX_SUPPORTED_WEEK) return
        mutableState.update { it.copy(week = week, occurrences = it.saved?.let { saved -> SchoolEnvironment.calendar.occurrences(saved, week) }.orEmpty()) }
        observeEvents()
    }

    private fun observeEvents() {
        eventReader?.cancel()
        val monday = SchoolEnvironment.calendar.monday(state.value.week, state.value.settings.semester)
        mutableState.update { it.copy(events = emptyList(), eventsLoading = true, eventsUnavailable = false) }
        eventReader = viewModelScope.launch {
            eventRepository.observeRange(monday.atStartOfDay(), monday.plusDays(7).atStartOfDay()).collect { read ->
                mutableState.update { old -> when (read) {
                    EventRead.Loading -> old.copy(eventsLoading = true, eventsUnavailable = false)
                    EventRead.Unavailable -> old.copy(eventsLoading = false, eventsUnavailable = true)
                    is EventRead.Ready -> old.copy(eventsLoading = false, eventsUnavailable = false, events = read.events)
                } }
            }
        }
    }

    private fun currentWeek(settings: AppSettings = AppSettings()) = SchoolEnvironment.calendar.weekOf(LocalDate.now(clock), settings.semester).coerceIn(1, SchoolEnvironment.calendar.MAX_SUPPORTED_WEEK)
}
