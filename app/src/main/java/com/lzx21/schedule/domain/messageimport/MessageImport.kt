package com.lzx21.schedule.domain.messageimport

import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.model.DeadlineAt
import com.lzx21.schedule.domain.model.ScheduleConflict
import com.lzx21.schedule.domain.repository.EventSaveResult
import com.lzx21.schedule.domain.time.EventRules
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.flow.Flow

data class MessageInput(val text: String, val date: LocalDate) {
    fun isValid() = text.isNotBlank() && text.length <= MAX_CHARS && date.year in EventRules.MIN_YEAR..EventRules.MAX_YEAR
    companion object { const val MAX_CHARS = 8_000 }
}
enum class AnalysisPhase { QUEUED, PROCESSING, READY, FAILED, DISMISSED;
    val pending get() = this != READY && this != DISMISSED
}
enum class MessageSource(val label: String) { PASTE("粘贴"), WECHAT("微信"), QQ("QQ"), DINGTALK("钉钉") }
enum class AiIssue { KEY_REQUIRED, KEY_UNAVAILABLE, AUTH, RATE_LIMIT, NETWORK, RESPONSE, INPUT, CANCELLED, STORAGE, BUSY }
class AiException(val issue: AiIssue) : Exception(issue.name)
enum class SuggestionKind { EVENT, DEADLINE, TASK }
enum class DraftIssue { MISSING_TIME, DEFAULT_DURATION, DEADLINE, UNSUPPORTED_DURATION }
data class EventSuggestion(val title: String, val location: String, val start: LocalDateTime?,
    val duration: Int?, val evidence: String, val kind: SuggestionKind, val deadline: DeadlineAt? = null)
data class MessageBatch(val id: String, val text: String, val date: LocalDate, val createdAt: Long,
    val phase: AnalysisPhase, val attempt: Long, val defaultDuration: Int, val error: AiIssue?,
    val source: MessageSource = MessageSource.PASTE)
data class MessageDraft(val id: String, val batchId: String, val title: String, val location: String,
    val start: LocalDateTime?, val duration: Int, val evidence: String, val kind: SuggestionKind,
    val issues: Set<DraftIssue>, val revision: Long, val savedEventId: String?, val ignored: Boolean,
    val deadline: DeadlineAt? = null) {
    val savedDeadline get() = savedEventId?.startsWith("deadline:") == true
    fun event(fallback: LocalDate) = PersonalEvent("message:$id", title, location,
        start ?: fallback.atStartOfDay(), duration, revision)
}
data class MessageInbox(val batches: List<MessageBatch> = emptyList(), val drafts: List<MessageDraft> = emptyList(), val available: Boolean = true) {
    val pendingDrafts get() = drafts.filter { it.savedEventId == null && !it.ignored }
    val pendingCount get() = pendingDrafts.size + batches.count { it.phase.pending }
}
interface MessageExtractor { suspend fun extract(input: MessageInput): List<EventSuggestion> }
interface MessageRepository {
    fun observe(): Flow<MessageInbox>
    suspend fun prepare(input: MessageInput, defaultDuration: Int): MessageBatch
    suspend fun finish(batch: MessageBatch, events: List<EventSuggestion>): Boolean
    suspend fun fail(batch: MessageBatch, issue: AiIssue)
    suspend fun edit(id: String, event: PersonalEvent, startKnown: Boolean): EventSaveResult
    suspend fun confirm(id: String, event: PersonalEvent, conflicts: List<ScheduleConflict>): EventSaveResult
    suspend fun ignore(id: String, revision: Long)
    suspend fun dismissBatch(id: String)
    suspend fun savedEvent(id: String): PersonalEvent?
    suspend fun clear()
}
