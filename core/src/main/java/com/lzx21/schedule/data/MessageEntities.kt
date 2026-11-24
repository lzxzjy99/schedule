package com.lzx21.schedule.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "message_batches", indices = [Index(value = ["fingerprint"], unique = true)])
data class MessageBatchEntity(@PrimaryKey val id: String, val fingerprint: String, val text: String,
    val baseDate: String, val createdAt: Long, val phase: String, val attempt: Long,
    val defaultDuration: Int, val error: String?, @ColumnInfo(defaultValue = "'PASTE'") val source: String = "PASTE")
@Entity(tableName = "message_drafts", foreignKeys = [ForeignKey(entity = MessageBatchEntity::class,
    parentColumns = ["id"], childColumns = ["batchId"], onDelete = ForeignKey.CASCADE)], indices = [Index("batchId")])
data class MessageDraftEntity(@PrimaryKey val id: String, val batchId: String, val title: String,
    val location: String, val start: String?, val duration: Int, val evidence: String, val kind: String,
    val issues: String, val revision: Long, val savedEventId: String?, val ignored: Boolean,
    val deadlineDate: String? = null, val deadlineMinute: Int? = null)
@Dao interface MessageDao {
    @Query("SELECT (SELECT COUNT(*) FROM message_batches WHERE phase IN ('QUEUED', 'PROCESSING', 'FAILED')) + (SELECT COUNT(*) FROM message_drafts WHERE savedEventId IS NULL AND ignored = 0)")
    fun pendingCount(): Flow<Int>
    @Query("SELECT * FROM message_batches ORDER BY createdAt DESC, id") fun batches(): Flow<List<MessageBatchEntity>>
    @Query("SELECT * FROM message_drafts ORDER BY id") fun drafts(): Flow<List<MessageDraftEntity>>
    @Query("SELECT * FROM message_batches WHERE fingerprint = :value") suspend fun byFingerprint(value: String): MessageBatchEntity?
    @Query("SELECT * FROM message_batches WHERE id = :id") suspend fun batch(id: String): MessageBatchEntity?
    @Query("SELECT * FROM message_drafts WHERE id = :id") suspend fun draft(id: String): MessageDraftEntity?
    @Query("SELECT * FROM message_drafts WHERE batchId = :id") suspend fun draftsFor(id: String): List<MessageDraftEntity>
    @Query("SELECT * FROM message_batches WHERE phase = 'QUEUED' AND source IN (:sources) ORDER BY createdAt, id")
    suspend fun queued(sources: List<String>): List<MessageBatchEntity>
    @Query("SELECT COUNT(*) FROM message_batches WHERE source != 'PASTE' AND createdAt >= :start")
    suspend fun capturedSince(start: Long): Int
    @Upsert suspend fun batch(value: MessageBatchEntity)
    @Insert suspend fun drafts(values: List<MessageDraftEntity>)
    @Upsert suspend fun draft(value: MessageDraftEntity)
    @Query("DELETE FROM message_batches") suspend fun clear()
    @Query("UPDATE message_batches SET phase = 'DISMISSED', error = NULL WHERE id = :id AND phase IN ('QUEUED', 'PROCESSING', 'FAILED')")
    suspend fun dismiss(id: String)
    @Query("DELETE FROM message_batches WHERE source != 'PASTE' AND createdAt < :cutoff") suspend fun pruneCaptured(cutoff: Long)
    @Query("SELECT EXISTS(SELECT 1 FROM message_batches WHERE source != 'PASTE')") suspend fun hasCaptured(): Boolean
}
