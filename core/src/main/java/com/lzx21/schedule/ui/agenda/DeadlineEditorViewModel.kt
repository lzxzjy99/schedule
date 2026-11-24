package com.lzx21.schedule.ui.agenda

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lzx21.schedule.data.DeadlineWrite
import com.lzx21.schedule.data.RoomDeadlineRepository
import com.lzx21.schedule.domain.messageimport.MessageDraft
import com.lzx21.schedule.domain.model.DeadlineAt
import com.lzx21.schedule.domain.model.DeadlineTask
import com.lzx21.schedule.domain.time.EventRules
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

sealed interface DeadlineRead {
    data object Loading : DeadlineRead
    data object Failed : DeadlineRead
    data class Ready(val tasks: List<DeadlineTask>) : DeadlineRead
}

data class DeadlineEdit(
    val task: DeadlineTask,
    val dateChosen: Boolean = true,
    val message: MessageDraft? = null,
    val busy: Boolean = false,
    val error: String? = null,
)

class DeadlineEditorViewModel(private val repository: RoomDeadlineRepository) : ViewModel() {
    private val editing = MutableStateFlow<DeadlineEdit?>(null)
    val editor = editing.asStateFlow()
    private val feedback = MutableStateFlow<String?>(null)
    val notice = feedback.asStateFlow()
    private var openJob: Job? = null
    private var openToken = 0L
    val tasks = repository.observe().map<List<DeadlineTask>, DeadlineRead> { DeadlineRead.Ready(it) }
        .catch { emit(DeadlineRead.Failed) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DeadlineRead.Loading)

    fun create(date: LocalDate) = edit(DeadlineTask(UUID.randomUUID().toString(), "", DeadlineAt(date)))

    fun edit(task: DeadlineTask) {
        if (editing.value?.busy != true) {
            openJob?.cancel()
            openToken++
            editing.value = DeadlineEdit(task)
        }
    }

    fun open(draft: MessageDraft, fallback: LocalDate) {
        if (editing.value?.busy == true) return
        openJob?.cancel()
        val token = ++openToken
        val saved = draft.savedEventId
        if (saved != null) {
            openJob = viewModelScope.launch {
                try {
                    val found = repository.find(saved)
                    if (token != openToken || editing.value?.busy == true) return@launch
                    found?.let { editing.value = DeadlineEdit(it) } ?: run { feedback.value = "这条待办已删除" }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (token == openToken) feedback.value = "暂时无法读取待办"
                }
            }
        } else {
            val task = DeadlineTask("deadline:${draft.id}", draft.title, draft.deadline ?: DeadlineAt(fallback))
            editing.value = DeadlineEdit(task, dateChosen = draft.deadline != null, message = draft)
        }
    }

    fun dismiss() {
        if (editing.value?.busy != true) {
            openJob?.cancel()
            openToken++
            editing.value = null
        }
    }
    fun consumeNotice() { feedback.value = null }
    fun title(value: String) = change { it.copy(task = it.task.copy(title = value.take(EventRules.MAX_TITLE))) }
    fun date(value: LocalDate) = change { it.copy(task = it.task.copy(due = it.task.due.copy(date = value)), dateChosen = true) }
    fun time(value: LocalTime?) = change { it.copy(task = it.task.copy(due = it.task.due.copy(time = value))) }

    private fun change(update: (DeadlineEdit) -> DeadlineEdit) {
        val current = editing.value ?: return
        if (!current.busy) editing.value = update(current).copy(error = null)
    }

    fun save() = submit("待办已保存") { current ->
        repository.save(current.task.copy(title = current.task.title.trim()), current.message?.id, current.message?.revision ?: 0)
    }

    fun delete() = submit("待办已删除") { current -> repository.delete(current.task) }

    fun toggle(task: DeadlineTask, done: Boolean) {
        viewModelScope.launch {
            val outcome = repository.save(task.copy(done = done))
            if (outcome != DeadlineWrite.SAVED) feedback.value = error(outcome)
        }
    }

    private fun submit(success: String, write: suspend (DeadlineEdit) -> DeadlineWrite) {
        val current = editing.value ?: return
        if (current.busy || !current.dateChosen) return
        editing.value = current.copy(busy = true, error = null)
        viewModelScope.launch {
            val outcome = write(current)
            if (outcome == DeadlineWrite.SAVED) {
                editing.value = null
                feedback.value = success
            } else editing.value = current.copy(error = error(outcome))
        }
    }

    private fun error(write: DeadlineWrite) = when (write) {
        DeadlineWrite.INVALID -> "请检查待办标题和截止日期"
        DeadlineWrite.STALE -> "这条记录已变更，请重新打开"
        else -> "操作失败，请重试"
    }
}
