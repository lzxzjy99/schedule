package com.lzx21.schedule.data

import androidx.room.withTransaction
import com.lzx21.schedule.domain.importer.CourseImportPlan
import com.lzx21.schedule.domain.importer.SnapshotValidation
import com.lzx21.schedule.domain.importer.SnapshotValidator
import com.lzx21.schedule.domain.repository.ImportSaveResult
import com.lzx21.schedule.domain.repository.TimetableRead
import com.lzx21.schedule.domain.repository.TimetableRepository
import com.lzx21.schedule.domain.time.SchoolEnvironment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.json.JSONArray
import org.json.JSONObject

@OptIn(ExperimentalCoroutinesApi::class)
class RoomTimetableRepository(private val database: TimetableDatabase,
    private val settings: com.lzx21.schedule.domain.repository.SettingsRepository = RoomSettingsRepository(database)) : TimetableRepository {
    private val dao = database.timetableDao()
    private val source = SchoolEnvironment.calendar.SOURCE_ID

    override val state: Flow<TimetableRead> = settings.state.flatMapLatest { selected ->
        dao.observeBatch(source, selected.semester.id).map<ImportBatchEntity?, TimetableRead> {
            database.withTransaction {
                if (database.readSettings().semester != selected.semester) TimetableRead.Loading
                else TimetableRead.Ready(dao.readSchoolTimetable(selected.semester))
            }
        }
    }.catch { emit(TimetableRead.Unavailable) }.onStart { emit(TimetableRead.Loading) }

    override suspend fun replaceSchoolImport(plan: CourseImportPlan, expectedRevision: Long?, reviewedWarnings: Boolean): ImportSaveResult {
        if (!plan.isValidForSave() || SnapshotValidator.validate(plan.snapshot.rows) !is SnapshotValidation.Accepted) return ImportSaveResult.INVALID
        if ((plan.unresolved.isNotEmpty() || plan.conflicts.isNotEmpty()) && !reviewedWarnings) return ImportSaveResult.REVIEW_REQUIRED
        return try {
            database.withTransaction {
                val settings = database.readSettings()
                val semester = plan.semester
                val original = plan.calendarBeforeSync ?: semester
                if (settings.semester != original) return@withTransaction ImportSaveResult.STALE
                val corrected = settings.copy(weekOneMonday = semester.weekOneMonday)
                if (!corrected.isValid() || corrected.semester != semester) return@withTransaction ImportSaveResult.INVALID
                val previous = dao.batch(source, semester.id)
                if (previous?.revision != expectedRevision) return@withTransaction ImportSaveResult.STALE
                if (semester != original) {
                    database.settingsDao().save(corrected.entity(settings.revision + 1))
                    database.settingsDao().clearRefresh()
                }
                // Scope deletion to the approved school source and semester. FK cascade is atomic.
                dao.deleteCourses(source, semester.id)
                dao.insertCourses(plan.courses.map { CourseEntity(it.id, source, semester.id, it.code, it.name, it.classNumber) })
                dao.insertMeetings(plan.meetings.map { MeetingEntity(it.id, it.courseId, it.teacher, it.weekday,
                    it.firstPeriod, it.lastPeriod, it.weeks.sorted().joinToString(","), it.location) })
                val rows = JSONArray().apply { plan.snapshot.rows.forEach { put(JSONArray(it)) } }
                val unresolved = JSONArray().apply { plan.unresolved.forEach { item ->
                    put(JSONObject().put("text", item.text).put("issue", item.issue.name).put("row", item.row).put("column", item.column))
                } }
                dao.saveBatch(ImportBatchEntity(source, semester.id, semester.name, semester.weekOneMonday.toString(),
                    (previous?.revision ?: 0) + 1, rows.toString(), unresolved.toString()))
                ImportSaveResult.SAVED
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ImportSaveResult.FAILED
        }
    }
}
