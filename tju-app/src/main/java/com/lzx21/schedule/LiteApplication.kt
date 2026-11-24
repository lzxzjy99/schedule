package com.lzx21.schedule

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.lzx21.schedule.data.RoomTimetableRepository
import com.lzx21.schedule.data.RoomEventRepository
import com.lzx21.schedule.data.TimetableDatabase
import com.lzx21.schedule.domain.repository.TimetableRepository
import com.lzx21.schedule.domain.repository.EventRepository
import com.lzx21.schedule.data.RoomSettingsRepository
import com.lzx21.schedule.platform.reminder.AndroidReminders
import com.lzx21.schedule.platform.reminder.ReminderCoordinator
import com.lzx21.schedule.data.RoomReminderStore
import com.lzx21.schedule.domain.repository.TimetableRead
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.*

class ScheduleApplication : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    override fun onCreate() {
        super.onCreate()
        // Keep application scheduling confined to the main process.
        val process = if (android.os.Build.VERSION.SDK_INT >= 28) Application.getProcessName() else
            getSystemService(android.app.ActivityManager::class.java).runningAppProcesses
                ?.firstOrNull { it.pid == android.os.Process.myPid() }?.processName
        if (process != packageName) return
        container.chatNotifications.refresh()
        scope.launch {
            combine(container.settings.state, container.timetables.state, container.reminderStore.changes) { _, courses, _ -> courses }
                .catch { container.reminders.reconcile() }
                .collect { if (it !is TimetableRead.Loading) container.reminders.reconcile() }
        }
    }

}

class AppContainer(context: Context) {
    private val database = Room.databaseBuilder(context.applicationContext, TimetableDatabase::class.java, "timetable.db")
        .addMigrations(TimetableDatabase.MIGRATION_1_2, TimetableDatabase.MIGRATION_2_3, TimetableDatabase.MIGRATION_3_4, TimetableDatabase.MIGRATION_4_5, TimetableDatabase.MIGRATION_5_6,
            TimetableDatabase.MIGRATION_6_7, TimetableDatabase.MIGRATION_7_8).build()
    val settings = RoomSettingsRepository(database)
    internal val tjuImportProgress = com.lzx21.schedule.tju.TjuImportProgress(context.applicationContext)
    val timetables: TimetableRepository = RoomTimetableRepository(database, settings)
    val events: EventRepository = RoomEventRepository(database)
    val deadlines = com.lzx21.schedule.data.RoomDeadlineRepository(database)
    val messages = com.lzx21.schedule.data.RoomMessageRepository(database, events)
    val aiSettings = com.lzx21.schedule.platform.ai.AiSettings(context.applicationContext)
    val analyzeMessages = com.lzx21.schedule.domain.messageimport.AnalyzeMessages(messages,
        com.lzx21.schedule.platform.ai.DeepSeekMessageExtractor(aiSettings::key))
    internal val chatNotifications = com.lzx21.schedule.messages.ChatNotificationAutomation(context.applicationContext,
        messages, analyzeMessages, aiSettings)
    val reminderDevice = AndroidReminders(context.applicationContext)
    val reminderStore = RoomReminderStore(database)
    val reminders = ReminderCoordinator(reminderStore, reminderDevice)
}
