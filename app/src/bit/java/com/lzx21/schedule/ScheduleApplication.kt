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
import com.lzx21.schedule.platform.refresh.*
import com.lzx21.schedule.platform.reminder.AndroidReminders
import com.lzx21.schedule.platform.reminder.ReminderCoordinator
import com.lzx21.schedule.data.RoomReminderStore
import com.lzx21.schedule.domain.repository.TimetableRead
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.*

class ScheduleApplication : Application(), CoreAppHost {
    val container: AppContainer by lazy { AppContainer(this) }
    override val coreContainer: CoreContainer get() = container
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var scheduling: Job? = null
    override fun onCreate() {
        super.onCreate()
        com.lzx21.schedule.domain.time.SchoolEnvironment.configure(com.lzx21.schedule.domain.time.BitAcademicCalendar)
        // Gecko child processes must not open Room or reschedule application reminders.
        val process = if (android.os.Build.VERSION.SDK_INT >= 28) Application.getProcessName() else
            getSystemService(android.app.ActivityManager::class.java).runningAppProcesses
                ?.firstOrNull { it.pid == android.os.Process.myPid() }?.processName
        if (process != packageName) return
        container.chatNotifications.refresh()
        startScheduling()
        scope.launch {
            combine(container.settings.state, container.timetables.state, container.reminderStore.changes) { _, courses, _ -> courses }
                .catch { container.reminders.reconcile() }
                .collect { if (it !is TimetableRead.Loading) container.reminders.reconcile() }
        }
    }
    fun startScheduling() {
        if (scheduling?.isActive == true) return
        scheduling = scope.launch {
            try { container.settings.state.collect { container.scheduler.reconcile(it) } }
            catch (_: Exception) { /* Settings screen exposes storage/scheduling errors for retry. */ }
        }
    }
}

class AppContainer(context: Context) : CoreContainer {
    override val calendar = com.lzx21.schedule.domain.time.BitAcademicCalendar
    override val mainActivityClass: Class<out android.app.Activity> = MainActivity::class.java
    override val settingsActivityClass: Class<out android.app.Activity> = com.lzx21.schedule.ui.settings.SettingsActivity::class.java
    private val database = Room.databaseBuilder(context.applicationContext, TimetableDatabase::class.java, "timetable.db")
        .addMigrations(TimetableDatabase.MIGRATION_1_2, TimetableDatabase.MIGRATION_2_3, TimetableDatabase.MIGRATION_3_4, TimetableDatabase.MIGRATION_4_5, TimetableDatabase.MIGRATION_5_6,
            TimetableDatabase.MIGRATION_6_7, TimetableDatabase.MIGRATION_7_8).build()
    override val settings = RoomSettingsRepository(database)
    override val timetables: TimetableRepository = RoomTimetableRepository(database, settings)
    override val events: EventRepository = RoomEventRepository(database)
    override val deadlines = com.lzx21.schedule.data.RoomDeadlineRepository(database)
    override val messages = com.lzx21.schedule.data.RoomMessageRepository(database, events)
    override val aiSettings = com.lzx21.schedule.platform.ai.AiSettings(context.applicationContext)
    override val analyzeMessages = com.lzx21.schedule.domain.messageimport.AnalyzeMessages(messages,
        com.lzx21.schedule.platform.ai.DeepSeekMessageExtractor(aiSettings::key))
    override val chatNotifications = com.lzx21.schedule.messages.ChatNotificationAutomation(context.applicationContext,
        messages, analyzeMessages, aiSettings)
    val scheduler = RefreshScheduler(context.applicationContext)
    val credentials = com.lzx21.schedule.platform.login.AndroidCredentialStore(context.applicationContext)
    internal val bitClient = com.lzx21.schedule.platform.bit.BitTeachingCenterClient()
    internal val fetcher = SchoolSnapshotFetcher(settings, credentials, bitClient)
    val refresher = TimetableRefresher(settings, timetables, fetcher::fetch)
    override val reminderDevice = AndroidReminders(context.applicationContext)
    override val reminderStore = RoomReminderStore(database)
    override val reminders = ReminderCoordinator(reminderStore, reminderDevice)
}
