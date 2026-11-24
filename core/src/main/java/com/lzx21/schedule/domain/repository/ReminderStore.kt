package com.lzx21.schedule.domain.repository

import com.lzx21.schedule.domain.reminder.ReminderSource
import com.lzx21.schedule.domain.reminder.TimedReminder
import java.time.Instant
import kotlinx.coroutines.flow.Flow

interface ReminderStore {
    val changes: Flow<Unit>
    suspend fun snapshot(): ReminderSource
    suspend fun beginRinging(items: List<TimedReminder>)
    suspend fun notifyOnly(items: List<TimedReminder>)
    suspend fun dismiss(keys: List<String>)
    suspend fun scheduleTest(at: Instant)
}
