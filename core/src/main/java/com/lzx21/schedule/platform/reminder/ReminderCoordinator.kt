package com.lzx21.schedule.platform.reminder

import com.lzx21.schedule.domain.reminder.*
import com.lzx21.schedule.domain.repository.ReminderStore
import com.lzx21.schedule.domain.time.SchoolEnvironment
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ReminderAccess(val notifications: Boolean, val exact: Boolean, val alarmVolume: Int = 1,
    val batteryExempt: Boolean = true, val backgroundRestricted: Boolean = false)
enum class ReminderMode { LOADING, OFF, BLOCKED, EXACT_REQUIRED, NO_COURSES, NO_UPCOMING, SCHEDULED, RINGING, FAILED }
data class ReminderStatus(val mode: ReminderMode = ReminderMode.LOADING, val nextAt: Instant? = null,
    val access: ReminderAccess = ReminderAccess(false, false))

interface ReminderDevice {
    fun access(): ReminderAccess
    fun schedule(at: Instant)
    fun cancel()
    fun syncNotified(valid: List<TimedReminder>, deliver: List<TimedReminder>)
    /** false means a foreground start is needed from a permitted entry point. */
    fun syncRinging(items: List<TimedReminder>, allowStart: Boolean): Boolean
}

/** The durable receipts are the single source of delivery and manual-stop state. */
class ReminderCoordinator(private val store: ReminderStore, private val device: ReminderDevice,
    private val clock: Clock = Clock.system(SchoolEnvironment.calendar.zone)) {
    private val mutex = Mutex()
    private val mutable = MutableStateFlow(ReminderStatus())
    val status = mutable.asStateFlow()

    suspend fun test(delaySeconds: Long) {
        require(delaySeconds in 0..60)
        val at = Instant.ofEpochMilli(clock.instant().plusSeconds(delaySeconds).toEpochMilli())
        store.scheduleTest(at)
        reconcile(if (delaySeconds == 0L) at else null, allowStart = true)
    }

    suspend fun reconcile(firedAt: Instant? = null, allowStart: Boolean = false) = mutex.withLock {
        var installed = false
        try {
            var source = store.snapshot()
            val now = clock.instant()
            val access = device.access()
            val plan = ReminderRules.plan(source)
            val activeKeys = ReminderRules.ringing(source, plan, now).map { it.key }.toSet()
            store.dismiss(source.receipts.filter { it.state == ReceiptState.RINGING && it.key !in activeKeys }.map { it.key })
            if (!source.settings.remindersEnabled && !source.settings.eventRemindersEnabled && activeKeys.isEmpty() &&
                ReminderRules.pending(source, plan).isEmpty()) {
                device.cancel()
                device.syncNotified(emptyList(), emptyList())
                device.syncRinging(emptyList(), false)
                mutable.value = ReminderStatus(ReminderMode.OFF, access = access)
                return@withLock
            }
            val blocked = when {
                !access.notifications -> ReminderMode.BLOCKED
                !access.exact -> ReminderMode.EXACT_REQUIRED
                else -> null
            }
            if (blocked != null) {
                device.cancel()
                device.syncNotified(emptyList(), emptyList())
                device.syncRinging(emptyList(), false)
                mutable.value = ReminderStatus(blocked, access = access)
                return@withLock
            }
            var notificationDue = emptyList<TimedReminder>()
            if (firedAt != null) {
                val due = ReminderRules.due(ReminderRules.pending(source, plan), firedAt, now)
                if (due.isNotEmpty()) {
                    val (quiet, audible) = due.partition { ReminderRules.notificationOnly(it, source, now) }
                    store.notifyOnly(quiet)
                    store.beginRinging(audible)
                    notificationDue = quiet
                    source = store.snapshot()
                }
            }
            val latestPlan = ReminderRules.plan(source)
            val ringing = ReminderRules.ringing(source, latestPlan, now)
            val next = ReminderRules.next(ReminderRules.pending(source, latestPlan), now)
            if (next == null) device.cancel() else { device.schedule(next); installed = true }
            device.syncNotified(ReminderRules.notified(source, latestPlan), notificationDue)
            // Keep the following alarm even when playback cannot start.
            val synced = device.syncRinging(ringing, allowStart || firedAt != null)
            val mode = when {
                !synced && (allowStart || firedAt != null) -> ReminderMode.FAILED
                ringing.isNotEmpty() -> ReminderMode.RINGING
                next != null -> ReminderMode.SCHEDULED
                !source.settings.remindersEnabled && !source.settings.eventRemindersEnabled -> ReminderMode.OFF
                source.timetable == null && source.events.isEmpty() -> ReminderMode.NO_COURSES
                else -> ReminderMode.NO_UPCOMING
            }
            // Boot cannot directly start a media foreground service. A user-requested exact alarm can.
            if (!synced && !allowStart && firedAt == null) {
                device.schedule(minOf(next ?: Instant.MAX, now.plusSeconds(2)))
                installed = true
            }
            mutable.value = ReminderStatus(mode, next, access)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            if (!installed) {
                runCatching { device.cancel() }
                runCatching { device.syncRinging(emptyList(), false) }
            }
            mutable.value = ReminderStatus(ReminderMode.FAILED, access = runCatching { device.access() }.getOrDefault(mutable.value.access))
        }
    }
}
