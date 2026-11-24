package com.lzx21.schedule.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lzx21.schedule.coursePlan
import com.lzx21.schedule.courseText
import com.lzx21.schedule.domain.importer.BitCourseParser
import com.lzx21.schedule.domain.model.*
import com.lzx21.schedule.domain.repository.*
import com.lzx21.schedule.domain.time.BitAcademicCalendar
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class RoomSettingsRepositoryTest {
    private lateinit var db: TimetableDatabase
    private lateinit var settings: RoomSettingsRepository
    @Before fun setup() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TimetableDatabase::class.java).build()
        settings = RoomSettingsRepository(db)
    }
    @After fun cleanup() { db.close() }
    private suspend fun timetable() = (RoomTimetableRepository(db).state.first { it is TimetableRead.Ready } as TimetableRead.Ready).value

    @Test fun `settings round trip and stale or invalid drafts do not overwrite`() = runBlocking {
        assertEquals(AppSettings(), settings.current())
        val changed = settings.current().copy(eventPresets = listOf("写作业", "开会", "实验"), refreshMinutes = 60,
            remindersEnabled = false, reminderMinutes = 45)
        assertEquals(SettingsSaveResult.SAVED, settings.save(changed))
        assertEquals(changed.copy(revision = 1), settings.state.first())
        assertEquals(SettingsSaveResult.STALE, settings.save(changed.copy(refreshMinutes = 90)))
        assertEquals(SettingsSaveResult.INVALID, settings.save(changed.copy(refreshMinutes = 2, revision = 1)))
        assertEquals(60, settings.current().refreshMinutes)
    }
    @Test fun `changing anchor remaps lessons without moving dated personal events`() = runBlocking {
        val plan = coursePlan(courseText())
        RoomTimetableRepository(db).replaceSchoolImport(plan, null, false)
        val event = PersonalEvent("event", "自习", "", LocalDateTime.parse("2026-10-19T21:15"), 45)
        RoomEventRepository(db).save(event)
        val original = timetable()!!
        val oldDate = BitAcademicCalendar.occurrences(original, 5).single().start
        assertEquals(LocalDate.of(2026, 10, 19), oldDate.toLocalDate())
        val changed = settings.current().copy(weekOneMonday = LocalDate.of(2026, 9, 28))
        settings.save(changed)
        val mapped = timetable()!!
        assertEquals(original.meetings, mapped.meetings)
        assertEquals(oldDate.plusWeeks(1), BitAcademicCalendar.occurrences(mapped, 5).single().start)
        assertEquals(event.copy(revision = 1), db.personalEventDao().find("event")!!.event())
        assertEquals(ImportSaveResult.STALE, RoomTimetableRepository(db).replaceSchoolImport(plan, original.revision, false))
    }
    @Test fun `semester switch preserves old courses and isolates new parser identities`() = runBlocking {
        val plan = coursePlan(courseText())
        val repo = RoomTimetableRepository(db)
        repo.replaceSchoolImport(plan, null, false)
        settings.save(settings.current().copy(term = 2, weekOneMonday = LocalDate.of(2027, 3, 1)))
        assertNull(timetable())
        assertEquals(ImportSaveResult.STALE, repo.replaceSchoolImport(plan, null, false))
        val next = BitCourseParser.parse(plan.snapshot, settings.current().semester)
        assertNotEquals(plan.courses.single().id, next.courses.single().id)
        assertEquals(ImportSaveResult.SAVED, repo.replaceSchoolImport(next, null, false))
        settings.save(settings.current().copy(term = 1, weekOneMonday = LocalDate.of(2026, 9, 21)))
        assertEquals(plan.courses, timetable()!!.courses)
    }
    @Test fun `late refresh results cannot affect changed settings and term change resets status`() = runBlocking {
        val first = settings.current()
        assertTrue(settings.recordRefresh(first, RefreshOutcome.UNCHANGED, 100))
        assertEquals(100L, settings.refreshStatus.first().succeededAt)
        settings.save(first.copy(term = 2))
        assertFalse(settings.recordRefresh(first, RefreshOutcome.UPDATED, 200))
        assertEquals(RefreshOutcome.NEVER, settings.refreshStatus.first().outcome)
    }
    @Test fun `SQL failure rolls settings and refresh state back together`() = runBlocking {
        val first = settings.current()
        settings.save(first)
        settings.recordRefresh(settings.current(), RefreshOutcome.UNCHANGED, 100)
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER reject_settings BEFORE UPDATE ON app_settings BEGIN SELECT RAISE(ABORT, 'test failure'); END")
        assertEquals(SettingsSaveResult.FAILED, settings.save(settings.current().copy(term = 2)))
        assertEquals(1, settings.current().term)
        assertEquals(RefreshOutcome.UNCHANGED, settings.refreshStatus.first().outcome)
    }
    @Test fun `reminder snapshot follows imports saved lead and active semester`() = runBlocking {
        val repo = RoomTimetableRepository(db)
        val first = coursePlan(courseText())
        repo.replaceSchoolImport(first, null, false)
        settings.save(settings.current().copy(reminderMinutes = 45))
        val source = db.readReminderSource()
        assertEquals(45, source.settings.reminderMinutes)
        assertEquals(first.meetings, source.timetable!!.meetings)
        val replacement = coursePlan(courseText(schedule = "5周,星期一,第5节,良乡校区F203"))
        repo.replaceSchoolImport(replacement, source.timetable.revision, false)
        assertEquals(replacement.meetings, db.readReminderSource().timetable!!.meetings)
        settings.save(settings.current().copy(term = 2))
        assertNull(db.readReminderSource().timetable)
    }
}
