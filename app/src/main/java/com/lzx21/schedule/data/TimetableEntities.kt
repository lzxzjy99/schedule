package com.lzx21.schedule.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "courses", indices = [Index(value = ["sourceId", "semesterId"])])
data class CourseEntity(
    @PrimaryKey val id: String,
    val sourceId: String,
    val semesterId: String,
    val code: String,
    val name: String,
    val classNumber: String,
)

@Entity(tableName = "meetings", foreignKeys = [ForeignKey(
    entity = CourseEntity::class, parentColumns = ["id"], childColumns = ["courseId"], onDelete = ForeignKey.CASCADE,
)], indices = [Index("courseId")])
data class MeetingEntity(
    @PrimaryKey val id: String,
    val courseId: String,
    val teacher: String,
    val weekday: Int,
    val firstPeriod: Int,
    val lastPeriod: Int,
    val weeks: String,
    val location: String,
)

@Entity(tableName = "import_batches", primaryKeys = ["sourceId", "semesterId"])
data class ImportBatchEntity(
    val sourceId: String,
    val semesterId: String,
    val semesterName: String,
    val weekOneMonday: String,
    val revision: Long,
    val rawRows: String,
    val unresolvedText: String,
)
