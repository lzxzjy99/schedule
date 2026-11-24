package com.lzx21.schedule.ui.messageimport

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lzx21.schedule.domain.messageimport.*
import com.lzx21.schedule.domain.model.*
import com.lzx21.schedule.domain.repository.*
import com.lzx21.schedule.platform.ai.AiSettings
import com.lzx21.schedule.ui.events.EventEditorViewModel
import java.time.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

enum class DraftEditMode { DRAFT, CONFIRM, SAVED }
class MessageImportViewModel(private val repository: MessageRepository, private val analyzer: AnalyzeMessages,
    private val events: EventRepository, val settings: AiSettings) : ViewModel() {
    val inbox = repository.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MessageInbox())
    val busy = MutableStateFlow(false)
    val opening = MutableStateFlow(false)
    val notice = MutableStateFlow<String?>(null)
    private var analysis: Job? = null
    private var openJob: Job? = null
    private var openToken = 0L
    private var selected: Pair<String, DraftEditMode>? = null
    val mode get() = selected?.second
    var startKnown: () -> Boolean = { true }
    val editorRepository = object : EventRepository {
        override fun observeRange(start: LocalDateTime, end: LocalDateTime) = events.observeRange(start, end)
        override suspend fun save(event: PersonalEvent, confirmedConflicts: List<ScheduleConflict>): EventSaveResult {
            val (id, mode) = selected ?: return EventSaveResult.Stale
            return when (mode) {
                DraftEditMode.DRAFT -> repository.edit(id, event, startKnown())
                DraftEditMode.CONFIRM -> if (!startKnown()) EventSaveResult.Invalid else repository.confirm(id, event, confirmedConflicts)
                DraftEditMode.SAVED -> events.save(event, confirmedConflicts)
            }
        }
        override suspend fun delete(id: String, expectedRevision: Long) =
            if (mode == DraftEditMode.SAVED) events.delete(id, expectedRevision) else EventDeleteResult.FAILED
    }
    fun recognize(input: MessageInput) {
        if (busy.value) return
        cancelOpen()
        analysis = viewModelScope.launch {
            busy.value = true; notice.value = null
            try { analyzer.run(input, settings.defaultDuration); notice.value = "识别完成。若有新日程，请在待处理里核对。" }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { notice.value = aiMessage((failure as? AiException)?.issue ?: AiIssue.STORAGE) }
            finally { busy.value = false }
        }
    }
    fun cancel() { analysis?.cancel(); notice.value = "已取消，消息已保留，可重新识别" }
    fun open(draft: MessageDraft, mode: DraftEditMode, editor: EventEditorViewModel) {
        if (busy.value) return
        openJob?.cancel()
        val token = ++openToken
        openJob = viewModelScope.launch {
            opening.value = true
            try {
                val event = if (mode == DraftEditMode.SAVED) repository.savedEvent(draft.id) else
                    draft.event(inbox.value.batches.first { it.id == draft.batchId }.date)
                if (token != openToken || editor.state.value?.busy == true) return@launch
                if (event == null) { notice.value = "该日程已被删除，重复识别不会重新创建"; return@launch }
                selected = draft.id to mode
                editor.edit(event, mode == DraftEditMode.SAVED || draft.start != null, mode == DraftEditMode.DRAFT)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (token == openToken) notice.value = "无法读取草稿，请重新进入"
            } finally {
                if (token == openToken) opening.value = false
            }
        }
    }
    fun saved() { notice.value = if (mode == DraftEditMode.DRAFT) "草稿已保存" else "日程已保存，提醒沿用日程设置" }
    fun ignore(draft: MessageDraft) {
        cancelOpen()
        viewModelScope.launch {
            try { repository.ignore(draft.id, draft.revision) } catch (_: Exception) { notice.value = "未能忽略，请重试" }
        }
    }
    fun dismiss(batch: MessageBatch) {
        cancelOpen()
        viewModelScope.launch {
            try { repository.dismissBatch(batch.id) }
            catch (_: Exception) { notice.value = "未能忽略，请重试" }
        }
    }
    fun clear() {
        cancelOpen()
        viewModelScope.launch {
            analysis?.cancelAndJoin()
            try { repository.clear(); notice.value = "识别记录已清除，已加入的日程保留" }
            catch (_: Exception) { notice.value = "清除失败，请重试" }
        }
    }
    private fun cancelOpen() {
        openJob?.cancel()
        openToken++
        opening.value = false
    }
}
fun aiMessage(issue: AiIssue): String = when (issue) {
    AiIssue.KEY_REQUIRED -> "请先在 AI 设置中填写 API 密钥"
    AiIssue.KEY_UNAVAILABLE -> "无法读取已保存的密钥，请在 AI 设置中重新填写"
    AiIssue.AUTH -> "API 密钥无效或无权限，请检查 AI 设置"
    AiIssue.RATE_LIMIT -> "AI 服务暂时限流或额度不足，请稍后手动重试"
    AiIssue.NETWORK -> "连接 AI 服务失败，请检查网络后重试"
    AiIssue.RESPONSE -> "AI 返回内容不完整或格式错误，请重试；没有加入任何日程"
    AiIssue.INPUT -> "请输入不超过 8000 字的消息，并检查消息日期"
    AiIssue.CANCELLED -> "识别已取消，可手动重试"
    AiIssue.STORAGE -> "本地保存失败，请重试"
    AiIssue.BUSY -> "已有识别任务正在处理，请稍后再试"
}
