package com.lzx21.schedule.data

import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.Index
import androidx.room.PrimaryKey
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.model.EventRepeat
import com.lzx21.schedule.domain.model.RepeatFrequency
import com.lzx21.schedule.domain.time.SchoolEnvironment
import java.time.Instant
import java.time.LocalDateTime

@Entity(tableName = "personal_events", indices = [Index("startMinute")])
data class PersonalEventEntity(
    @PrimaryKey val id: String,
    val title: String,
    val location: String,
    val startMinute: Long,
    val durationMinutes: Int,
    val revision: Long,
    @ColumnInfo(defaultValue = "'NONE'") val repeatFrequency: String = "NONE",
    @ColumnInfo(defaultValue = "1") val repeatCount: Int = 1,
)

// Storage ordering uses epoch minutes in the school's fixed Asia/Shanghai zone.
internal fun LocalDateTime.epochMinute(): Long = atZone(SchoolEnvironment.calendar.zone).toEpochSecond() / 60
internal fun PersonalEvent.entity() = PersonalEventEntity(id, title, location, start.epochMinute(), durationMinutes, revision,
    repeat.frequency.name, repeat.count)
internal fun PersonalEventEntity.event() = PersonalEvent(id, title, location,
    LocalDateTime.ofInstant(Instant.ofEpochSecond(startMinute * 60), SchoolEnvironment.calendar.zone), durationMinutes, revision,
    EventRepeat(RepeatFrequency.valueOf(repeatFrequency), repeatCount))
