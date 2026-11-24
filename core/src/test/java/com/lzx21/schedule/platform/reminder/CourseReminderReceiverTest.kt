package com.lzx21.schedule.platform.reminder

import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lzx21.schedule.CoreAppHost
import com.lzx21.schedule.CoreContainer
import com.lzx21.schedule.data.RoomReminderStore
import com.lzx21.schedule.data.TimetableDatabase
import com.lzx21.schedule.domain.reminder.*
import com.lzx21.schedule.domain.repository.ReminderStore
import java.lang.reflect.Proxy
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.*
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = ReminderReceiverApplication::class)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
@OptIn(ExperimentalCoroutinesApi::class)
class CourseReminderReceiverTest {
    private val context = ApplicationProvider.getApplicationContext<ReminderReceiverApplication>()
    private val at = Instant.parse("2026-10-31T10:00:00Z")
    private lateinit var db: TimetableDatabase
    private lateinit var store: ReminderStore
    private lateinit var coordinator: ReminderCoordinator
    private val ringingSyncs = mutableListOf<Pair<List<TimedReminder>, Boolean>>()

    @Before fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = Room.inMemoryDatabaseBuilder(context, TimetableDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        store = RoomReminderStore(db)
        val android = AndroidReminders(context)
        val device = object : ReminderDevice by android {
            override fun syncRinging(items: List<TimedReminder>, allowStart: Boolean): Boolean {
                ringingSyncs += items to allowStart
                return android.syncRinging(items, allowStart)
            }
        }
        coordinator = ReminderCoordinator(store, device, Clock.fixed(at, ZoneOffset.UTC))
        context.coreContainer = Proxy.newProxyInstance(CoreContainer::class.java.classLoader,
            arrayOf(CoreContainer::class.java)) { _, method, _ ->
            when (method.name) {
                "getReminderStore" -> store
                "getReminders" -> coordinator
                "getMainActivityClass" -> ReminderRingingActivity::class.java
                "getSettingsActivityClass" -> ReminderRingingActivity::class.java
                else -> error("Unexpected container access: ${method.name}")
            }
        } as CoreContainer
    }

    @After fun cleanup() { db.close(); Dispatchers.resetMain() }

    @Test(timeout = 10_000) fun `stop broadcast dismisses only ringing reconciles and never starts a background service`() = runBlocking<Unit> {
        val ringing = listOf(TestReminder(at), TestReminder(at.minusSeconds(10)))
        val quiet = TestReminder(at.minusSeconds(20))
        store.beginRinging(ringing)
        store.notifyOnly(listOf(quiet))
        store.scheduleTest(at.plusSeconds(60))
        val receiver = CourseReminderReceiver()
        androidx.core.content.ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(RingingNotification.STOP),
            androidx.core.content.ContextCompat.RECEIVER_EXPORTED,
        )
        try {
            context.sendBroadcast(Intent(RingingNotification.STOP))
            // Both the empty ringing sync and the receiver's finally block stop the service.
            val stopped = mutableListOf<Intent>()
            try {
                withTimeout(5_000) {
                    while (stopped.size < 2) {
                        shadowOf(Looper.getMainLooper()).idle()
                        context.stops.tryReceive().getOrNull()?.let { stopped += it; continue }
                        delay(10)
                    }
                }
            } catch (error: Throwable) {
                throw AssertionError(
                    "stopped=${stopped.size}, ringingSyncs=${ringingSyncs.size}, status=${coordinator.status.value}",
                    error,
                )
            }
            stopped.forEach { assertEquals(ReminderRingingService::class.java.name, it.component!!.className) }
            val receipts = store.snapshot().receipts.associateBy { it.key }
            ringing.forEach { assertEquals(ReceiptState.DISMISSED, receipts.getValue(it.key).state) }
            assertEquals(ReceiptState.NOTIFIED, receipts.getValue(quiet.key).state)
            assertEquals(ReceiptState.TEST_SCHEDULED, receipts.getValue(TestReminder(at.plusSeconds(60)).key).state)
            assertEquals(listOf(emptyList<TimedReminder>() to false), ringingSyncs)
            assertEquals(ReminderMode.SCHEDULED, coordinator.status.value.mode)
            assertTrue(shadowOf(receiver).wentAsync())
            assertNull(shadowOf(context).nextStartedService)
        } finally { context.unregisterReceiver(receiver) }
    }

    @Test(timeout = 10_000) fun `stop broadcast still stops service if reading durable receipts fails`() = runBlocking<Unit> {
        store = object : ReminderStore by store {
            override suspend fun snapshot(): ReminderSource = error("storage failure")
        }
        val receiver = CourseReminderReceiver()
        androidx.core.content.ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(RingingNotification.STOP),
            androidx.core.content.ContextCompat.RECEIVER_EXPORTED,
        )
        try {
            context.sendBroadcast(Intent(RingingNotification.STOP))
            val stop = withTimeout(5_000) {
                while (true) {
                    shadowOf(Looper.getMainLooper()).idle()
                    context.stops.tryReceive().getOrNull()?.let { return@withTimeout it }
                    delay(10)
                }
                @Suppress("UNREACHABLE_CODE")
                error("unreachable")
            }
            assertEquals(ReminderRingingService::class.java.name, stop.component!!.className)
            assertTrue(ringingSyncs.isEmpty())
            assertNull(shadowOf(context).nextStartedService)
        } finally { context.unregisterReceiver(receiver) }
    }
}

class ReminderReceiverApplication : Application(), CoreAppHost {
    override lateinit var coreContainer: CoreContainer
    val stops = Channel<Intent>(Channel.UNLIMITED)
    override fun stopService(service: Intent): Boolean {
        stops.trySend(service)
        return super.stopService(service)
    }
}
