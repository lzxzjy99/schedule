package com.lzx21.schedule.data

import androidx.room.*
import com.lzx21.schedule.domain.model.AppSettings
import com.lzx21.schedule.domain.model.RefreshOutcome
import com.lzx21.schedule.domain.model.RefreshStatus
import com.lzx21.schedule.domain.repository.SettingsRepository
import com.lzx21.schedule.domain.repository.SettingsSaveResult
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray

@Entity(tableName = "app_settings")
data class SettingsEntity(@PrimaryKey val id: Int = 1, val academicYear: Int, val term: Int,
    val weekOneMonday: String, val eventPresets: String, val refreshMinutes: Int, val revision: Long,
    @ColumnInfo(defaultValue = "1") val remindersEnabled: Boolean = true,
    @ColumnInfo(defaultValue = "30") val reminderMinutes: Int = 30,
    @ColumnInfo(defaultValue = "1") val eventRemindersEnabled: Boolean = true,
    @ColumnInfo(defaultValue = "10") val eventReminderMinutes: Int = 10)

@Entity(tableName = "refresh_status")
data class RefreshStatusEntity(@PrimaryKey val id: Int = 1, val semesterId: String, val outcome: String,
    val attemptedAt: Long?, val succeededAt: Long?)

@Dao
interface SettingsDao {
    @Query("SELECT * FROM app_settings WHERE id = 1") fun observe(): Flow<SettingsEntity?>
    @Query("SELECT * FROM app_settings WHERE id = 1") suspend fun current(): SettingsEntity?
    @Upsert suspend fun save(settings: SettingsEntity)
    @Query("SELECT * FROM refresh_status WHERE id = 1") fun observeRefresh(): Flow<RefreshStatusEntity?>
    @Query("SELECT * FROM refresh_status WHERE id = 1") suspend fun refresh(): RefreshStatusEntity?
    @Upsert suspend fun saveRefresh(status: RefreshStatusEntity)
    @Query("DELETE FROM refresh_status") suspend fun clearRefresh()
}

internal suspend fun TimetableDatabase.readSettings(): AppSettings = settingsDao().current()?.settings() ?: AppSettings()
private fun SettingsEntity.settings(): AppSettings {
    val presets = JSONArray(eventPresets)
    return AppSettings(academicYear, term, LocalDate.parse(weekOneMonday), List(presets.length()) { presets.getString(it) },
        refreshMinutes, revision, remindersEnabled, reminderMinutes, eventRemindersEnabled, eventReminderMinutes).also { check(it.isValid()) }
}

class RoomSettingsRepository(private val database: TimetableDatabase) : SettingsRepository {
    private val dao = database.settingsDao()
    override val state: Flow<AppSettings> = dao.observe().map { it?.settings() ?: AppSettings() }
    override val refreshStatus: Flow<RefreshStatus> = dao.observeRefresh().map { row -> row?.let {
        RefreshStatus(it.semesterId, RefreshOutcome.valueOf(it.outcome), it.attemptedAt, it.succeededAt)
    } ?: RefreshStatus() }
    override suspend fun current() = database.readSettings()
    override suspend fun save(settings: AppSettings): SettingsSaveResult {
        if (!settings.isValid()) return SettingsSaveResult.INVALID
        return try {
            database.withTransaction {
                val previous = database.readSettings()
                if (previous.revision != settings.revision) return@withTransaction SettingsSaveResult.STALE
                if (previous.semester != settings.semester) dao.clearRefresh()
                dao.save(SettingsEntity(academicYear = settings.academicYear, term = settings.term,
                    weekOneMonday = settings.weekOneMonday.toString(), eventPresets = JSONArray(settings.eventPresets).toString(),
                    refreshMinutes = settings.refreshMinutes, revision = settings.revision + 1,
                    remindersEnabled = settings.remindersEnabled, reminderMinutes = settings.reminderMinutes,
                    eventRemindersEnabled = settings.eventRemindersEnabled, eventReminderMinutes = settings.eventReminderMinutes))
                SettingsSaveResult.SAVED
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { SettingsSaveResult.FAILED }
    }
    override suspend fun recordRefresh(settings: AppSettings, outcome: RefreshOutcome, at: Long): Boolean = database.withTransaction {
        if (database.readSettings() != settings) return@withTransaction false
        val previous = dao.refresh()?.takeIf { it.semesterId == settings.semester.id }
        dao.saveRefresh(RefreshStatusEntity(semesterId = settings.semester.id, outcome = outcome.name, attemptedAt = at,
            succeededAt = if (outcome in setOf(RefreshOutcome.UPDATED, RefreshOutcome.UNCHANGED)) at else previous?.succeededAt))
        true
    }
}
