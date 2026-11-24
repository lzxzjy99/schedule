package com.lzx21.schedule.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.reminder.*
import com.lzx21.schedule.domain.repository.EventSaveResult
import java.time.Instant
import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class RoomReminderStoreTest {
    private lateinit var db: TimetableDatabase
    @Before fun setup() { db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TimetableDatabase::class.java).build() }
    @After fun cleanup() { db.close() }
    @Test fun `saved personal events are in transactional source and removed items vanish`() = runBlocking {
        val event = PersonalEvent("e", "写作业", "", LocalDateTime.parse("2026-10-31T21:15"), 45)
        assertEquals(EventSaveResult.Saved, RoomEventRepository(db).save(event))
        val store = RoomReminderStore(db)
        assertEquals(listOf(event.copy(revision = 1)), store.snapshot().events)
        db.personalEventDao().delete(event.id)
        assertTrue(store.snapshot().events.isEmpty())
    }
    @Test fun `delivery transaction and manual stop cannot revive a dismissed receipt`() = runBlocking {
        val store = RoomReminderStore(db)
        val at = Instant.parse("2026-10-31T10:00:00Z")
        store.scheduleTest(at)
        val item = TestReminder(at)
        store.beginRinging(listOf(item, item))
        assertEquals(ReceiptState.RINGING, store.snapshot().receipts.single().state)
        store.dismiss(listOf(item.key))
        store.beginRinging(listOf(item))
        assertEquals(ReceiptState.DISMISSED, store.snapshot().receipts.single().state)
        assertTrue(ReminderRules.pending(store.snapshot(), ReminderRules.plan(store.snapshot())).isEmpty())
    }
    @Test fun `replacing pending test preserves currently ringing items and actual events`() = runBlocking {
        val store = RoomReminderStore(db)
        val first = Instant.parse("2026-10-31T10:00:00Z")
        store.scheduleTest(first)
        store.beginRinging(listOf(TestReminder(first)))
        store.scheduleTest(first.plusSeconds(30))
        store.scheduleTest(first.plusSeconds(60))
        val receipts = store.snapshot().receipts
        assertEquals(2, receipts.size)
        assertEquals(first.plusSeconds(60), receipts.single { it.state == ReceiptState.TEST_SCHEDULED }.trigger)
        assertEquals(first, receipts.single { it.state == ReceiptState.RINGING }.trigger)
    }
    @Test fun `notification only receipt survives new store and cannot be promoted to ringing`() = runBlocking {
        val store = RoomReminderStore(db)
        val item = TestReminder(Instant.parse("2026-10-31T10:00:00Z"))
        store.notifyOnly(listOf(item))
        val restored = RoomReminderStore(db)
        restored.beginRinging(listOf(item))
        assertEquals(ReceiptState.NOTIFIED, restored.snapshot().receipts.single().state)
        assertTrue(ReminderRules.ringing(restored.snapshot()).isEmpty())
    }

    @Test fun `routine dismiss and record prune receipts older than ninety days`() = runBlocking {
        val old = Instant.parse("2026-01-01T10:00:00Z")
        val fresh = Instant.parse("2026-10-31T10:00:00Z")
        val clock = com.lzx21.schedule.MutableClock(old)
        val store = RoomReminderStore(db, clock)
        val oldItem = TestReminder(old)
        store.notifyOnly(listOf(oldItem))
        store.dismiss(listOf(oldItem.key))
        clock.current = clock.current.plus(java.time.Duration.ofDays(91))
        store.notifyOnly(listOf(TestReminder(fresh)))
        val remaining = store.snapshot().receipts
        assertEquals(1, remaining.size)
        assertEquals(fresh, remaining.single().trigger)
    }
}
