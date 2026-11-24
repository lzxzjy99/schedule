package com.lzx21.schedule.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lzx21.schedule.coursePlan
import com.lzx21.schedule.courseText
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.repository.*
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
class RoomEventRepositoryTest {
    private lateinit var database: TimetableDatabase
    private lateinit var repository: RoomEventRepository
    private val monday = LocalDateTime.parse("2026-10-19T00:00")
    private val event = PersonalEvent("study", "自习", "图书馆", monday.plusHours(21).plusMinutes(15), 80)
    @Before fun setup() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TimetableDatabase::class.java).build()
        repository = RoomEventRepository(database)
    }
    @After fun cleanup() { database.close() }
    private suspend fun events(start: LocalDateTime = monday, end: LocalDateTime = monday.plusWeeks(1)) =
        (repository.observeRange(start, end).first { it is EventRead.Ready } as EventRead.Ready).events

    @Test fun `save edit and delete use optimistic revisions`() = runBlocking {
        assertEquals(EventSaveResult.Saved, repository.save(event))
        val saved = events().single()
        assertEquals(event.copy(revision = 1), saved)
        assertEquals(EventSaveResult.Stale, repository.save(event.copy(title = "旧副本")))
        assertEquals(EventSaveResult.Saved, repository.save(saved.copy(durationMinutes = 100)))
        assertEquals(EventDeleteResult.STALE, repository.delete(saved.id, saved.revision))
        assertEquals(100, events().single().durationMinutes)
        assertEquals(EventDeleteResult.DELETED, repository.delete(saved.id, 2))
        assertTrue(events().isEmpty())
        assertEquals(EventSaveResult.Stale, repository.save(saved))
    }

    @Test fun `invalid data cannot replace persisted event`() = runBlocking {
        repository.save(event)
        assertEquals(EventSaveResult.Invalid, repository.save(event.copy(durationMinutes = 0, revision = 1)))
        assertEquals(event.copy(revision = 1), events().single())
    }

    @Test fun `conflicting save is read only until exact warnings are confirmed`() = runBlocking {
        repository.save(event)
        val other = event.copy(id = "other", title = "重叠安排", start = event.start.plusMinutes(30))
        val warnings = repository.save(other) as EventSaveResult.Conflicts
        assertEquals(1, events().size)
        assertEquals(EventSaveResult.Saved, repository.save(other, warnings.items))
        assertEquals(2, events().size)
        val saved = events().first { it.id == "study" }
        assertEquals(EventSaveResult.Saved, repository.save(saved.copy(durationMinutes = 90),
            (repository.save(saved.copy(durationMinutes = 90)) as EventSaveResult.Conflicts).items))
        val third = other.copy(id = "third")
        val newWarnings = repository.save(third, warnings.items) as EventSaveResult.Conflicts
        assertEquals(2, newWarnings.items.size)
        assertEquals(2, events().size)
    }

    @Test fun `ranges include overnight carry and exclude touching boundaries`() = runBlocking {
        val previous = event.copy(start = monday.minusDays(1).plusHours(22).plusMinutes(15), durationMinutes = 600)
        repository.save(previous)
        assertEquals(listOf(previous.copy(revision = 1)), events(monday, monday.plusDays(1)))
        assertTrue(events(previous.end, previous.end.plusDays(1)).isEmpty())
        assertTrue(events(previous.start.minusDays(1), previous.start).isEmpty())
    }

    @Test fun `school import keeps personal events and conflict checks see updated courses`() = runBlocking {
        repository.save(event)
        val school = RoomTimetableRepository(database)
        val plan = coursePlan(courseText(schedule = "5周,星期一,第3节,教室A"))
        assertEquals(ImportSaveResult.SAVED, school.replaceSchoolImport(plan, null, false))
        assertEquals(ImportSaveResult.SAVED, school.replaceSchoolImport(plan, 1, false))
        assertEquals(event.copy(revision = 1), events().single())
        val duringClass = event.copy(id = "class-conflict", start = monday.plusHours(9).plusMinutes(55), durationMinutes = 45)
        val result = repository.save(duringClass) as EventSaveResult.Conflicts
        assertEquals(plan.courses.single().name, result.items.single().title)
        assertEquals(EventSaveResult.Saved, repository.save(duringClass, result.items))
    }

    @Test fun `write failure rolls back rather than reporting successful changes`() = runBlocking {
        repository.save(event)
        database.openHelper.writableDatabase.execSQL("CREATE TRIGGER reject_event_update BEFORE UPDATE ON personal_events BEGIN SELECT RAISE(ABORT, 'test failure'); END")
        assertEquals(EventSaveResult.Failed, repository.save(event.copy(title = "未保存", revision = 1)))
        assertEquals(event.copy(revision = 1), events().single())
    }

    @Test fun `moving an event to another week checks new school and personal conflicts before leaving old week`() = runBlocking {
        repository.save(event)
        val saved = events().single()
        val other = event.copy(id = "next-week", start = monday.plusWeeks(1).plusHours(10), durationMinutes = 30)
        repository.save(other)
        RoomTimetableRepository(database).replaceSchoolImport(coursePlan(courseText(schedule = "6周,星期一,第3节,教室A")), null, false)
        val moved = saved.copy(start = monday.plusWeeks(1).plusHours(9).plusMinutes(55))
        val warnings = repository.save(moved) as EventSaveResult.Conflicts
        assertEquals(2, warnings.items.size)
        assertEquals(saved, events().single())
        assertEquals(listOf(other.copy(revision = 1)), events(monday.plusWeeks(1), monday.plusWeeks(2)))
        assertEquals(EventSaveResult.Saved, repository.save(moved, warnings.items))
        assertTrue(events().isEmpty())
        assertEquals(moved.copy(revision = 2), events(monday.plusWeeks(1), monday.plusWeeks(2)).first { it.id == saved.id })
        assertEquals(EventSaveResult.Stale, repository.save(saved))
    }

    @Test fun `repeating event checks course conflicts across all saved semesters`() = runBlocking {
        val dao = database.timetableDao()
        val source = com.lzx21.schedule.domain.time.SchoolEnvironment.calendar.SOURCE_ID
        val springId = "${com.lzx21.schedule.domain.time.SchoolEnvironment.calendar.schoolId}-2027-spring"
        val springMonday = monday.toLocalDate().plusWeeks(2)
        dao.saveBatch(ImportBatchEntity(source, springId, "2026—2027 学年第二学期", springMonday.toString(), 1L, "[]", "[]"))
        dao.insertCourses(listOf(CourseEntity("spring-course", source, springId, "CS102", "离散数学", "01")))
        dao.insertMeetings(listOf(MeetingEntity("spring-meeting", "spring-course", "教师乙", 1, 3, 3, "1", "教室B")))

        val repeating = event.copy(
            id = "cross-semester-repeat",
            start = monday.plusHours(9).plusMinutes(55),
            durationMinutes = 45,
            repeat = com.lzx21.schedule.domain.model.EventRepeat(com.lzx21.schedule.domain.model.RepeatFrequency.WEEKLY, 3),
        )
        val result = repository.save(repeating) as EventSaveResult.Conflicts
        assertEquals(monday.plusWeeks(2).plusHours(9).plusMinutes(55), result.items.single().start)
        assertEquals("离散数学", result.items.single().title)
    }
}
