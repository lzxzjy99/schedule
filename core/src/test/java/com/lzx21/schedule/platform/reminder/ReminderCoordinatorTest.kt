package com.lzx21.schedule.platform.reminder

import com.lzx21.schedule.MutableClock
import com.lzx21.schedule.coursePlan
import com.lzx21.schedule.courseText
import com.lzx21.schedule.domain.model.*
import com.lzx21.schedule.domain.reminder.*
import com.lzx21.schedule.domain.repository.ReminderStore
import java.time.Instant
import java.time.LocalDateTime
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ReminderCoordinatorTest {
    private val settings = AppSettings()
    private val plan = coursePlan(courseText())
    private val store = MemoryReminders(ReminderSource(settings, SavedTimetable(settings.semester, plan.courses, plan.meetings, 1)))
    private val clock = MutableClock(Instant.parse("2026-10-19T01:00:00Z"))
    private val device = FakeDevice()
    private val coordinator = ReminderCoordinator(store, device, clock)

    @Test fun `delivery marks receipts rings and installs following alarm with restart deduplication`() = runTest {
        coordinator.reconcile()
        val next = Instant.parse("2026-10-19T01:25:00Z")
        assertEquals(next, device.scheduled)
        clock.current = next
        coordinator.reconcile(next)
        assertEquals(1, device.ringing.size)
        assertEquals(Instant.parse("2026-10-26T01:25:00Z"), device.scheduled)
        assertEquals(ReminderMode.RINGING, coordinator.status.value.mode)
        val key = device.ringing.single().key
        store.dismiss(listOf(key))
        ReminderCoordinator(store, device, clock).reconcile(next, true)
        assertTrue(device.ringing.isEmpty())
        assertEquals(1, store.deliveries)
    }
    @Test fun `changed lead calendar disabled or deleted target rejects stale alarm and stops ringing`() = runTest {
        coordinator.reconcile()
        val old = device.scheduled!!
        clock.current = old
        store.source = store.source.copy(settings = settings.copy(reminderMinutes = 10))
        coordinator.reconcile(old)
        assertTrue(device.ringing.isEmpty())
        assertEquals(old.plusSeconds(1200), device.scheduled)
        clock.current = device.scheduled!!
        coordinator.reconcile(clock.current)
        assertEquals(1, device.ringing.size)
        store.source = store.source.copy(timetable = null)
        coordinator.reconcile()
        assertNull(device.scheduled)
        assertTrue(device.ringing.isEmpty())
        assertTrue(store.source.receipts.all { it.state == ReceiptState.DISMISSED })
    }
    @Test fun `notification and exact access must both be granted without silent approximate fallback`() = runTest {
        device.capability = ReminderAccess(true, false)
        coordinator.reconcile()
        assertNull(device.scheduled)
        assertEquals(ReminderMode.EXACT_REQUIRED, coordinator.status.value.mode)
        device.capability = ReminderAccess(false, true)
        coordinator.reconcile()
        assertEquals(ReminderMode.BLOCKED, coordinator.status.value.mode)
    }
    @Test fun `a brief late alarm catches up but stale expired target never rings`() = runTest {
        coordinator.reconcile()
        val next = device.scheduled!!
        clock.current = next.plusSeconds(1800)
        coordinator.reconcile(next)
        assertEquals(1, device.ringing.size)
        store.dismiss(device.ringing.map { it.key })
        coordinator.reconcile()
        val following = device.scheduled!!
        clock.current = following.plusSeconds(2100)
        coordinator.reconcile(following)
        assertTrue(device.ringing.isEmpty())
    }
    @Test fun `playback failure retains next alarm and durable ringing for foreground retry`() = runTest {
        coordinator.reconcile()
        clock.current = device.scheduled!!
        device.startFails = true
        coordinator.reconcile(clock.current)
        assertEquals(Instant.parse("2026-10-26T01:25:00Z"), device.scheduled)
        assertEquals(ReminderMode.FAILED, coordinator.status.value.mode)
        assertEquals(1, store.source.receipts.count { it.state == ReceiptState.RINGING })
        device.startFails = false
        coordinator.reconcile(allowStart = true)
        assertEquals(1, device.ringing.size)
    }
    @Test fun `boot restoration schedules an exact wakeup instead of directly starting media service`() = runTest {
        val item = ReminderRules.plan(store.source).last()
        store.beginRinging(listOf(item))
        device.requiresForeground = true
        coordinator.reconcile()
        assertEquals(clock.current.plusSeconds(2), device.scheduled)
        assertFalse(device.allowed)
        clock.current = device.scheduled!!
        coordinator.reconcile(clock.current)
        assertTrue(device.allowed)
        assertEquals(1, device.ringing.size)
    }
    @Test fun `personal events schedule ten minutes early and updates immediately invalidate old ringing`() = runTest {
        val event = PersonalEvent("a", "开会", "", LocalDateTime.parse("2026-10-19T09:15"), 30)
        store.source = store.source.copy(timetable = null, events = listOf(event))
        coordinator.reconcile()
        assertEquals(Instant.parse("2026-10-19T01:05:00Z"), device.scheduled)
        clock.current = device.scheduled!!
        coordinator.reconcile(clock.current)
        assertTrue(device.ringing.single() is EventReminder)
        store.source = store.source.copy(events = listOf(event.copy(start = event.start.plusHours(1))))
        coordinator.reconcile()
        assertTrue(device.ringing.isEmpty())
        assertEquals(Instant.parse("2026-10-19T02:05:00Z"), device.scheduled)
    }
    @Test fun `test uses actual alarm planning and persistent receipt without altering courses`() = runTest {
        coordinator.test(30)
        val testAt = clock.current.plusSeconds(30)
        assertEquals(testAt, device.scheduled)
        clock.current = testAt
        coordinator.reconcile(testAt)
        assertTrue(device.ringing.single() is TestReminder)
        assertNotNull(store.source.timetable)
        assertEquals(Instant.parse("2026-10-19T01:25:00Z"), device.scheduled)
    }
    @Test fun `valid ringing continues before event end until a manual stop`() = runTest {
        coordinator.reconcile()
        clock.current = device.scheduled!!
        coordinator.reconcile(clock.current)
        clock.current = device.ringing.single().end.minusMillis(1)
        coordinator.reconcile(allowStart = true)
        assertEquals(1, device.ringing.size)
        store.dismiss(device.ringing.map { it.key })
        coordinator.reconcile()
        assertTrue(device.ringing.isEmpty())
        assertEquals(ReceiptState.DISMISSED, store.source.receipts.single().state)
    }
    @Test fun `ringing expires and is dismissed at event end including after restart`() = runTest {
        coordinator.reconcile()
        clock.current = device.scheduled!!
        coordinator.reconcile(clock.current)
        val item = device.ringing.single()
        clock.current = item.end
        ReminderCoordinator(store, device, clock).reconcile(allowStart = true)
        assertTrue(device.ringing.isEmpty())
        assertEquals(ReceiptState.DISMISSED, store.source.receipts.single().state)
        clock.current = item.end.plusSeconds(8 * 3600)
        coordinator.reconcile(allowStart = true)
        assertTrue(device.ringing.isEmpty())
        assertEquals(1, store.deliveries)
    }
    @Test fun `occupied delivery only notifies once and never rings later when free or after restart`() = runTest {
        val busy = PersonalEvent("busy", "上一个日程", "", LocalDateTime.parse("2026-10-19T09:00"), 30)
        store.source = store.source.copy(events = listOf(busy), settings = settings.copy(eventRemindersEnabled = false))
        coordinator.reconcile()
        val next = device.scheduled!!
        clock.current = next
        coordinator.reconcile(next)
        assertTrue(device.ringing.isEmpty())
        assertEquals(1, device.notified.size)
        assertEquals(1, device.quietDeliveries)
        assertEquals(ReceiptState.NOTIFIED, store.source.receipts.single().state)
        clock.current = next.plusSeconds(600)
        store.source = store.source.copy(events = emptyList())
        ReminderCoordinator(store, device, clock).reconcile(next, true)
        assertTrue(device.ringing.isEmpty())
        assertEquals(1, device.quietDeliveries)
        store.source = store.source.copy(timetable = null)
        coordinator.reconcile()
        assertTrue(device.notified.isEmpty())
    }

    @Test fun `storage and scheduling errors expose failure`() = runTest {
        device.scheduleFails = true
        coordinator.reconcile()
        assertEquals(ReminderMode.FAILED, coordinator.status.value.mode)
        device.scheduleFails = false
        store.readFails = true
        coordinator.reconcile()
        assertNull(device.scheduled)
        assertEquals(ReminderMode.FAILED, coordinator.status.value.mode)
    }
    private class FakeDevice : ReminderDevice {
        var capability = ReminderAccess(true, true)
        var scheduled: Instant? = null
        var ringing = emptyList<TimedReminder>()
        var scheduleFails = false
        var startFails = false
        var requiresForeground = false
        var allowed = false
        var notified = emptyList<TimedReminder>()
        var quietDeliveries = 0
        override fun syncNotified(valid: List<TimedReminder>, deliver: List<TimedReminder>) {
            notified = valid
            quietDeliveries += deliver.size
        }
        override fun access() = capability
        override fun schedule(at: Instant) { if (scheduleFails) error("alarm"); scheduled = at }
        override fun cancel() { scheduled = null }
        override fun syncRinging(items: List<TimedReminder>, allowStart: Boolean): Boolean {
            allowed = allowStart
            if (items.isNotEmpty() && (startFails || requiresForeground && !allowStart)) return false
            ringing = items
            return true
        }
    }
}

internal class MemoryReminders(var source: ReminderSource) : ReminderStore {
    override val changes = flowOf(Unit)
    var deliveries = 0
    var readFails = false
    override suspend fun snapshot(): ReminderSource { if (readFails) error("storage"); return source }
    override suspend fun beginRinging(items: List<TimedReminder>) {
        if (items.isEmpty()) return
        deliveries++
        val existing = source.receipts.associateBy { it.key }.toMutableMap()
        items.forEach { if (existing[it.key]?.state != ReceiptState.DISMISSED) existing[it.key] = ReminderReceipt(it.key, it.trigger, ReceiptState.RINGING) }
        source = source.copy(receipts = existing.values.toList())
    }
    override suspend fun notifyOnly(items: List<TimedReminder>) {
        val existing = source.receipts.associateBy { it.key }.toMutableMap()
        items.forEach { if (existing[it.key] == null || existing[it.key]?.state == ReceiptState.TEST_SCHEDULED)
            existing[it.key] = ReminderReceipt(it.key, it.trigger, ReceiptState.NOTIFIED) }
        source = source.copy(receipts = existing.values.toList())
    }
    override suspend fun dismiss(keys: List<String>) { source = source.copy(receipts = source.receipts.map { if (it.key in keys) it.copy(state = ReceiptState.DISMISSED) else it }) }
    override suspend fun scheduleTest(at: Instant) { source = source.copy(receipts = source.receipts.filter { it.state != ReceiptState.TEST_SCHEDULED } + ReminderReceipt(TestReminder(at).key, at, ReceiptState.TEST_SCHEDULED)) }
}
