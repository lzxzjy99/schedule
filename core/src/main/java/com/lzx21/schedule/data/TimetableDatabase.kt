package com.lzx21.schedule.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface TimetableDao {
    @Query("SELECT * FROM import_batches WHERE sourceId = :source AND semesterId = :semester")
    fun observeBatch(source: String, semester: String): Flow<ImportBatchEntity?>

    @Query("SELECT * FROM import_batches WHERE sourceId = :source AND semesterId = :semester")
    suspend fun batch(source: String, semester: String): ImportBatchEntity?

    @Query("SELECT * FROM import_batches WHERE sourceId = :source ORDER BY semesterId")
    suspend fun batches(source: String): List<ImportBatchEntity>

    @Query("SELECT * FROM courses WHERE sourceId = :source AND semesterId = :semester ORDER BY name, id")
    suspend fun courses(source: String, semester: String): List<CourseEntity>

    @Query("SELECT meetings.* FROM meetings INNER JOIN courses ON meetings.courseId = courses.id WHERE courses.sourceId = :source AND courses.semesterId = :semester ORDER BY meetings.id")
    suspend fun meetings(source: String, semester: String): List<MeetingEntity>

    @Query("DELETE FROM courses WHERE sourceId = :source AND semesterId = :semester")
    suspend fun deleteCourses(source: String, semester: String)

    @Insert suspend fun insertCourses(courses: List<CourseEntity>)
    @Insert suspend fun insertMeetings(meetings: List<MeetingEntity>)
    @Upsert suspend fun saveBatch(batch: ImportBatchEntity)
}

@Database(entities = [CourseEntity::class, MeetingEntity::class, ImportBatchEntity::class, PersonalEventEntity::class,
    SettingsEntity::class, RefreshStatusEntity::class, ReminderReceiptEntity::class, MessageBatchEntity::class,
    MessageDraftEntity::class, DeadlineEntity::class], version = 8, exportSchema = true)
abstract class TimetableDatabase : RoomDatabase() {
    abstract fun timetableDao(): TimetableDao
    abstract fun personalEventDao(): PersonalEventDao
    abstract fun settingsDao(): SettingsDao
    abstract fun reminderReceiptDao(): ReminderReceiptDao
    abstract fun messageDao(): MessageDao
    abstract fun deadlineDao(): DeadlineDao

    companion object {
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE personal_events ADD COLUMN repeatFrequency TEXT NOT NULL DEFAULT 'NONE'")
                db.execSQL("ALTER TABLE personal_events ADD COLUMN repeatCount INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE message_drafts ADD COLUMN deadlineDate TEXT")
                db.execSQL("ALTER TABLE message_drafts ADD COLUMN deadlineMinute INTEGER")
                db.execSQL("CREATE TABLE IF NOT EXISTS deadline_tasks (id TEXT NOT NULL, title TEXT NOT NULL, dueDate TEXT NOT NULL, dueMinute INTEGER, done INTEGER NOT NULL, revision INTEGER NOT NULL, PRIMARY KEY(id))")
            }
        }
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE message_batches ADD COLUMN source TEXT NOT NULL DEFAULT 'PASTE'")
            }
        }
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS message_batches (id TEXT NOT NULL, fingerprint TEXT NOT NULL, text TEXT NOT NULL, baseDate TEXT NOT NULL, createdAt INTEGER NOT NULL, phase TEXT NOT NULL, attempt INTEGER NOT NULL, defaultDuration INTEGER NOT NULL, error TEXT, PRIMARY KEY(id))")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_message_batches_fingerprint ON message_batches (fingerprint)")
                db.execSQL("CREATE TABLE IF NOT EXISTS message_drafts (id TEXT NOT NULL, batchId TEXT NOT NULL, title TEXT NOT NULL, location TEXT NOT NULL, start TEXT, duration INTEGER NOT NULL, evidence TEXT NOT NULL, kind TEXT NOT NULL, issues TEXT NOT NULL, revision INTEGER NOT NULL, savedEventId TEXT, ignored INTEGER NOT NULL, PRIMARY KEY(id), FOREIGN KEY(batchId) REFERENCES message_batches(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_message_drafts_batchId ON message_drafts (batchId)")
            }
        }
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_settings ADD COLUMN eventRemindersEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN eventReminderMinutes INTEGER NOT NULL DEFAULT 10")
                db.execSQL("CREATE TABLE IF NOT EXISTS reminder_receipts (`key` TEXT NOT NULL, triggerMillis INTEGER NOT NULL, state TEXT NOT NULL, PRIMARY KEY(`key`))")
            }
        }
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_settings ADD COLUMN remindersEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN reminderMinutes INTEGER NOT NULL DEFAULT 30")
            }
        }
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS app_settings (id INTEGER NOT NULL, academicYear INTEGER NOT NULL, term INTEGER NOT NULL, weekOneMonday TEXT NOT NULL, eventPresets TEXT NOT NULL, refreshMinutes INTEGER NOT NULL, revision INTEGER NOT NULL, PRIMARY KEY(id))")
                db.execSQL("CREATE TABLE IF NOT EXISTS refresh_status (id INTEGER NOT NULL, semesterId TEXT NOT NULL, outcome TEXT NOT NULL, attemptedAt INTEGER, succeededAt INTEGER, PRIMARY KEY(id))")
            }
        }
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS personal_events (id TEXT NOT NULL, title TEXT NOT NULL, location TEXT NOT NULL, startMinute INTEGER NOT NULL, durationMinutes INTEGER NOT NULL, revision INTEGER NOT NULL, PRIMARY KEY(id))")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_personal_events_startMinute ON personal_events (startMinute)")
            }
        }
    }
}
