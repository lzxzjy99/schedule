package com.lzx21.schedule.domain.reminder

import com.lzx21.schedule.domain.model.AppSettings
import com.lzx21.schedule.domain.model.CourseOccurrence
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.model.SavedTimetable
import com.lzx21.schedule.domain.time.SchoolEnvironment
import com.lzx21.schedule.domain.time.EventRules
import java.time.Instant

enum class ReceiptState { TEST_SCHEDULED, RINGING, NOTIFIED, DISMISSED }
data class ReminderReceipt(val key: String, val trigger: Instant, val state: ReceiptState)
data class ReminderSource(val settings: AppSettings, val timetable: SavedTimetable?,
    val events: List<PersonalEvent> = emptyList(), val receipts: List<ReminderReceipt> = emptyList())

sealed interface TimedReminder {
    val trigger: Instant
    val start: Instant
    val end: Instant
    val key: String
    val title: String
    val location: String
}

data class CourseReminder(val occurrence: CourseOccurrence, override val trigger: Instant) : TimedReminder {
    override val start get() = occurrence.start.atZone(SchoolEnvironment.calendar.zone).toInstant()
    override val end get() = occurrence.end.atZone(SchoolEnvironment.calendar.zone).toInstant()
    override val key get() = "course:${occurrence.rule.id}:${start.toEpochMilli()}:${trigger.toEpochMilli()}"
    override val title get() = occurrence.course.name
    override val location get() = occurrence.rule.location
}

data class EventReminder(val event: PersonalEvent, override val trigger: Instant) : TimedReminder {
    override val start get() = event.start.atZone(SchoolEnvironment.calendar.zone).toInstant()
    override val end get() = event.end.atZone(SchoolEnvironment.calendar.zone).toInstant()
    override val key get() = "event:${event.id}:${start.toEpochMilli()}:${trigger.toEpochMilli()}"
    override val title get() = event.title
    override val location get() = event.location
}

data class TestReminder(override val trigger: Instant) : TimedReminder {
    override val start get() = trigger
    override val end get() = trigger.plusSeconds(120)
    override val key get() = "test:${trigger.toEpochMilli()}"
    override val title = ""
    override val location = ""
}

/** One plan for courses, personal events and the real background alarm test. */
object ReminderRules {
    const val MAX_RINGING_MILLIS = 15L * 60_000L

    private fun occurrences(source: ReminderSource): List<CourseOccurrence> {
        val saved = source.timetable?.takeIf { it.semester == source.settings.semester } ?: return emptyList()
        return saved.meetings.flatMap { it.weeks }.distinct().filter { it in 1..SchoolEnvironment.calendar.MAX_SUPPORTED_WEEK }
            .flatMap { SchoolEnvironment.calendar.occurrences(saved, it) }
    }

    fun plan(source: ReminderSource): List<TimedReminder> {
        val settings = source.settings
        if (!settings.isValid()) return emptyList()
        val courses = if (!settings.remindersEnabled) emptyList() else occurrences(source)
            .map { CourseReminder(it, it.start.atZone(SchoolEnvironment.calendar.zone).toInstant().minusSeconds(settings.reminderMinutes * 60L)) }
        val events = if (!settings.eventRemindersEnabled) emptyList() else source.events.filter(EventRules::isValid)
            .map { EventReminder(it, it.start.atZone(SchoolEnvironment.calendar.zone).toInstant().minusSeconds(settings.eventReminderMinutes * 60L)) }
        val tests = source.receipts.filter { it.key == "test:${it.trigger.toEpochMilli()}" }
            .map { TestReminder(it.trigger) }
        return (courses + events + tests).distinctBy { it.key }.sortedWith(compareBy({ it.trigger }, { it.key }))
    }

    fun pending(source: ReminderSource, plan: List<TimedReminder>): List<TimedReminder> {
        val delivered = source.receipts.filter { it.state != ReceiptState.TEST_SCHEDULED }.map { it.key }.toSet()
        return plan.filter { it.key !in delivered }
    }

    fun ringing(source: ReminderSource, plan: List<TimedReminder> = plan(source), now: Instant? = null): List<TimedReminder> {
        val active = source.receipts.filter { it.state == ReceiptState.RINGING }.map { it.key }.toSet()
        return plan.filter { it.key in active && (now == null || now.isBefore(it.end)) }
    }

    fun notified(source: ReminderSource, plan: List<TimedReminder> = plan(source)): List<TimedReminder> {
        val keys = source.receipts.filter { it.state == ReceiptState.NOTIFIED }.map { it.key }.toSet()
        return plan.filter { it.key in keys }
    }

    /** Occupancy is independent of reminder switches. End boundaries are free; the target never blocks itself. */
    fun notificationOnly(item: TimedReminder, source: ReminderSource, now: Instant): Boolean {
        if (item is TestReminder) return false
        val time = now.atZone(SchoolEnvironment.calendar.zone).toLocalDateTime()
        return source.events.any { event -> EventRules.isValid(event) &&
            !(item is EventReminder && item.event.id == event.id) && event.start <= time && time < event.end } ||
            occurrences(source).any { course ->
                !(item is CourseReminder && course.rule.id == item.occurrence.rule.id && course.start == item.occurrence.start) &&
                    course.start <= time && time < course.end
            }
    }

    private fun expires(item: TimedReminder): Instant = if (item is TestReminder) item.end else minOf(item.end, item.start.plusSeconds(300))
    fun next(pending: List<TimedReminder>, now: Instant): Instant? = pending.firstOrNull { now < expires(it) }?.trigger

    /** A real current alarm authorizes all now-due items; stale/early broadcasts cannot deliver a new plan. */
    fun due(pending: List<TimedReminder>, scheduledAt: Instant, now: Instant): List<TimedReminder> {
        val ready = pending.filter { it.trigger <= now && now < expires(it) }
        return if (ready.any { it.trigger == scheduledAt }) ready else emptyList()
    }
}
