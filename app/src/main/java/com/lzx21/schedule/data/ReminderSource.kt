package com.lzx21.schedule.data

import androidx.room.withTransaction
import com.lzx21.schedule.domain.reminder.ReminderSource
import com.lzx21.schedule.domain.time.EventRules
import com.lzx21.schedule.domain.model.occurrences

/** Reminder delivery and scheduling must read settings and courses from one revision. */
internal suspend fun TimetableDatabase.readReminderSource(): ReminderSource = withTransaction {
    val settings = readSettings()
    ReminderSource(settings, timetableDao().readSchoolTimetable(settings.semester),
        personalEventDao().all().flatMap { it.event().also { event -> check(EventRules.isValid(event)) }.occurrences() },
        reminderReceiptDao().all().map { it.receipt() })
}
