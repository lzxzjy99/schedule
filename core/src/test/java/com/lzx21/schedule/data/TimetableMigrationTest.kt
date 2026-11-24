package com.lzx21.schedule.data

import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lzx21.schedule.coursePlan
import com.lzx21.schedule.courseText
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.repository.EventRead
import com.lzx21.schedule.domain.repository.EventSaveResult
import com.lzx21.schedule.domain.repository.TimetableRead
import com.lzx21.schedule.domain.repository.SettingsSaveResult
import com.lzx21.schedule.domain.time.SchoolEnvironment
import java.io.File
import java.time.LocalDateTime
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class TimetableMigrationTest {
    @Test fun `schema one upgrades without losing courses and new events survive reopening`() = verifyUpgrade(1)
    @Test fun `schema two upgrades preserving existing personal events and corrected calendar`() = verifyUpgrade(2)
    @Test fun `schema three adds thirty minute reminders preserving saved settings and refresh history`() = verifyUpgrade(3)
    @Test fun `schema four preserves course reminders and adds ten minute event reminders`() = verifyUpgrade(4)

    @Test fun `schema five preserves existing data and adds message inbox`() = verifyUpgrade(5)

    private fun verifyUpgrade(version: Int) = runBlocking {
        val context = object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
            override fun getApplicationContext(): Context = this
            override fun getDatabasePath(name: String) = File("build/migration-databases", name).absoluteFile
            override fun deleteDatabase(name: String) = SQLiteDatabase.deleteDatabase(getDatabasePath(name))
        }
        val name = "migration-${UUID.randomUUID()}.db"
        val path = context.getDatabasePath(name)
        path.parentFile!!.mkdirs()
        val plan = coursePlan(courseText())
        val schema = JSONObject(File("schemas/com.lzx21.schedule.data.TimetableDatabase/$version.json").readText()).getJSONObject("database")
        val previousEvent = PersonalEvent("old-personal", "原有日程", "图书馆", LocalDateTime.parse("2026-10-20T07:00"), 30, 1)
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            val tables = schema.getJSONArray("entities")
            repeat(tables.length()) { i ->
                val table = tables.getJSONObject(i)
                db.execSQL(table.getString("createSql").replace("\${TABLE_NAME}", table.getString("tableName")))
                val indices = table.optJSONArray("indices")
                repeat(indices?.length() ?: 0) { j -> db.execSQL(indices!!.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table.getString("tableName"))) }
            }
            val setup = schema.getJSONArray("setupQueries")
            repeat(setup.length()) { db.execSQL(setup.getString(it)) }
            plan.courses.forEach { course -> db.insertOrThrow("courses", null, ContentValues().apply {
                put("id", course.id); put("sourceId", SchoolEnvironment.calendar.SOURCE_ID); put("semesterId", SchoolEnvironment.calendar.semester.id)
                put("code", course.code); put("name", course.name); put("classNumber", course.classNumber)
            }) }
            plan.meetings.forEach { meeting -> db.insertOrThrow("meetings", null, ContentValues().apply {
                put("id", meeting.id); put("courseId", meeting.courseId); put("teacher", meeting.teacher); put("weekday", meeting.weekday)
                put("firstPeriod", meeting.firstPeriod); put("lastPeriod", meeting.lastPeriod); put("weeks", meeting.weeks.sorted().joinToString(",")); put("location", meeting.location)
            }) }
            db.insertOrThrow("import_batches", null, ContentValues().apply {
                put("sourceId", SchoolEnvironment.calendar.SOURCE_ID); put("semesterId", SchoolEnvironment.calendar.semester.id)
                put("semesterName", SchoolEnvironment.calendar.semester.name); put("weekOneMonday", "2026-08-31")
                put("revision", 7); put("rawRows", "[]"); put("unresolvedText", "[]")
            })
            if (version >= 2) db.insertOrThrow("personal_events", null, ContentValues().apply {
                put("id", previousEvent.id); put("title", previousEvent.title); put("location", previousEvent.location)
                put("startMinute", previousEvent.start.epochMinute()); put("durationMinutes", previousEvent.durationMinutes); put("revision", previousEvent.revision)
            })
            if (version >= 3) {
                db.execSQL("INSERT INTO app_settings (id, academicYear, term, weekOneMonday, eventPresets, refreshMinutes, revision) VALUES (1, 2026, 1, '2026-09-21', '[\"实验\"]', 90, 11)")
                db.execSQL("INSERT INTO refresh_status VALUES ('1', 'bit-2026-fall', 'UNCHANGED', 100, 100)")
            }
            if (version >= 4) db.execSQL("UPDATE app_settings SET reminderMinutes = 45, remindersEnabled = 0")
            db.version = version
        }
        fun open() = Room.databaseBuilder(context, TimetableDatabase::class.java, name)
            .addMigrations(TimetableDatabase.MIGRATION_1_2, TimetableDatabase.MIGRATION_2_3, TimetableDatabase.MIGRATION_3_4, TimetableDatabase.MIGRATION_4_5, TimetableDatabase.MIGRATION_5_6,
                TimetableDatabase.MIGRATION_6_7, TimetableDatabase.MIGRATION_7_8).build()
        var database = open()
        try {
            val saved = (RoomTimetableRepository(database).state.first { it is TimetableRead.Ready } as TimetableRead.Ready).value!!
            assertEquals(plan.courses, saved.courses)
            assertEquals(plan.meetings, saved.meetings)
            assertEquals(7L, saved.revision)
            assertEquals(java.time.LocalDate.of(2026, 9, 21), saved.semester.weekOneMonday)
            assertEquals(8, database.openHelper.writableDatabase.version)
            val settings = RoomSettingsRepository(database)
            assertEquals(if (version >= 4) 45 else 30, settings.current().reminderMinutes)
            assertEquals(version < 4, settings.current().remindersEnabled)
            assertEquals(10, settings.current().eventReminderMinutes)
            assertTrue(settings.current().eventRemindersEnabled)
            if (version >= 3) {
                assertEquals(90, settings.current().refreshMinutes)
                assertEquals(listOf("实验"), settings.current().eventPresets)
                assertEquals(11L, settings.current().revision)
                assertEquals(100L, settings.refreshStatus.first().succeededAt)
            }
            assertEquals(SettingsSaveResult.SAVED, settings.save(settings.current().copy(remindersEnabled = false, reminderMinutes = 45)))
            if (version >= 2) assertEquals(previousEvent, database.personalEventDao().find(previousEvent.id)!!.event())
            val event = PersonalEvent("persist", "晚间自习", "", LocalDateTime.parse("2026-10-19T21:15"), 45)
            assertEquals(EventSaveResult.Saved, RoomEventRepository(database).save(event))
            val testAt = java.time.Instant.parse("2026-10-31T10:00:00Z")
            val testItem = com.lzx21.schedule.domain.reminder.TestReminder(testAt)
            RoomReminderStore(database).apply {
                scheduleTest(testAt)
                beginRinging(listOf(testItem))
                dismiss(listOf(testItem.key))
            }
            database.close()
            database = open()
            assertEquals(com.lzx21.schedule.domain.reminder.ReceiptState.DISMISSED, RoomReminderStore(database).snapshot().receipts.single().state)
            val events = (RoomEventRepository(database).observeRange(event.start, event.end).first { it is EventRead.Ready } as EventRead.Ready).events
            assertEquals(listOf(event.copy(revision = 1)), events)
            val reopened = (RoomTimetableRepository(database).state.first { it is TimetableRead.Ready } as TimetableRead.Ready).value!!
            assertEquals(saved, reopened)
            if (version >= 2) assertEquals(previousEvent, database.personalEventDao().find(previousEvent.id)!!.event())
            assertEquals(45, RoomSettingsRepository(database).current().reminderMinutes)
            assertFalse(RoomSettingsRepository(database).current().remindersEnabled)
        } finally { database.close(); context.deleteDatabase(name) }
    }
}
