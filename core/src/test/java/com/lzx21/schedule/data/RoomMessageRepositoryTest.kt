package com.lzx21.schedule.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lzx21.schedule.domain.messageimport.*
import com.lzx21.schedule.domain.repository.*
import java.time.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28], manifest=Config.NONE)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class RoomMessageRepositoryTest {
    private lateinit var db: TimetableDatabase
    private lateinit var events: RoomEventRepository
    private lateinit var repo: RoomMessageRepository
    private val date=LocalDate.of(2026,11,17)
    private val input=MessageInput("明天下午讨论",date)
    private val suggestion=EventSuggestion("讨论","图书馆",date.plusDays(1).atTime(15,0),60,input.text,SuggestionKind.EVENT)
    @Before fun setup() {
        db=Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(),TimetableDatabase::class.java).build()
        events=RoomEventRepository(db); repo=RoomMessageRepository(db,events)
    }
    @After fun cleanup() { db.close() }
    private suspend fun draft()=repo.observe().first().drafts.single()
    private suspend fun ready(value: EventSuggestion=suggestion): MessageDraft {
        val batch=repo.prepare(input,45); assertTrue(repo.finish(batch,listOf(value))); return draft()
    }
    @Test fun `draft edits survive repository recreation and repeated recognition`()= runBlocking {
        val initial=ready(suggestion.copy(start=null,duration=null))
        assertTrue(DraftIssue.DEFAULT_DURATION in initial.issues)
        assertEquals(EventSaveResult.Saved,repo.edit(initial.id,initial.event(date).copy(title="修改后"),false))
        repo=RoomMessageRepository(db,events)
        assertEquals("修改后",draft().title); assertNull(draft().start)
        val batch=repo.prepare(input,90)
        assertEquals(AnalysisPhase.READY,batch.phase)
        assertFalse(repo.finish(batch,listOf(suggestion)))
        assertEquals("修改后",draft().title)
        assertEquals(EventSaveResult.Stale,repo.edit(initial.id,initial.event(date),true))
    }
    @Test fun `confirmation is idempotent and preserves later edits and deletion`()=runBlocking {
        val initial=ready(); val event=initial.event(date)
        assertEquals(EventSaveResult.Saved,repo.confirm(initial.id,event,emptyList()))
        val saved=repo.savedEvent(initial.id)!!
        assertEquals(EventSaveResult.Saved,events.save(saved.copy(title="用户再次修改")))
        assertEquals(EventSaveResult.Saved,repo.confirm(initial.id,event,emptyList()))
        assertEquals("用户再次修改",repo.savedEvent(initial.id)!!.title)
        assertEquals(EventDeleteResult.DELETED,events.delete(saved.id,2))
        assertEquals(EventSaveResult.Saved,repo.confirm(initial.id,event,emptyList()))
        assertNull(repo.savedEvent(initial.id)); assertNotNull(draft().savedEventId)
    }
    @Test fun `receipt failure rolls back event and candidate together`()=runBlocking {
        val initial=ready()
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER reject_receipt BEFORE UPDATE ON message_drafts WHEN NEW.savedEventId IS NOT NULL BEGIN SELECT RAISE(ABORT, 'test'); END")
        assertEquals(EventSaveResult.Failed,repo.confirm(initial.id,initial.event(date),emptyList()))
        assertNull(db.personalEventDao().find(initial.event(date).id)); assertNull(draft().savedEventId)
    }
    @Test fun `existing conflicts use original event rules and confirmation`()=runBlocking {
        val initial=ready(); val event=initial.event(date)
        events.save(event.copy(id="other"))
        val result=repo.confirm(initial.id,event,emptyList()) as EventSaveResult.Conflicts
        assertNull(draft().savedEventId)
        assertEquals(EventSaveResult.Saved,repo.confirm(initial.id,event,result.items))
        assertNotNull(repo.savedEvent(initial.id))
    }
    @Test fun `clearing source records preserves confirmed personal events`()=runBlocking {
        val initial=ready(); repo.confirm(initial.id,initial.event(date),emptyList())
        repo.clear()
        assertTrue(repo.observe().first().batches.isEmpty()); assertTrue(repo.observe().first().drafts.isEmpty())
        assertNotNull(db.personalEventDao().find(initial.event(date).id))
    }
    @Test fun `stale response and ignored candidate cannot replace edited work`()=runBlocking {
        val old=repo.prepare(input,45); repo.fail(old,AiIssue.NETWORK)
        val retry=repo.prepare(input,45)
        assertEquals(old.id,retry.id); assertTrue(retry.attempt>old.attempt)
        assertFalse(repo.finish(old,listOf(suggestion)))
        assertTrue(repo.finish(retry,listOf(suggestion)))
        val initial=draft(); repo.ignore(initial.id,initial.revision)
        assertEquals(EventSaveResult.Stale,repo.confirm(initial.id,initial.event(date),emptyList()))
    }
    @Test fun `analyzer caches ready work and date change creates new batch`()=runBlocking {
        var calls=0
        val analyzer=AnalyzeMessages(repo,object: MessageExtractor {
            override suspend fun extract(input: MessageInput): List<EventSuggestion> { calls++; return listOf(suggestion) }
        })
        val first=analyzer.run(input,45)
        assertEquals(first,analyzer.run(input.copy(text="  ${input.text}  "),45)); assertEquals(1,calls)
        assertNotEquals(first,analyzer.run(input.copy(date=date.plusDays(1)),45)); assertEquals(2,calls)
    }
    @Test fun `cancellation is persisted and concurrent requests do not duplicate paid calls`()=runBlocking {
        val entered=CompletableDeferred<Unit>()
        val analyzer=AnalyzeMessages(repo,object:MessageExtractor {
            override suspend fun extract(input:MessageInput):List<EventSuggestion> { entered.complete(Unit); awaitCancellation() }
        })
        val job=launch { analyzer.run(input,45) }; entered.await()
        try { analyzer.run(input,45); fail() } catch(e:AiException) { assertEquals(AiIssue.BUSY,e.issue) }
        job.cancelAndJoin()
        val batch=repo.observe().first().batches.single()
        assertEquals(AnalysisPhase.FAILED,batch.phase); assertEquals(AiIssue.CANCELLED,batch.error)
        assertTrue(repo.observe().first().drafts.isEmpty())
    }
    @Test fun `AI failure stays a failure rather than zero suggestions`()=runBlocking {
        val analyzer=AnalyzeMessages(repo,object:MessageExtractor {
            override suspend fun extract(input:MessageInput):List<EventSuggestion> = throw AiException(AiIssue.RESPONSE)
        })
        try { analyzer.run(input,45); fail() } catch(e:AiException) { assertEquals(AiIssue.RESPONSE,e.issue) }
        assertEquals(AiIssue.RESPONSE,repo.observe().first().batches.single().error)
    }
    @Test fun `confirming an already confirmed draft with modified fields returns stale`()=runBlocking {
        val initial=ready(); val event=initial.event(date)
        assertEquals(EventSaveResult.Saved,repo.confirm(initial.id,event,emptyList()))
        assertEquals(EventSaveResult.Stale,repo.confirm(initial.id,event.copy(title="篡改后的新标题"),emptyList()))
        assertEquals(suggestion.title,repo.savedEvent(initial.id)!!.title)
    }
}
