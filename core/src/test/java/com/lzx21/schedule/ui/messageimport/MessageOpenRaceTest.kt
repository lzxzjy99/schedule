package com.lzx21.schedule.ui.messageimport

import android.content.Context
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lzx21.schedule.FakeEventRepository
import com.lzx21.schedule.data.DeadlineWrite
import com.lzx21.schedule.data.RoomDeadlineRepository
import com.lzx21.schedule.data.RoomMessageRepository
import com.lzx21.schedule.data.TimetableDatabase
import com.lzx21.schedule.domain.messageimport.*
import com.lzx21.schedule.domain.model.*
import com.lzx21.schedule.domain.repository.*
import com.lzx21.schedule.platform.ai.AiSettings
import com.lzx21.schedule.ui.agenda.DeadlineEditorViewModel
import com.lzx21.schedule.ui.events.EventEditorViewModel
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class MessageOpenRaceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val models = ViewModelStore()
    private val date = LocalDate.of(2026, 10, 20)

    @Before fun setup() { Dispatchers.setMain(StandardTestDispatcher()) }
    @After fun cleanup() { models.clear(); Dispatchers.resetMain() }

    @Test fun `rapid open requests keep only the latest saved draft`() = runTest {
        val firstGate = CompletableDeferred<Unit>()
        val firstDraft = MessageDraft("first", "b1", "先打开的日程", "", date.atTime(9, 0), 45, "先打开的日程",
            SuggestionKind.EVENT, emptySet(), 1, "message:first", false)
        val secondDraft = MessageDraft("second", "b1", "后打开的日程", "", date.atTime(14, 0), 45, "后打开的日程",
            SuggestionKind.EVENT, emptySet(), 1, "message:second", false)
        val inbox = MutableStateFlow(MessageInbox(listOf(MessageBatch("b1", "text", date, 1L, AnalysisPhase.READY, 1, 45, null)),
            listOf(firstDraft, secondDraft)))
        val repo = object : MessageRepository {
            override fun observe(): Flow<MessageInbox> = inbox
            override suspend fun prepare(input: MessageInput, defaultDuration: Int) = error("unused")
            override suspend fun finish(batch: MessageBatch, events: List<EventSuggestion>) = true
            override suspend fun fail(batch: MessageBatch, issue: AiIssue) {}
            override suspend fun edit(id: String, event: PersonalEvent, startKnown: Boolean) = EventSaveResult.Saved
            override suspend fun confirm(id: String, event: PersonalEvent, conflicts: List<ScheduleConflict>) = EventSaveResult.Saved
            override suspend fun ignore(id: String, revision: Long) {}
            override suspend fun dismissBatch(id: String) {}
            override suspend fun clear() {}
            override suspend fun savedEvent(id: String): PersonalEvent? {
                if (id == "first") firstGate.await()
                return inbox.value.drafts.firstOrNull { it.id == id }?.event(date)?.copy(revision = 1)
            }
        }
        val events = FakeEventRepository()
        val model = MessageImportViewModel(repo, AnalyzeMessages(repo, object : MessageExtractor {
            override suspend fun extract(input: MessageInput) = emptyList<EventSuggestion>()
        }), events, AiSettings(context)).also { models.put("import", it) }
        val editor = EventEditorViewModel(model.editorRepository).also { models.put("editor", it) }

        model.open(firstDraft, DraftEditMode.SAVED, editor)
        runCurrent()
        model.open(secondDraft, DraftEditMode.SAVED, editor)
        runCurrent()
        assertEquals("message:second", editor.state.value?.event?.id)
        firstGate.complete(Unit)
        runCurrent()
        assertEquals("message:second", editor.state.value?.event?.id)
        assertNull(model.notice.value)
    }

    @Test fun `deadline open cancels superseded async lookup cleanly`() = runTest {
        val db = Room.inMemoryDatabaseBuilder(context, TimetableDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        try {
            val base = RoomDeadlineRepository(db)
            val savedTask = DeadlineTask("deadline:slow", "旧待办", DeadlineAt(date))
            assertEquals(DeadlineWrite.SAVED, base.save(savedTask))
            val count = AtomicInteger()
            val deadlines = DeadlineEditorViewModel(base).also { models.put("deadlines", it) }
            val savedDraft = MessageDraft("slow", "b1", "旧待办", "", null, 45, "旧待办",
                SuggestionKind.DEADLINE, setOf(DraftIssue.DEADLINE), 1, savedTask.id, false, DeadlineAt(date))
            val quickDraft = MessageDraft("quick", "b1", "新待办", "", null, 45, "新待办",
                SuggestionKind.DEADLINE, setOf(DraftIssue.DEADLINE), 0, null, false, DeadlineAt(date.plusDays(1)))
            deadlines.open(savedDraft, date)
            deadlines.open(quickDraft, date)
            runCurrent()
            assertEquals("deadline:quick", deadlines.editor.value?.task?.id)
            assertEquals(0, count.get())
        } finally {
            db.close()
        }
    }
}
