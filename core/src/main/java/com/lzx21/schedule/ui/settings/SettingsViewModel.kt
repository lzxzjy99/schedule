package com.lzx21.schedule.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lzx21.schedule.domain.model.*
import com.lzx21.schedule.domain.repository.*
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class SettingsDraft(val original: AppSettings, val year: String = original.academicYear.toString(),
    val term: Int = original.term, val monday: LocalDate = original.weekOneMonday,
    val presets: String = original.eventPresets.joinToString("\n"), val interval: String = original.refreshMinutes.toString(),
    val remindersEnabled: Boolean = original.remindersEnabled, val reminderMinutes: String = original.reminderMinutes.toString(),
    val eventRemindersEnabled: Boolean = original.eventRemindersEnabled, val eventReminderMinutes: String = original.eventReminderMinutes.toString()) {
    private fun candidate() = original.copy(academicYear = year.toIntOrNull() ?: Int.MIN_VALUE,
        term = term, weekOneMonday = monday,
        eventPresets = presets.lines().map { it.trim() }.filter { it.isNotEmpty() },
        refreshMinutes = interval.toIntOrNull() ?: Int.MIN_VALUE, remindersEnabled = remindersEnabled,
        reminderMinutes = reminderMinutes.toIntOrNull() ?: Int.MIN_VALUE, eventRemindersEnabled = eventRemindersEnabled,
        eventReminderMinutes = eventReminderMinutes.toIntOrNull() ?: Int.MIN_VALUE)
    fun value() = candidate().takeIf { listOf(year, interval, reminderMinutes, eventReminderMinutes).all { value -> value.toIntOrNull() != null } }
    fun validationIssue() = candidate().validationIssue()
}
enum class SettingsMessage { READ_FAILED, STATUS_FAILED, SAVED, SCHEDULE_FAILED, STALE, SAVE_FAILED, READBACK_FAILED, SAVE_FIRST, CHECK_FAILED }

data class SettingsUiState(val draft: SettingsDraft? = null, val dirty: Boolean = false, val busy: Boolean = false,
    val checking: Boolean = false, val status: RefreshStatus = RefreshStatus(), val message: SettingsMessage? = null,
    val validationIssue: SettingsIssue? = null)

class SettingsViewModel(private val repository: SettingsRepository, private val schedule: (AppSettings) -> Boolean) : ViewModel() {
    private val mutable = MutableStateFlow(SettingsUiState())
    val state = mutable.asStateFlow()
    private val refreshChannel = Channel<Unit>(Channel.BUFFERED)
    val refreshRequests: Flow<Unit> = refreshChannel.receiveAsFlow()
    private var editGeneration = 0L
    init {
        viewModelScope.launch {
            repository.state.catch { mutable.update { it.copy(message = SettingsMessage.READ_FAILED) } }.collect { config ->
                mutable.update { if (!it.dirty && !it.busy) it.copy(draft = SettingsDraft(config)) else it }
            }
        }
        viewModelScope.launch {
            repository.refreshStatus.catch { mutable.update { it.copy(message = SettingsMessage.STATUS_FAILED) } }
                .collect { status -> mutable.update { it.copy(status = status) } }
        }
    }
    fun change(update: (SettingsDraft) -> SettingsDraft) {
        val current = state.value
        if (!current.busy && current.draft != null) {
            editGeneration++
            mutable.value = current.copy(draft = update(current.draft), dirty = true, message = null, validationIssue = null)
        }
    }
    fun reload() {
        val generation = editGeneration
        viewModelScope.launch {
            try {
                val config = repository.current()
                mutable.update {
                    if (generation != editGeneration || it.busy) it
                    else it.copy(draft = SettingsDraft(config), dirty = false, message = null, validationIssue = null)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (generation == editGeneration) mutable.update { it.copy(message = SettingsMessage.READ_FAILED) }
            }
        }
    }
    fun save() {
        if (state.value.busy) return
        val draft = state.value.draft ?: return
        val issue = draft.validationIssue()
        if (issue != null) {
            mutable.update { it.copy(validationIssue = issue, message = null) }; return
        }
        val config = draft.value() ?: return
        mutable.update { it.copy(busy = true, message = null, validationIssue = null) }
        viewModelScope.launch {
            try {
            when (repository.save(config)) {
                SettingsSaveResult.SAVED -> {
                    editGeneration++
                    val saved = repository.current()
                    val scheduled = try { schedule(saved) } catch (_: Exception) { false }
                    mutable.update { it.copy(busy = false, dirty = false, draft = SettingsDraft(saved),
                        message = if (scheduled) SettingsMessage.SAVED else SettingsMessage.SCHEDULE_FAILED) }
                }
                SettingsSaveResult.STALE -> mutable.update { it.copy(busy = false, message = SettingsMessage.STALE) }
                else -> mutable.update { it.copy(busy = false, message = SettingsMessage.SAVE_FAILED) }
            }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { mutable.update { it.copy(busy = false, message = SettingsMessage.READBACK_FAILED) } }
        }
    }
    fun checkNow() {
        if (state.value.checking || state.value.busy) return
        if (state.value.dirty) { mutable.update { it.copy(message = SettingsMessage.SAVE_FIRST) }; return }
        mutable.update { it.copy(checking = true, message = null) }
        refreshChannel.trySend(Unit)
    }

    fun finishCheck(failed: Boolean = false) {
        mutable.update {
            it.copy(
                checking = false,
                message = if (failed) SettingsMessage.CHECK_FAILED else it.message,
            )
        }
    }
}
