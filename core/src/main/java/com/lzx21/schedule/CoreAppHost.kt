package com.lzx21.schedule

import android.app.Activity
import com.lzx21.schedule.data.*
import com.lzx21.schedule.domain.messageimport.AnalyzeMessages
import com.lzx21.schedule.domain.repository.*
import com.lzx21.schedule.domain.time.AcademicCalendar
import com.lzx21.schedule.messages.ChatNotificationAutomation
import com.lzx21.schedule.platform.ai.AiSettings
import com.lzx21.schedule.platform.reminder.ReminderCoordinator
import com.lzx21.schedule.platform.reminder.ReminderDevice

interface CoreContainer {
    val calendar: AcademicCalendar
    val mainActivityClass: Class<out Activity>
    val settingsActivityClass: Class<out Activity>
    val settings: SettingsRepository
    val timetables: TimetableRepository
    val events: EventRepository
    val deadlines: RoomDeadlineRepository
    val messages: RoomMessageRepository
    val aiSettings: AiSettings
    val analyzeMessages: AnalyzeMessages
    val chatNotifications: ChatNotificationAutomation
    val reminderDevice: ReminderDevice
    val reminderStore: RoomReminderStore
    val reminders: ReminderCoordinator
}

interface CoreAppHost { val coreContainer: CoreContainer }
