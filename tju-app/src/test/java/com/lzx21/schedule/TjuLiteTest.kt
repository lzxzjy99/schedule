package com.lzx21.schedule

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.room.Room
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import com.lzx21.schedule.tju.*
import java.io.ByteArrayOutputStream
import java.net.URI
import com.lzx21.schedule.data.*
import com.lzx21.schedule.domain.messageimport.*
import com.lzx21.schedule.domain.model.*
import com.lzx21.schedule.domain.repository.*
import com.lzx21.schedule.domain.reminder.EventReminder
import com.lzx21.schedule.domain.reminder.ReminderRules
import com.lzx21.schedule.domain.time.TjuAcademicCalendar
import com.lzx21.schedule.ui.home.*
import com.lzx21.schedule.ui.theme.ScheduleTheme
import java.time.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],manifest=Config.NONE,qualifiers="w411dp-h891dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class TjuLiteTest {
    @get:Rule val compose=createEmptyComposeRule()
    private lateinit var activity:ActivityController<ComponentActivity>
    @Before fun setup() { activity=Robolectric.buildActivity(ComponentActivity::class.java).setup().visible() }
    @After fun cleanup() { compose.runOnUiThread { activity.pause().stop().destroy() } }
    @Test fun `school identity and twelve class periods are independent from BIT`() {
        assertEquals("tju-undergraduate",TjuAcademicCalendar.SOURCE_ID)
        assertEquals("tju-2026-fall",AppSettings().semester.id)
        assertEquals(12,TjuAcademicCalendar.periods.size)
        assertEquals(LocalTime.of(8,30),TjuAcademicCalendar.periods.first().start)
        assertEquals(LocalTime.of(21,45),TjuAcademicCalendar.periods.last().end)
        assertEquals(12,TjuAcademicCalendar.weekOf(LocalDate.of(2026,11,17)))
        assertEquals(16,TjuAcademicCalendar.slots.size)
    }
    @Test fun `light home keeps AI events and full week while omitting school sync`() {
        var recognized=false;var settings=false
        compose.runOnUiThread { activity.get().setContent { ScheduleTheme {
            ScheduleHomeScreen(TimetableUiState(loading=false,eventsLoading=false,week=12),
                onPreviousWeek={},onNextWeek={},onCurrentWeek={},onRetry={},onImportClick={},
                onCreateEvent={_,_->},onEditEvent={},schoolActions=false,
                onRecognize={recognized=true},onSettings={settings=true},schoolNotice="天大轻量验证版")
        } } }
        compose.onNodeWithContentDescription("同步课表").assertDoesNotExist()
        compose.onNodeWithText("识别").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("设置").performClick()
        assertTrue(recognized && settings)
        (1..7).forEach { compose.onNodeWithTag("day-$it").assertIsDisplayed() }
        (0 until 16).forEach { compose.onNodeWithTag("slot-$it").assertIsDisplayed() }
    }
    @Test fun `AI drafts edit confirm and clear use the same event repository in light package`()=runBlocking {
        val db=Room.inMemoryDatabaseBuilder(activity.get(),TimetableDatabase::class.java).build()
        try {
            val events=RoomEventRepository(db)
            val messages=RoomMessageRepository(db,events)
            val date=LocalDate.of(2026,11,17)
            val batch=messages.prepare(MessageInput("明天下午三点讨论一小时",date),45)
            messages.finish(batch,listOf(EventSuggestion("讨论","图书馆",date.plusDays(1).atTime(15,0),60,"明天下午三点讨论一小时",SuggestionKind.EVENT)))
            val draft=messages.observe().first().drafts.single()
            assertEquals(EventSaveResult.Saved,messages.edit(draft.id,draft.event(date).copy(title="修改后的讨论"),true))
            val edited=messages.observe().first().drafts.single()
            assertEquals(EventSaveResult.Saved,messages.confirm(edited.id,edited.event(date),emptyList()))
            assertEquals(EventSaveResult.Saved,messages.confirm(edited.id,edited.event(date),emptyList()))
            assertEquals("修改后的讨论",messages.savedEvent(draft.id)!!.title)
            val id=messages.savedEvent(draft.id)!!.id
            messages.clear();assertTrue(messages.observe().first().drafts.isEmpty())
            assertNotNull(db.personalEventDao().find(id))
        } finally { db.close() }
    }
    @Test fun importScreenWaitsForPreviewAndSaveThenOpensAWeekWithCourses() {
        val context = activity.get()
        val db = Room.inMemoryDatabaseBuilder(context, TimetableDatabase::class.java).build()
        try {
            val settings = RoomSettingsRepository(db)
            val timetable = RoomTimetableRepository(db, settings)
            val events = RoomEventRepository(db)
            val steps = mutableListOf<TjuImportCheckpoint>()
            var exited = false
            var date: LocalDate? = null
            lateinit var importer: TjuImportViewModel
            val jpeg = ByteArrayOutputStream().apply {
                Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, this)
            }.toByteArray()
            compose.runOnUiThread {
                importer = ViewModelProvider(context, viewModelFactory {
                    initializer { TjuImportViewModel(settings, timetable, { steps.add(it) }) { TjuSchool(SyntheticSchool(jpeg)) } }
                })[TjuImportViewModel::class.java]
                context.setContent { ScheduleTheme {
                    val state by importer.state.collectAsStateWithLifecycle()
                    TjuImportScreen(state, importer, { exited = true }, { date = it })
                } }
            }
            compose.waitUntilAtLeastOneExists(hasContentDescription("学校图形验证码"), timeoutMillis = 8_000)
            compose.runOnUiThread { importer.submit("synthetic", "synthetic", "AAAA") }
            compose.waitUntilAtLeastOneExists(hasText("核对课表"), timeoutMillis = 8_000)
            compose.onNodeWithText("读取到 1 门课程，1 条排课").assertIsDisplayed()
            compose.onNodeWithText("离散数学").assertIsDisplayed()
            assertNull(runBlocking { (timetable.state.first { it is TimetableRead.Ready } as TimetableRead.Ready).value })
            compose.onNodeWithText("保存到课表").performClick()
            compose.waitUntilAtLeastOneExists(hasText("课表已保存"), timeoutMillis = 8_000)
            assertFalse(exited)
            assertNull(date)
            compose.onNodeWithText("查看第 1 周课表").performClick()
            assertEquals(AppSettings().weekOneMonday, date)
            assertEquals(listOf(TjuImportCheckpoint.AUTHENTICATING, TjuImportCheckpoint.READING,
                TjuImportCheckpoint.REVIEW, TjuImportCheckpoint.SAVING, TjuImportCheckpoint.SAVED), steps)
            compose.runOnUiThread {
                val home = ViewModelProvider(context, viewModelFactory {
                    initializer { TimetableViewModel(timetable, events, settings, Clock.fixed(
                        Instant.parse("2026-11-18T00:00:00Z"), TjuAcademicCalendar.zone)) }
                })[TimetableViewModel::class.java]
                home.showDate(requireNotNull(date))
                context.setContent { ScheduleTheme {
                    val state by home.state.collectAsStateWithLifecycle()
                    ScheduleHomeScreen(state, {}, {}, {}, {}, {}, { _, _ -> }, {})
                } }
            }
            compose.waitUntilAtLeastOneExists(hasText("离散数学"), timeoutMillis = 8_000)
            compose.onNodeWithText("离散数学").assertIsDisplayed()
        } finally { db.close() }
    }

    @Test fun notificationQueueDeduplicatesAndSharesConflictChecksWithManualEvents() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(activity.get(), TimetableDatabase::class.java).build()
        try {
            val date = LocalDate.of(2026, 11, 19)
            val fixed = Clock.fixed(Instant.parse("2026-11-19T04:00:00Z"), ZoneOffset.UTC)
            val messages = RoomMessageRepository(db, RoomEventRepository(db), fixed)
            val input = MessageInput("明天 19:00–20:00 在图书馆开组会", date)
            assertTrue(messages.enqueue(input, MessageSource.WECHAT, 45, 0, 30))
            assertFalse(messages.enqueue(input, MessageSource.WECHAT, 45, 0, 30))
            assertFalse(messages.enqueue(input, MessageSource.QQ, 45, 0, 30))
            val waiting = messages.queued(setOf(MessageSource.WECHAT)).single()
            var requests = 0
            val extractor = object : MessageExtractor {
                override suspend fun extract(input: MessageInput): List<EventSuggestion> {
                    requests++
                    return listOf(EventSuggestion("组会", "图书馆", date.plusDays(1).atTime(19, 0), 60, input.text, SuggestionKind.EVENT))
                }
            }
            val analyzer = AnalyzeMessages(messages, extractor)
            assertNull(analyzer.runQueued({ messages.beginQueued(waiting.id) }) { false })
            assertEquals(0, requests)
            assertNotNull(analyzer.runQueued({ messages.beginQueued(waiting.id) }) { true })
            assertNull(analyzer.runQueued({ messages.beginQueued(waiting.id) }) { true })
            assertEquals(1, requests)
            val draft = messages.draftsFor(waiting.id).single()
            val existing = PersonalEvent("manual", "先前安排", "", draft.start!!, 45)
            assertEquals(EventSaveResult.Saved, RoomEventRepository(db).save(existing, emptyList()))
            val conflict = messages.confirm(draft.id, draft.event(date), emptyList()) as EventSaveResult.Conflicts
            assertNull(messages.savedEvent(draft.id))
            assertEquals(EventSaveResult.Saved, messages.confirm(draft.id, draft.event(date), conflict.items))
            messages.pruneCaptured(fixed.millis() + 1)
            assertNotNull(db.personalEventDao().find(draft.event(date).id))
            assertTrue(messages.draftsFor(waiting.id).isEmpty())
        } finally { db.close() }
    }

    @Test fun repeatSeriesChecksLaterConflictsAndSchedulesDistinctReminders() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(activity.get(), TimetableDatabase::class.java).build()
        try {
            val events = RoomEventRepository(db)
            val first = LocalDateTime.of(2027, 1, 31, 20, 0)
            val series = PersonalEvent("series", "组会", "", first, 45,
                repeat = EventRepeat(RepeatFrequency.MONTHLY, 3))
            val conflictStart = first.plusMonths(1)
            assertEquals(EventSaveResult.Saved, events.save(PersonalEvent("other", "另有安排", "", conflictStart, 30)))
            val result = events.save(series) as EventSaveResult.Conflicts
            assertEquals(conflictStart, result.items.single().start)
            assertEquals(EventSaveResult.Saved, events.save(series, result.items))
            val read = events.observeRange(first.plusMonths(2).toLocalDate().atStartOfDay(),
                first.plusMonths(2).toLocalDate().plusDays(1).atStartOfDay()).first { it is EventRead.Ready } as EventRead.Ready
            val occurrence = read.events.single()
            assertEquals(first.plusMonths(2), occurrence.start)
            assertEquals(first, occurrence.seriesStart)
            assertEquals(2, db.personalEventDao().all().size)
            val source = RoomReminderStore(db).snapshot()
            val reminders = ReminderRules.plan(source).filterIsInstance<EventReminder>().filter { it.event.id == series.id }
            assertEquals(listOf(first, first.plusMonths(1), first.plusMonths(2)), reminders.map { it.event.start })
            assertEquals(3, reminders.map { it.key }.distinct().size)
            assertEquals(EventDeleteResult.DELETED, events.delete(occurrence.id, occurrence.revision))
            assertTrue(ReminderRules.plan(RoomReminderStore(db).snapshot()).filterIsInstance<EventReminder>().none { it.event.id == series.id })
        } finally { db.close() }
    }

    @Test fun deadlineConfirmationIsIdempotentAndKeepsDatesOutOfTheTimetable() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(activity.get(), TimetableDatabase::class.java).build()
        try {
            val events = RoomEventRepository(db)
            val messages = RoomMessageRepository(db, events)
            val tasks = RoomDeadlineRepository(db)
            val date = LocalDate.of(2026, 11, 20)
            val due = DeadlineAt(date)
            assertFalse(due.hasPassed(date.atTime(23, 59)))
            assertTrue(due.hasPassed(date.plusDays(1).atStartOfDay()))
            assertTrue(DeadlineAt(date, LocalTime.NOON).hasPassed(date.atTime(12, 0)))
            val input = MessageInput("周五前提交作业", date.minusDays(1))
            val batch = messages.prepare(input, 45)
            assertTrue(messages.finish(batch, listOf(EventSuggestion("交作业", "", null, null, input.text, SuggestionKind.DEADLINE, due))))
            val draft = messages.draftsFor(batch.id).single()
            assertEquals(due, draft.deadline)
            val task = DeadlineTask("deadline:${draft.id}", "交作业", due)
            assertEquals(DeadlineWrite.SAVED, tasks.save(task, draft.id, draft.revision))
            assertEquals(DeadlineWrite.SAVED, tasks.save(task, draft.id, draft.revision))
            assertTrue(messages.draftsFor(batch.id).single().savedDeadline)
            assertTrue(db.personalEventDao().all().isEmpty())
            val saved = tasks.observe().first().single()
            assertEquals(DeadlineWrite.SAVED, tasks.save(saved.copy(done = true)))
            assertTrue(tasks.observe().first().single().done)
            assertEquals(DeadlineWrite.SAVED, tasks.delete(tasks.observe().first().single()))
            assertEquals(DeadlineWrite.SAVED, tasks.save(task, draft.id, draft.revision))
            assertTrue(tasks.observe().first().isEmpty())
            assertEquals(DeadlineWrite.STALE, tasks.save(task.copy(title = "修改后待办"), draft.id, draft.revision))
        } finally { db.close() }
    }

    @Test fun lastImportStepSurvivesRecreationAndExplainsAnUnsavedTimetable() {
        val context = activity.get()
        TjuImportProgress(context).record(TjuImportCheckpoint.READING)
        val recovered = TjuImportProgress(context).checkpoint.value
        assertEquals(TjuImportCheckpoint.READING, recovered)
        val notice = courseNotice(TimetableUiState(), recovered).orEmpty()
        assertTrue(notice.contains("TJU-07"))
        assertTrue(notice.contains("本学期尚无已保存的课表"))
    }

    private class SyntheticSchool(private val jpeg: ByteArray) : TjuTransport {
        override suspend fun get(url: URI): TjuResponse = when {
            TjuEndpoints.login(url) -> html(url, """
                <form id="loginForm" action="/cas/login" method="post">
                    <input type="hidden" name="lt" value="LT-fixture">
                    <input type="hidden" name="execution" value="e1s1">
                    <input type="hidden" name="_eventId" value="submit">
                    <input type="text" name="code"><img id="codeImage" src="/cas/code">
                </form>
            """.trimIndent())
            TjuEndpoints.captcha(url) -> TjuResponse(url, "image/jpeg", jpeg)
            url.path.endsWith("!innerIndex.action") -> html(url, """bg.form.addInput(form, "ids", "123");""")
            else -> html(url, "本科主修")
        }

        override suspend fun post(url: URI, fields: Map<String, String>): TjuResponse = when {
            TjuEndpoints.login(url) -> html(TjuEndpoints.home, "教务首页")
            url.path.endsWith("dataQuery.action") -> html(url, """{id:81,schoolYear:"2026-2027",name:"1"}""")
            else -> html(url, """
                <script>
                activity = new TaskActivity("1", "示例教师", "123(TEST)", "离散数学", "5", "北洋园 A201", "010000", null);
                index = 0 * unitCount + 0;
                table0.fillTable();
                </script>
            """.trimIndent())
        }

        private fun html(url: URI, text: String) = TjuResponse(url, "text/html; charset=UTF-8", text.toByteArray())
    }
}
