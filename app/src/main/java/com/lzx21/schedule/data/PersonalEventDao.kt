package com.lzx21.schedule.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface PersonalEventDao {
    @Query("SELECT * FROM personal_events ORDER BY startMinute, id")
    suspend fun all(): List<PersonalEventEntity>

    @Query("SELECT * FROM personal_events ORDER BY startMinute, id")
    fun observeAll(): Flow<List<PersonalEventEntity>>
    @Query("SELECT * FROM personal_events WHERE startMinute < :end AND (repeatCount > 1 OR startMinute + durationMinutes > :start) ORDER BY startMinute, id")
    fun observeRange(start: Long, end: Long): Flow<List<PersonalEventEntity>>

    @Query("SELECT * FROM personal_events WHERE startMinute < :end AND (repeatCount > 1 OR startMinute + durationMinutes > :start) ORDER BY startMinute, id")
    suspend fun range(start: Long, end: Long): List<PersonalEventEntity>

    @Query("SELECT * FROM personal_events WHERE id = :id")
    suspend fun find(id: String): PersonalEventEntity?

    @Upsert suspend fun save(event: PersonalEventEntity)

    @Query("DELETE FROM personal_events WHERE id = :id")
    suspend fun delete(id: String)
}
