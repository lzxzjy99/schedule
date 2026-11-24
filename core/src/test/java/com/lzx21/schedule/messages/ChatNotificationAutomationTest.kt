package com.lzx21.schedule.messages

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lzx21.schedule.data.MessageBatchEntity
import com.lzx21.schedule.data.RoomEventRepository
import com.lzx21.schedule.data.RoomMessageRepository
import com.lzx21.schedule.data.TimetableDatabase
import com.lzx21.schedule.domain.messageimport.AnalyzeMessages
import com.lzx21.schedule.domain.messageimport.AnalysisPhase
import com.lzx21.schedule.domain.messageimport.EventSuggestion
import com.lzx21.schedule.domain.messageimport.MessageExtractor
import com.lzx21.schedule.domain.messageimport.MessageInput
import com.lzx21.schedule.domain.messageimport.MessageSource
import com.lzx21.schedule.platform.ai.AiSettings
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class ChatNotificationAutomationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: TimetableDatabase

    @Before fun setup() {
        db = Room.inMemoryDatabaseBuilder(context, TimetableDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
    }

    @After fun cleanup() { db.close() }

    @Test fun `retention prunes expired captured messages even when capture is disabled`() = runBlocking {
        val repo = RoomMessageRepository(db, RoomEventRepository(db))
        val expiredTime = Instant.now().minus(ChatNotificationAutomation.RETENTION_DAYS + 1, ChronoUnit.DAYS).toEpochMilli()
        val recentTime = Instant.now().minus(1, ChronoUnit.DAYS).toEpochMilli()
        db.messageDao().batch(
            MessageBatchEntity("expired", "h-expired", "旧消息", "2026-10-20", expiredTime,
                AnalysisPhase.QUEUED.name, 0, 45, null, MessageSource.WECHAT.name),
        )
        db.messageDao().batch(
            MessageBatchEntity("recent", "h-recent", "新消息", "2026-10-21", recentTime,
                AnalysisPhase.QUEUED.name, 0, 45, null, MessageSource.WECHAT.name),
        )
        val analyzer = AnalyzeMessages(repo, object : MessageExtractor {
            override suspend fun extract(input: MessageInput): List<EventSuggestion> = emptyList()
        })
        val automation = ChatNotificationAutomation(context, repo, analyzer, AiSettings(context))
        assertFalse(automation.settings.state.value.cloud)
        assertTrue(automation.settings.state.value.sources.isEmpty())

        automation.drainSafely()

        val remainingIds = repo.observe().first().batches.map { it.id }
        assertFalse("expired" in remainingIds)
        assertTrue("recent" in remainingIds)
    }
}
