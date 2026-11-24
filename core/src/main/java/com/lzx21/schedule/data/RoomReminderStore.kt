package com.lzx21.schedule.data

import androidx.room.*
import com.lzx21.schedule.domain.reminder.ReceiptState
import com.lzx21.schedule.domain.reminder.ReminderReceipt
import com.lzx21.schedule.domain.reminder.TimedReminder
import com.lzx21.schedule.domain.repository.ReminderStore
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.flow.combine

@Entity(tableName = "reminder_receipts")
data class ReminderReceiptEntity(@PrimaryKey val key: String, val triggerMillis: Long, val state: String) {
    fun receipt() = ReminderReceipt(key, Instant.ofEpochMilli(triggerMillis), ReceiptState.valueOf(state))
}

@Dao
interface ReminderReceiptDao {
    @Query("SELECT * FROM reminder_receipts") suspend fun all(): List<ReminderReceiptEntity>
    @Query("SELECT * FROM reminder_receipts") fun observe(): kotlinx.coroutines.flow.Flow<List<ReminderReceiptEntity>>
    @Upsert suspend fun save(rows: List<ReminderReceiptEntity>)
    @Query("UPDATE reminder_receipts SET state = 'DISMISSED' WHERE `key` IN (:keys)") suspend fun dismiss(keys: List<String>)
    @Query("DELETE FROM reminder_receipts WHERE state = 'TEST_SCHEDULED'") suspend fun clearScheduledTests()
    @Query("DELETE FROM reminder_receipts WHERE state IN ('DISMISSED', 'NOTIFIED') AND triggerMillis < :before") suspend fun prune(before: Long)
}

class RoomReminderStore(private val database: TimetableDatabase, private val clock: Clock = Clock.systemUTC()) : ReminderStore {
    private val dao = database.reminderReceiptDao()
    override val changes = combine(database.personalEventDao().observeAll(), dao.observe()) { _, _ -> Unit }
    override suspend fun snapshot() = database.readReminderSource()
    override suspend fun beginRinging(items: List<TimedReminder>) = record(items, ReceiptState.RINGING)
    override suspend fun notifyOnly(items: List<TimedReminder>) = record(items, ReceiptState.NOTIFIED)
    private suspend fun record(items: List<TimedReminder>, state: ReceiptState) = database.withTransaction {
        dao.prune(cutoff(clock.instant()))
        val existing = dao.all().associateBy { it.key }
        dao.save(items.filter { existing[it.key]?.state.let { saved -> saved == null || saved == ReceiptState.TEST_SCHEDULED.name } }
            .map { ReminderReceiptEntity(it.key, it.trigger.toEpochMilli(), state.name) })
    }
    override suspend fun dismiss(keys: List<String>) {
        if (keys.isEmpty()) return
        database.withTransaction {
            dao.dismiss(keys)
            dao.prune(cutoff(clock.instant()))
        }
    }
    override suspend fun scheduleTest(at: Instant) = database.withTransaction {
        dao.clearScheduledTests()
        dao.prune(cutoff(at))
        dao.save(listOf(ReminderReceiptEntity("test:${at.toEpochMilli()}", at.toEpochMilli(), ReceiptState.TEST_SCHEDULED.name)))
    }
    private fun cutoff(now: Instant) = now.minusSeconds(90 * 86400L).toEpochMilli()
}
