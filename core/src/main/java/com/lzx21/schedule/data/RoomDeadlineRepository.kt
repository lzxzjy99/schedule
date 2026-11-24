package com.lzx21.schedule.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.withTransaction
import com.lzx21.schedule.domain.messageimport.SuggestionKind
import com.lzx21.schedule.domain.model.DeadlineAt
import com.lzx21.schedule.domain.model.DeadlineTask
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Entity(tableName = "deadline_tasks")
data class DeadlineEntity(@PrimaryKey val id: String, val title: String, val dueDate: String,
    val dueMinute: Int?, val done: Boolean, val revision: Long) {
    fun task() = DeadlineTask(id, title, checkNotNull(deadlineAt(dueDate, dueMinute)), done, revision)
}

@Dao
interface DeadlineDao {
    @Query("SELECT * FROM deadline_tasks ORDER BY done, dueDate, COALESCE(dueMinute, 1440), id")
    fun observe(): Flow<List<DeadlineEntity>>
    @Query("SELECT * FROM deadline_tasks WHERE id = :id")
    suspend fun find(id: String): DeadlineEntity?
    @Upsert suspend fun save(task: DeadlineEntity)
    @Query("DELETE FROM deadline_tasks WHERE id = :id AND revision = :revision")
    suspend fun delete(id: String, revision: Long): Int
}

enum class DeadlineWrite { SAVED, INVALID, STALE, FAILED }

class RoomDeadlineRepository(private val database: TimetableDatabase) {
    private val dao = database.deadlineDao()

    fun observe() = dao.observe().map { rows -> rows.map { it.task() } }
    suspend fun find(id: String) = dao.find(id)?.task()

    suspend fun save(task: DeadlineTask, draftId: String? = null, draftRevision: Long = 0): DeadlineWrite {
        if (!task.isValid()) return DeadlineWrite.INVALID
        return try {
            database.withTransaction {
                val messages = database.messageDao()
                val draft = draftId?.let { messages.draft(it) ?: return@withTransaction DeadlineWrite.STALE }
                if (draft != null) {
                    if (task.id != "deadline:${draft.id}" || draft.ignored || draft.kind != SuggestionKind.DEADLINE.name) {
                        return@withTransaction DeadlineWrite.STALE
                    }
                    if (draft.savedEventId != null) {
                        val samePayload = draft.savedEventId == task.id &&
                            task.title == draft.title &&
                            task.due == deadlineAt(draft.deadlineDate, draft.deadlineMinute) &&
                            !task.done &&
                            (draftRevision == draft.revision || draftRevision == draft.revision - 1L)
                        return@withTransaction if (samePayload) DeadlineWrite.SAVED else DeadlineWrite.STALE
                    }
                    if (draft.revision != draftRevision) return@withTransaction DeadlineWrite.STALE
                }
                val previous = dao.find(task.id)
                if ((previous?.revision ?: 0) != task.revision) return@withTransaction DeadlineWrite.STALE
                val date = task.due.date.toString()
                val minute = task.due.time.minuteOfDay()
                dao.save(DeadlineEntity(task.id, task.title, date, minute, task.done, task.revision + 1))
                if (draft != null) messages.draft(draft.copy(savedEventId = task.id, title = task.title,
                    deadlineDate = date, deadlineMinute = minute, revision = draft.revision + 1))
                DeadlineWrite.SAVED
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { DeadlineWrite.FAILED }
    }

    suspend fun delete(task: DeadlineTask): DeadlineWrite = try {
        if (dao.delete(task.id, task.revision) == 1) DeadlineWrite.SAVED else DeadlineWrite.STALE
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { DeadlineWrite.FAILED }
}

internal fun deadlineAt(date: String?, minute: Int?): DeadlineAt? =
    date?.let { DeadlineAt(LocalDate.parse(it), minute?.let { value -> LocalTime.of(value / 60, value % 60) }) }
internal fun LocalTime?.minuteOfDay(): Int? = this?.let { it.hour * 60 + it.minute }
