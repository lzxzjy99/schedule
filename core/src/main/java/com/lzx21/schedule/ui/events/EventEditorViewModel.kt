package com.lzx21.schedule.ui.events

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.model.EventRepeat
import com.lzx21.schedule.domain.model.occurrences
import com.lzx21.schedule.domain.model.ScheduleConflict
import com.lzx21.schedule.domain.repository.EventDeleteResult
import com.lzx21.schedule.domain.repository.EventRepository
import com.lzx21.schedule.domain.repository.EventSaveResult
import com.lzx21.schedule.domain.time.EventRules
import com.lzx21.schedule.domain.time.EventIssue
import com.lzx21.schedule.domain.time.TimeSlot
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

enum class EventEditorError { START_REQUIRED, TITLE_REQUIRED, DURATION_INVALID, REPEAT_INVALID, INVALID, STALE, SAVE_FAILED, DELETE_FAILED }

data class EventEditorState(
    val event: PersonalEvent,
    val startConfirmed: Boolean = true,
    val allowIncompleteTime: Boolean = false,
    val busy: Boolean = false,
    val conflicts: List<ScheduleConflict> = emptyList(),
    val error: EventEditorError? = null,
    val openedOccurrence: LocalDateTime? = null,
)

class EventEditorViewModel(private val repository: EventRepository) : ViewModel() {
    private val savedDatesChannel = kotlinx.coroutines.channels.Channel<LocalDate>(kotlinx.coroutines.channels.Channel.BUFFERED)
    val savedDates: kotlinx.coroutines.flow.Flow<LocalDate> = savedDatesChannel.receiveAsFlow()
    private val mutableState = MutableStateFlow<EventEditorState?>(null)
    val state = mutableState.asStateFlow()

    fun create(date: LocalDate, slot: TimeSlot) {
        createAt(date.atTime(slot.start), Duration.between(slot.start, slot.end).toMinutes().toInt())
    }

    fun createAt(start: LocalDateTime, durationMinutes: Int) {
        if (state.value?.busy == true) return
        mutableState.value = EventEditorState(PersonalEvent(UUID.randomUUID().toString(), "", "", start, durationMinutes))
    }

    fun edit(event: PersonalEvent, startConfirmed: Boolean = true, allowIncompleteTime: Boolean = false) {
        if (state.value?.busy != true) mutableState.value = EventEditorState(event.series(), startConfirmed, allowIncompleteTime,
            openedOccurrence = event.start.takeIf { event.seriesStart != null })
    }

    fun dismiss() { if (state.value?.busy != true) mutableState.value = null }
    fun title(value: String) = change { it.copy(title = value.take(EventRules.MAX_TITLE)) }
    fun location(value: String) = change { it.copy(location = value.take(EventRules.MAX_LOCATION)) }
    fun repeat(value: EventRepeat) = change { it.copy(repeat = value) }
    fun start(value: LocalDateTime) {
        if (EventRules.isValidStart(value)) {
            change { it.copy(start = value) }
            mutableState.value?.takeIf { !it.busy }?.let { mutableState.value = it.copy(startConfirmed = true, error = null) }
        }
    }
    fun duration(hours: Int, minutes: Int) {
        if (hours !in 0..23 || minutes !in 0..59) return
        change { it.copy(durationMinutes = hours * 60 + minutes) }
    }

    private fun change(update: (PersonalEvent) -> PersonalEvent) {
        val current = state.value ?: return
        if (!current.busy) {
            val updated = update(current.event)
            if (updated != current.event) mutableState.value = current.copy(event = updated, conflicts = emptyList(), error = null)
        }
    }

    fun save(confirmConflicts: Boolean = false) {
        val current = state.value ?: return
        if (current.busy) return
        if (!current.startConfirmed && !current.allowIncompleteTime) {
            mutableState.value = current.copy(error = EventEditorError.START_REQUIRED)
            return
        }
        val event = current.event.copy(title = current.event.title.trim(), location = current.event.location.trim())
        val issue = EventRules.validationIssue(event)
        if (issue != null) {
            mutableState.value = current.copy(error = when {
                issue == EventIssue.TITLE && event.title.isBlank() -> EventEditorError.TITLE_REQUIRED
                issue == EventIssue.DURATION -> EventEditorError.DURATION_INVALID
                issue == EventIssue.REPEAT -> EventEditorError.REPEAT_INVALID
                else -> EventEditorError.INVALID
            })
            return
        }
        mutableState.value = current.copy(busy = true, error = null)
        viewModelScope.launch {
            val result = repository.save(event, if (confirmConflicts) current.conflicts else emptyList())
            mutableState.value = when (result) {
                EventSaveResult.Saved -> {
                    val shown = current.openedOccurrence?.takeIf { occurrence ->
                        event.repeat.active && event.occurrences().any { it.start.toLocalDate() == occurrence.toLocalDate() }
                    } ?: event.start
                    savedDatesChannel.trySend(shown.toLocalDate())
                    null
                }
                is EventSaveResult.Conflicts -> current.copy(conflicts = result.items)
                EventSaveResult.Stale -> current.copy(error = EventEditorError.STALE)
                EventSaveResult.Invalid -> current.copy(error = EventEditorError.INVALID)
                EventSaveResult.Failed -> current.copy(error = EventEditorError.SAVE_FAILED)
            }
        }
    }

    fun delete() {
        val current = state.value ?: return
        if (current.busy || current.event.revision == 0L) return
        mutableState.value = current.copy(busy = true, error = null)
        viewModelScope.launch {
            mutableState.value = when (repository.delete(current.event.id, current.event.revision)) {
                EventDeleteResult.DELETED -> null
                EventDeleteResult.STALE -> current.copy(error = EventEditorError.STALE)
                EventDeleteResult.FAILED -> current.copy(error = EventEditorError.DELETE_FAILED)
            }
        }
    }
}
