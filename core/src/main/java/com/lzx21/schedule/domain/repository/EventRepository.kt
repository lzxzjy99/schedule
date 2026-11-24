package com.lzx21.schedule.domain.repository

import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.model.ScheduleConflict
import java.time.LocalDateTime
import kotlinx.coroutines.flow.Flow

sealed interface EventRead {
    data object Loading : EventRead
    data object Unavailable : EventRead
    data class Ready(val events: List<PersonalEvent>) : EventRead
}

sealed interface EventSaveResult {
    data object Saved : EventSaveResult
    data object Invalid : EventSaveResult
    data object Stale : EventSaveResult
    data object Failed : EventSaveResult
    data class Conflicts(val items: List<ScheduleConflict>) : EventSaveResult
}

enum class EventDeleteResult { DELETED, STALE, FAILED }

interface EventRepository {
    fun observeRange(start: LocalDateTime, end: LocalDateTime): Flow<EventRead>
    suspend fun save(event: PersonalEvent, confirmedConflicts: List<ScheduleConflict> = emptyList()): EventSaveResult
    suspend fun delete(id: String, expectedRevision: Long): EventDeleteResult
}
