package com.lzx21.schedule.platform.reminder

import android.content.Intent
import android.os.Looper
import com.lzx21.schedule.domain.model.AppSettings
import com.lzx21.schedule.domain.reminder.*
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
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
        controller.destroy()
    }
}

internal open class TestRingingService : ReminderRingingService() {
    val playback = FakePlayback()
    private val at = Instant.parse("2026-10-31T10:00:00Z")
    val memory = MemoryReminders(ReminderSource(AppSettings(), null,
        receipts = listOf(ReminderReceipt(TestReminder(at).key, at, ReceiptState.RINGING))))
    override fun createSound(): AlarmPlayback = playback
    override fun reminderStore() = memory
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
