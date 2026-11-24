package com.lzx21.schedule.platform.reminder

import android.content.Intent
import android.os.Looper
import com.lzx21.schedule.domain.model.AppSettings
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.reminder.*
import com.lzx21.schedule.domain.time.SchoolEnvironment
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
@OptIn(ExperimentalCoroutinesApi::class)
class ReminderRingingServiceTest {
    @Test fun `sticky restart reloads active receipt and stop persists dismissal before shutdown`() = runBlocking<Unit> {
        val controller = Robolectric.buildService(TestRingingService::class.java).create()
        val service = controller.get()
        service.onStartCommand(null, 0, 1)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, service.playback.starts)
        assertTrue(service.playback.playing)
        assertNotNull(shadowOf(service).lastForegroundNotification)
        service.onStartCommand(Intent().setAction(RingingNotification.STOP), 0, 2)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(service.playback.playing)
        assertEquals(ReceiptState.DISMISSED, service.memory.snapshot().receipts.single().state)
        service.onStartCommand(null, 0, 3)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(service.playback.playing)
        assertEquals(1, service.playback.starts)
        controller.destroy()
    }
    @Test fun `denied boot restore stops without crashing or consuming ringing receipt`() = runBlocking<Unit> {
        val controller = Robolectric.buildService(DeniedRingingService::class.java).create()
        val service = controller.get()
        assertEquals(android.app.Service.START_NOT_STICKY, service.onStartCommand(null, 0, 1))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, service.playback.starts)
        assertEquals(ReceiptState.RINGING, service.memory.snapshot().receipts.single().state)
        controller.destroy()
    }
    @Test fun `invalidated receipt never starts audio and destruction releases the player`() {
        val controller = Robolectric.buildService(TestRingingService::class.java).create()
        val service = controller.get()
        service.memory.source = service.memory.source.copy(receipts = emptyList())
        service.onStartCommand(Intent(), 0, 1)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, service.playback.starts)
        controller.destroy()
        assertTrue(service.playback.stops > 0)
        assertFalse(ReminderRingingService.running)
    }
    @Test fun `playback failure keeps an actionable foreground notification with manual stop`() {
        val controller = Robolectric.buildService(TestRingingService::class.java).create()
        val service = controller.get()
        service.playback.succeeds = false
        service.onStartCommand(Intent(), 0, 1)
        shadowOf(Looper.getMainLooper()).idle()
        val manager = service.getSystemService(android.app.NotificationManager::class.java)
        val note = shadowOf(manager).getNotification(RingingNotification.ID)
        assertEquals(service.getString(com.lzx21.schedule.core.R.string.ringing_sound_failed), note.extras.getString(android.app.Notification.EXTRA_TITLE))
        assertEquals(RingingNotification.STOP, shadowOf(note.actions.single().actionIntent).savedIntent.action)
        val stop = shadowOf(note.actions.single().actionIntent)
        assertTrue(stop.isBroadcast)
        assertTrue(stop.isImmutable)
        assertEquals(CourseReminderReceiver::class.java.name, stop.savedIntent.component!!.className)
        assertEquals(note.actions.single().actionIntent, note.deleteIntent)
        controller.destroy()
    }
    @Test fun `fifteen minute timeout dismisses ringing and a sticky restart stays silent`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val controller = Robolectric.buildService(TestRingingService::class.java).create()
        val service = controller.get()
        try {
            val event = PersonalEvent("long", "Long event", "", service.at.atZone(SchoolEnvironment.calendar.zone).toLocalDateTime(), 120)
            service.memory.source = ReminderSource(AppSettings(), null, events = listOf(event))
            service.memory.beginRinging(ReminderRules.plan(service.memory.source))
            service.onStartCommand(null, 0, 1)
            runCurrent()
            assertTrue(service.playback.playing)
            advanceTimeBy(ReminderRules.MAX_RINGING_MILLIS - 1)
            runCurrent()
            assertTrue(service.playback.playing)
            advanceTimeBy(1)
            runCurrent()
            assertFalse(service.playback.playing)
            assertEquals(ReceiptState.DISMISSED, service.memory.snapshot().receipts.single().state)
            assertTrue(shadowOf(service).isStoppedBySelf)
            service.onStartCommand(null, 0, 2)
            runCurrent()
            assertFalse(service.playback.playing)
            assertEquals(1, service.playback.starts)
        } finally { controller.destroy(); Dispatchers.resetMain() }
    }
    @Test fun `updated ringing cancels the previous timer and stops at latest item end`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val controller = Robolectric.buildService(TestRingingService::class.java).create()
        val service = controller.get()
        try {
            service.onStartCommand(null, 0, 1)
            runCurrent()
            advanceTimeBy(60_000)
            service.at = service.at.plusSeconds(60)
            service.memory.beginRinging(listOf(TestReminder(service.at)))
            service.onStartCommand(null, 0, 2)
            runCurrent()
            advanceTimeBy(60_000)
            runCurrent()
            assertTrue(service.playback.playing)
            advanceTimeBy(60_000)
            runCurrent()
            assertFalse(service.playback.playing)
            assertTrue(service.memory.snapshot().receipts.all { it.state == ReceiptState.DISMISSED })
        } finally { controller.destroy(); Dispatchers.resetMain() }
    }
    @Test fun `sticky restart does not play an expired test reminder`() {
        val controller = Robolectric.buildService(TestRingingService::class.java).create()
        val service = controller.get()
        service.at = service.at.plusSeconds(120)
        service.onStartCommand(null, 0, 1)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, service.playback.starts)
        assertFalse(service.playback.playing)
        controller.destroy()
    }
}

internal open class TestRingingService : ReminderRingingService() {
    val playback = FakePlayback()
    var at = Instant.parse("2026-10-31T10:00:00Z")
    val memory = MemoryReminders(ReminderSource(AppSettings(), null,
        receipts = listOf(ReminderReceipt(TestReminder(at).key, at, ReceiptState.RINGING))))
    override fun createSound(): AlarmPlayback = playback
    override fun reminderStore() = memory
    override fun currentTime() = at
}
class FakePlayback : AlarmPlayback {
    var starts = 0
    var stops = 0
    var playing = false
    var succeeds = true
    override fun start(): Boolean { starts++; playing = succeeds; return succeeds }
    override fun stop() { stops++; playing = false }
}

internal class DeniedRingingService : TestRingingService() {
    override fun enterForeground() { throw IllegalStateException("test boot restriction") }
}
