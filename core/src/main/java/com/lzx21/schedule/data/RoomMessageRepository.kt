package com.lzx21.schedule.data

import androidx.room.withTransaction
import com.lzx21.schedule.domain.messageimport.*
import com.lzx21.schedule.domain.model.*
import com.lzx21.schedule.domain.repository.*
import com.lzx21.schedule.domain.time.EventRules
import java.security.MessageDigest
import java.time.*
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*

class RoomMessageRepository(private val database: TimetableDatabase, private val events: EventRepository,
    private val clock: Clock = Clock.systemUTC()) : MessageRepository {
    private val dao = database.messageDao()
    fun pendingCount(): Flow<Int> = dao.pendingCount().catch { emit(0) }
    override fun observe(): Flow<MessageInbox> = combine(dao.batches(), dao.drafts()) { batches, drafts ->
        MessageInbox(batches.map { it.model() }, drafts.map { it.model() })
    }.catch { emit(MessageInbox(available = false)) }
    override suspend fun prepare(input: MessageInput, defaultDuration: Int): MessageBatch = database.withTransaction {
        require(input.isValid() && defaultDuration in 1..EventRules.MAX_DURATION)
        val hash = fingerprint(input)
        val previous = dao.byFingerprint(hash)
        if (previous?.phase == AnalysisPhase.READY.name) return@withTransaction previous.model()
        val batch = (previous ?: newBatch(input, hash, defaultDuration, MessageSource.PASTE)).processing()
        dao.batch(batch); batch.model()
    }
    suspend fun enqueue(input: MessageInput, source: MessageSource, defaultDuration: Int, since: Long, dailyLimit: Int): Boolean =
        database.withTransaction {
            val hash = fingerprint(input)
            if (dao.byFingerprint(hash) != null || dao.capturedSince(since) >= dailyLimit) return@withTransaction false
            dao.batch(newBatch(input, hash, defaultDuration, source))
            true
        }

    suspend fun queued(sources: Set<MessageSource>) = dao.queued(sources.map { it.name }).map { it.model() }

    suspend fun beginQueued(id: String): MessageBatch? = database.withTransaction {
        val row = dao.batch(id)?.takeIf { it.phase == AnalysisPhase.QUEUED.name } ?: return@withTransaction null
        val batch = row.processing()
        dao.batch(batch)
        batch.model()
    }

    suspend fun draftsFor(id: String) = dao.draftsFor(id).map { it.model() }
    suspend fun pruneCaptured(cutoff: Long) = dao.pruneCaptured(cutoff)
    suspend fun hasCaptured(): Boolean = dao.hasCaptured()

    private fun fingerprint(input: MessageInput) = MessageDigest.getInstance("SHA-256")
        .digest((input.date.toString() + "\n" + input.text.trim()).toByteArray())
        .joinToString("") { "%02x".format(it) }

    private fun newBatch(input: MessageInput, hash: String, defaultDuration: Int, source: MessageSource) =
        MessageBatchEntity(UUID.randomUUID().toString(), hash, input.text.trim(), input.date.toString(),
            clock.millis(), AnalysisPhase.QUEUED.name, 0, defaultDuration, null, source.name)

    private fun MessageBatchEntity.processing() = copy(phase = AnalysisPhase.PROCESSING.name, attempt = attempt + 1, error = null)
    override suspend fun finish(batch: MessageBatch, events: List<EventSuggestion>): Boolean = database.withTransaction {
        val current = dao.batch(batch.id) ?: return@withTransaction false
        if (current.attempt != batch.attempt || current.phase != AnalysisPhase.PROCESSING.name) return@withTransaction false
        val drafts = events.mapIndexed { index, value ->
            val issues = buildSet {
                if (value.start == null) add(DraftIssue.MISSING_TIME)
                if (value.duration == null) add(DraftIssue.DEFAULT_DURATION)
                if (value.duration != null && value.duration !in 1..EventRules.MAX_DURATION) add(DraftIssue.UNSUPPORTED_DURATION)
                if (value.kind == SuggestionKind.DEADLINE) add(DraftIssue.DEADLINE)
            }
            MessageDraftEntity("${batch.id}:$index", batch.id, value.title, value.location, value.start?.toString(),
                value.duration?.takeIf { it in 1..EventRules.MAX_DURATION } ?: batch.defaultDuration,
                value.evidence, value.kind.name, issues.joinToString("|") { it.name }, 0, null, false,
                value.deadline?.date?.toString(), value.deadline?.time.minuteOfDay())
        }
        dao.drafts(drafts)
        dao.batch(current.copy(phase = AnalysisPhase.READY.name, error = null)); true
    }
    override suspend fun fail(batch: MessageBatch, issue: AiIssue) {
        database.withTransaction {
            val current = dao.batch(batch.id) ?: return@withTransaction
            if (current.attempt == batch.attempt && current.phase == AnalysisPhase.PROCESSING.name)
                dao.batch(current.copy(phase = AnalysisPhase.FAILED.name, error = issue.name))
        }
    }
    override suspend fun edit(id: String, event: PersonalEvent, startKnown: Boolean): EventSaveResult = guarded {
        val draft = dao.draft(id) ?: return@guarded EventSaveResult.Stale
        if (draft.savedEventId != null || draft.ignored || draft.revision != event.revision || event.id != "message:$id") return@guarded EventSaveResult.Stale
        if (!EventRules.isValid(event)) return@guarded EventSaveResult.Invalid
        dao.draft(draft.copy(title = event.title, location = event.location, start = event.start.takeIf { startKnown }?.toString(),
            duration = event.durationMinutes, issues = if (startKnown) "" else DraftIssue.MISSING_TIME.name, revision = draft.revision + 1))
        EventSaveResult.Saved
    }
    override suspend fun confirm(id: String, event: PersonalEvent, conflicts: List<ScheduleConflict>): EventSaveResult = guarded {
        val draft = dao.draft(id) ?: return@guarded EventSaveResult.Stale
        // Receipt and event share one Room transaction. Never recreate a user-deleted event on retry.
        if (draft.ignored || event.id != "message:$id") return@guarded EventSaveResult.Stale
        if (draft.savedEventId != null) {
            val samePayload = draft.savedEventId == event.id &&
                event.title == draft.title &&
                event.location == draft.location &&
                event.start.toString() == draft.start &&
                event.durationMinutes == draft.duration &&
                !event.repeat.active &&
                (event.revision == draft.revision || event.revision == draft.revision - 1L)
            return@guarded if (samePayload) EventSaveResult.Saved else EventSaveResult.Stale
        }
        if (draft.revision != event.revision) return@guarded EventSaveResult.Stale
        val result = events.save(event.copy(revision = 0), conflicts)
        if (result == EventSaveResult.Saved) dao.draft(draft.copy(savedEventId = event.id, title = event.title,
            location = event.location, start = event.start.toString(), duration = event.durationMinutes, issues = "", revision = draft.revision + 1))
        result
    }
    private suspend fun guarded(block: suspend () -> EventSaveResult): EventSaveResult = try { database.withTransaction { block() } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { EventSaveResult.Failed }
    override suspend fun ignore(id: String, revision: Long) { database.withTransaction {
        val item = dao.draft(id) ?: return@withTransaction
        if (item.revision == revision && item.savedEventId == null) dao.draft(item.copy(ignored = true, revision = revision + 1))
    } }
    override suspend fun savedEvent(id: String): PersonalEvent? = dao.draft(id)?.savedEventId?.let { database.personalEventDao().find(it)?.event() }
    override suspend fun dismissBatch(id: String) = dao.dismiss(id)
    override suspend fun clear() { database.withTransaction { dao.clear() } }
    private fun MessageBatchEntity.model() = MessageBatch(id, text, LocalDate.parse(baseDate), createdAt,
        AnalysisPhase.valueOf(phase), attempt, defaultDuration, error?.let(AiIssue::valueOf), MessageSource.valueOf(source))
    private fun MessageDraftEntity.model() = MessageDraft(id, batchId, title, location, start?.let(LocalDateTime::parse), duration,
        evidence, SuggestionKind.valueOf(kind), issues.split('|').filter { it.isNotEmpty() }.map(DraftIssue::valueOf).toSet(),
        revision, savedEventId, ignored, deadlineAt(deadlineDate, deadlineMinute))
}
