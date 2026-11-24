package com.lzx21.schedule

import com.lzx21.schedule.domain.model.*
import com.lzx21.schedule.domain.repository.*
import kotlinx.coroutines.flow.MutableStateFlow

class FakeSettingsRepository : SettingsRepository {
    override val state = MutableStateFlow(AppSettings())
    override val refreshStatus = MutableStateFlow(RefreshStatus())
    var result = SettingsSaveResult.SAVED
    override suspend fun current() = state.value
    override suspend fun save(settings: AppSettings): SettingsSaveResult {
        if (result == SettingsSaveResult.SAVED) state.value = settings.copy(revision = settings.revision + 1)
        return result
    }
    override suspend fun recordRefresh(settings: AppSettings, outcome: RefreshOutcome, at: Long): Boolean {
        if (settings != current()) return false
        refreshStatus.value = RefreshStatus(settings.semester.id, outcome, at,
            if (outcome in setOf(RefreshOutcome.UNCHANGED, RefreshOutcome.UPDATED)) at else refreshStatus.value.succeededAt)
        return true
    }
}
