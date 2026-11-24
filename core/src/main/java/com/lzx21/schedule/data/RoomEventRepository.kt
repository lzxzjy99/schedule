package com.lzx21.schedule.data

import androidx.room.withTransaction
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.model.ScheduleConflict
import com.lzx21.schedule.domain.model.occurrences
import com.lzx21.schedule.domain.repository.EventDeleteResult
import com.lzx21.schedule.domain.repository.EventRead
import com.lzx21.schedule.domain.repository.EventRepository
import com.lzx21.schedule.domain.repository.EventSaveResult
import com.lzx21.schedule.domain.time.EventRules
import java.time.LocalDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

class RoomEventRepository(private val database: TimetableDatabase) : EventRepository {
    private val dao = database.personalEventDao()

    override fun observeRange(start: LocalDateTime, end: LocalDateTime): Flow<EventRead> =
        dao.observeRange(start.epochMinute(), end.epochMinute()).map<List<PersonalEventEntity>, EventRead> { rows ->
            EventRead.Ready(rows.eventsBetween(start, end))
        }.catch { emit(EventRead.Unavailable) }.onStart { emit(EventRead.Loading) }

    override suspend fun save(event: PersonalEvent, confirmedConflicts: List<ScheduleConflict>): EventSaveResult {
        val series = event.series()
        if (!EventRules.isValid(series)) return EventSaveResult.Invalid
        val occurrences = series.occurrences()
        if (!EventRules.isValidStart(occurrences.last().start)) return EventSaveResult.Invalid
        return try {
            database.withTransaction {
                val previous = dao.find(series.id)
                if ((previous?.revision ?: 0) != series.revision) return@withTransaction EventSaveResult.Stale
                val end = occurrences.last().end
                val others = dao.range(series.start.epochMinute(), end.epochMinute())
                    .eventsBetween(series.start, end).filter { it.id != series.id }
                val timetables = database.timetableDao().readAllSchoolTimetables(database.readSettings().semester)
                val conflicts = occurrences.flatMap { occurrence ->
                    val personal = EventRules.conflicts(occurrence, others, null)
                    val school = timetables.flatMap { EventRules.conflicts(occurrence, emptyList(), it) }
                    (personal + school).sortedWith(compareBy({ it.start }, { it.key }))
                }.distinctBy { it.key }
                if (conflicts.isNotEmpty() && conflicts != confirmedConflicts) return@withTransaction EventSaveResult.Conflicts(conflicts)
                dao.save(series.copy(revision = series.revision + 1).entity())
                EventSaveResult.Saved
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { EventSaveResult.Failed }
    }

    private fun List<PersonalEventEntity>.eventsBetween(start: LocalDateTime, end: LocalDateTime) =
        flatMap { it.event().also { event -> check(EventRules.isValid(event)) }.occurrences() }
            .filter { EventRules.overlaps(it.start, it.end, start, end) }
            .sortedWith(compareBy({ it.start }, { it.id }))

    override suspend fun delete(id: String, expectedRevision: Long): EventDeleteResult = try {
        database.withTransaction {
            val previous = dao.find(id)
            if (previous == null || previous.revision != expectedRevision) return@withTransaction EventDeleteResult.STALE
            dao.delete(id)
            EventDeleteResult.DELETED
        }
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { EventDeleteResult.FAILED }
}
