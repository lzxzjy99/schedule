package com.lzx21.schedule.domain.repository

import com.lzx21.schedule.domain.model.AppSettings
import com.lzx21.schedule.domain.model.RefreshOutcome
import com.lzx21.schedule.domain.model.RefreshStatus
import kotlinx.coroutines.flow.Flow

enum class SettingsSaveResult { SAVED, INVALID, STALE, FAILED }
interface SettingsRepository {
    val state: Flow<AppSettings>
    val refreshStatus: Flow<RefreshStatus>
    suspend fun current(): AppSettings
    suspend fun save(settings: AppSettings): SettingsSaveResult
    suspend fun recordRefresh(settings: AppSettings, outcome: RefreshOutcome, at: Long): Boolean
}
