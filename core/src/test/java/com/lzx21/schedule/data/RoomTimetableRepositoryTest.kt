package com.lzx21.schedule.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lzx21.schedule.coursePlan
import com.lzx21.schedule.courseText
import com.lzx21.schedule.domain.model.SavedTimetable
import com.lzx21.schedule.domain.repository.ImportSaveResult
import com.lzx21.schedule.domain.repository.TimetableRead
import com.lzx21.schedule.domain.time.SchoolEnvironment
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class RoomTimetableRepositoryTest {
    private lateinit var database: TimetableDatabase
    private lateinit var repository: RoomTimetableRepository
    private val source = SchoolEnvironment.calendar.SOURCE_ID
    private val semester = SchoolEnvironment.calendar.semester.id

    @Before fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, TimetableDatabase::class.java).build()
        repository = RoomTimetableRepository(database)
    }
    @After fun cleanup() { database.close() }

    private suspend fun saved(): SavedTimetable? = (repository.state.first { it is TimetableRead.Ready } as TimetableRead.Ready).value

    @Test fun `verified school week correction is atomic and leaves personal dates intact`() = runBlocking {
        val settings = RoomSettingsRepository(database)
        val original = settings.current()
        val old = coursePlan(courseText())
        assertEquals(ImportSaveResult.SAVED, repository.replaceSchoolImport(old, null, false))
        val personal = com.lzx21.schedule.domain.model.PersonalEvent("personal", "自习", "",
            java.time.LocalDateTime.of(2026, 11, 26, 20, 30), 30)
        assertEquals(com.lzx21.schedule.domain.repository.EventSaveResult.Saved, RoomEventRepository(database).save(personal))
        val official = original.semester.copy(weekOneMonday = original.weekOneMonday.minusWeeks(2))
        val correction = old.copy(semester = official, calendarBeforeSync = original.semester)
        assertEquals(ImportSaveResult.SAVED, repository.replaceSchoolImport(correction, 1, false))
        assertEquals(official, settings.current().semester)
        assertEquals(official, saved()!!.semester)
        assertEquals(old.meetings, saved()!!.meetings)
        assertEquals(personal.start, database.personalEventDao().find(personal.id)?.event()?.start)
        assertEquals(ImportSaveResult.STALE, repository.replaceSchoolImport(correction, 2, false))
    }

    @Test fun `initial state is empty and saved courses round trip`() = runBlocking {
        assertNull(saved())
        val plan = coursePlan(courseText())
        assertEquals(ImportSaveResult.SAVED, repository.replaceSchoolImport(plan, null, false))
        val actual = saved()!!
        assertEquals(plan.courses, actual.courses)
        assertEquals(plan.meetings, actual.meetings)
        assertEquals(1L, actual.revision)
        assertEquals(SchoolEnvironment.calendar.semester, actual.semester)
    }

    @Test fun `reimport replaces source semester without duplicates and keeps other sources`() = runBlocking {
        val dao = database.timetableDao()
        dao.insertCourses(listOf(CourseEntity("personal", "manual", semester, "test", "个人课程", ""),
            CourseEntity("other-semester", source, "another-semester", "test", "其他学期课程", "")))
        val first = coursePlan(courseText())
        assertEquals(ImportSaveResult.SAVED, repository.replaceSchoolImport(first, null, false))
        assertEquals(ImportSaveResult.SAVED, repository.replaceSchoolImport(first, 1, false))
        assertEquals(1, saved()!!.meetings.size)
        val changed = coursePlan(courseText(schedule = "9-16周,星期二,第6节-第7节,B202"))
        assertEquals(ImportSaveResult.SAVED, repository.replaceSchoolImport(changed, 2, false))
        assertEquals(changed.meetings, saved()!!.meetings)
        assertEquals(1, dao.courses("manual", semester).size)
        assertEquals(1, dao.courses(source, "another-semester").size)
        assertEquals(1, dao.meetings(source, semester).size)
    }

    @Test fun `stale preview does not overwrite a newer import`() = runBlocking {
        val first = coursePlan(courseText())
        assertEquals(ImportSaveResult.SAVED, repository.replaceSchoolImport(first, null, false))
        val changed = coursePlan(courseText(schedule = "1周,星期三,第1节-第2节,B202"))
        assertEquals(ImportSaveResult.STALE, repository.replaceSchoolImport(changed, null, false))
        assertEquals(first.meetings, saved()!!.meetings)
        assertEquals(1L, saved()!!.revision)
    }

    @Test fun `empty or invalid plans cannot erase old courses`() = runBlocking {
        val first = coursePlan(courseText())
        repository.replaceSchoolImport(first, null, false)
        assertEquals(ImportSaveResult.INVALID, repository.replaceSchoolImport(coursePlan("3", ""), 1, true))
        val invalid = first.copy(meetings = first.meetings.map { it.copy(weekday = 0) })
        assertEquals(ImportSaveResult.INVALID, repository.replaceSchoolImport(invalid, 1, true))
        assertEquals(first.meetings, saved()!!.meetings)
    }

    @Test fun `unresolved text requires review and is retained alongside valid courses`() = runBlocking {
        val plan = coursePlan(courseText(), "无法识别的排课原文")
        assertEquals(ImportSaveResult.REVIEW_REQUIRED, repository.replaceSchoolImport(plan, null, false))
        assertNull(saved())
        assertEquals(ImportSaveResult.SAVED, repository.replaceSchoolImport(plan, null, true))
        assertEquals(listOf("无法识别的排课原文"), saved()!!.reviewNotes)
        val batch = database.timetableDao().batch(source, semester)!!
        assertTrue(batch.rawRows.contains("无法识别的排课原文"))
        assertNotNull(batch.unresolvedText)
    }

    @Test fun `sql failure after scope deletion rolls the whole import back`() = runBlocking {
        val first = coursePlan(courseText())
        repository.replaceSchoolImport(first, null, false)
        val changed = coursePlan(courseText(code = "PHY10001", name = "物理"))
        val collision = changed.courses.single()
        database.timetableDao().insertCourses(listOf(CourseEntity(collision.id, "other-source", semester, collision.code, collision.name, collision.classNumber)))
        assertEquals(ImportSaveResult.FAILED, repository.replaceSchoolImport(changed, 1, false))
        assertEquals(first.courses, saved()!!.courses)
        assertEquals(first.meetings, saved()!!.meetings)
        assertEquals(1L, saved()!!.revision)
    }
}
