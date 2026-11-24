package com.lzx21.schedule.domain.reminder

import com.lzx21.schedule.domain.model.AppSettings
import com.lzx21.schedule.domain.model.PersonalEvent
import java.time.Instant
import java.time.LocalDateTime
import org.junit.Assert.*
import org.junit.Test

class EventRemindersTest {
    private val event = PersonalEvent("one", "写作业", "图书馆", LocalDateTime.parse("2026-10-31T18:00"), 60)
    private val source = ReminderSource(AppSettings(remindersEnabled = false), null, listOf(event))
    @Test fun `personal event defaults to ten minutes and is independent of school term`() {
        val item = ReminderRules.plan(source).single() as EventReminder
        assertEquals(Instant.parse("2026-10-31T09:50:00Z"), item.trigger)
        assertEquals(listOf(item), ReminderRules.plan(source.copy(settings = source.settings.copy(term = 2))))
        assertTrue(ReminderRules.plan(source.copy(settings = source.settings.copy(eventRemindersEnabled = false))).isEmpty())
    }
    @Test fun `cross midnight zero lead and multiple simultaneous events use the same rules`() {
        val midnight = event.copy(start = event.start.withHour(0).withMinute(5))
        val item = ReminderRules.plan(source.copy(events = listOf(midnight))).single()
        assertEquals(Instant.parse("2026-10-30T15:55:00Z"), item.trigger)
        val zero = source.copy(settings = source.settings.copy(eventReminderMinutes = 0), events = listOf(event, event.copy(id = "two")))
        val plan = ReminderRules.plan(zero)
        assertEquals(plan.first().start, plan.first().trigger)
        assertEquals(2, ReminderRules.due(plan, plan.first().trigger, plan.first().trigger).size)
    }
    @Test fun `dismissed and ringing receipts never enter pending even after restart`() {
        val item = ReminderRules.plan(source).single()
        for (state in listOf(ReceiptState.DISMISSED, ReceiptState.RINGING)) {
            val stored = source.copy(receipts = listOf(ReminderReceipt(item.key, item.trigger, state)))
            assertTrue(ReminderRules.pending(stored, ReminderRules.plan(stored)).isEmpty())
            assertEquals(if (state == ReceiptState.RINGING) listOf(item) else emptyList<TimedReminder>(), ReminderRules.ringing(stored))
        }
    }
    @Test fun `renaming keeps identity but moving or changing advance time creates new target`() {
        val item = ReminderRules.plan(source).single()
        assertEquals(item.key, ReminderRules.plan(source.copy(events = listOf(event.copy(title = "开会", revision = 5)))).single().key)
        assertNotEquals(item.key, ReminderRules.plan(source.copy(events = listOf(event.copy(start = event.start.plusMinutes(30))))).single().key)
        assertNotEquals(item.key, ReminderRules.plan(source.copy(settings = source.settings.copy(eventReminderMinutes = 20))).single().key)
    }
    @Test fun `scheduled test is durable expires and does not depend on course switches`() {
        val at = Instant.parse("2026-10-31T10:00:00Z")
        val test = TestReminder(at)
        val stored = source.copy(settings = source.settings.copy(eventRemindersEnabled = false),
            receipts = listOf(ReminderReceipt(test.key, at, ReceiptState.TEST_SCHEDULED)))
        val plan = ReminderRules.plan(stored)
        assertEquals(listOf(test), ReminderRules.pending(stored, plan))
        assertEquals(listOf(test), ReminderRules.due(plan, at, at))
        assertTrue(ReminderRules.due(plan, at, at.plusSeconds(120)).isEmpty())
    }
}
