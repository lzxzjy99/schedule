package com.lzx21.schedule

import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.model.ScheduleConflict
import com.lzx21.schedule.domain.repository.EventDeleteResult
import com.lzx21.schedule.domain.repository.EventRead
import com.lzx21.schedule.domain.repository.EventRepository
import com.lzx21.schedule.domain.repository.EventSaveResult
import com.lzx21.schedule.domain.time.EventRules
import java.time.LocalDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

class FakeEventRepository : EventRepository {
    val state = MutableStateFlow<EventRead>(EventRead.Ready(emptyList()))
    var saveResult: EventSaveResult = EventSaveResult.Saved
    var deleteResult = EventDeleteResult.DELETED
    var saveGate: CompletableDeferred<Unit>? = null
    val writes = mutableListOf<Pair<PersonalEvent, List<ScheduleConflict>>>()
    val deletions = mutableListOf<Pair<String, Long>>()
    override fun observeRange(start: LocalDateTime, end: LocalDateTime) = state.map { read ->
        if (read is EventRead.Ready) EventRead.Ready(read.events.filter { EventRules.overlaps(start, end, it.start, it.end) }) else read
    }
    override suspend fun save(event: PersonalEvent, confirmedConflicts: List<ScheduleConflict>): EventSaveResult {
        writes += event to confirmedConflicts
        saveGate?.await()
        return saveResult
    }
    override suspend fun delete(id: String, expectedRevision: Long): EventDeleteResult {
        deletions += id to expectedRevision
        return deleteResult
    }
}
