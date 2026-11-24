package com.lzx21.schedule

import com.lzx21.schedule.core.R

import android.os.Bundle
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.lzx21.schedule.ui.home.ScheduleHomeScreen
import com.lzx21.schedule.ui.home.TimetableUiState
import com.lzx21.schedule.tju.TjuImportActivity
import com.lzx21.schedule.tju.TjuImportCheckpoint
import java.time.LocalDate
import com.lzx21.schedule.ui.theme.ScheduleTheme
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import com.lzx21.schedule.ui.home.TimetableViewModel
import com.lzx21.schedule.ui.home.rememberTimetableTime
import com.lzx21.schedule.ui.events.EventEditorViewModel
import com.lzx21.schedule.ui.events.EventEditorDialog
import com.lzx21.schedule.ui.settings.SettingsActivity
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.lifecycleScope
import com.lzx21.schedule.domain.model.CourseOccurrence
import com.lzx21.schedule.messages.TjuMessageInboxActivity
import com.lzx21.schedule.ui.agenda.AgendaScreen
import com.lzx21.schedule.ui.agenda.DeadlineEditorDialog
import com.lzx21.schedule.ui.agenda.DeadlineEditorViewModel
import com.lzx21.schedule.platform.reminder.ReminderLink
import com.lzx21.schedule.platform.reminder.ReminderMode
import android.widget.Toast
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var importedWeekDate by mutableStateOf<LocalDate?>(null)
    private var reminderLink by mutableStateOf<ReminderLink?>(null)
    private var savedEventDate by mutableStateOf<LocalDate?>(null)
    override fun onResume() {
        super.onResume()
        lifecycleScope.launch { (application as ScheduleApplication).container.reminders.reconcile(allowStart = true) }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); reminderLink = ReminderLink.parse(intent) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reminderLink = ReminderLink.parse(intent)
        enableEdgeToEdge()
        val container = (application as ScheduleApplication).container
        val model = ViewModelProvider(this, viewModelFactory {
            initializer { TimetableViewModel(container.timetables, container.events, container.settings) }
        })[TimetableViewModel::class.java]
        val editor = ViewModelProvider(this, viewModelFactory {
            initializer { EventEditorViewModel(container.events) }
        })[EventEditorViewModel::class.java]
        val deadlines = ViewModelProvider(this, viewModelFactory {
            initializer { DeadlineEditorViewModel(container.deadlines) }
        })[DeadlineEditorViewModel::class.java]
        val importCourse = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val date = result.data?.getStringExtra(TjuImportActivity.EXTRA_WEEK_DATE)
                if (date != null) importedWeekDate = runCatching { LocalDate.parse(date) }.getOrNull()
            }
        }
        setContent {
            LaunchedEffect(editor) {
                editor.savedDates.collect { date ->
                    model.showDate(date)
                    savedEventDate = date
                    Toast.makeText(this@MainActivity, "日程已保存", Toast.LENGTH_SHORT).show()
                }
            }
            val now by rememberTimetableTime()
            val state by model.state.collectAsStateWithLifecycle()
            val editing by editor.state.collectAsStateWithLifecycle()
            val reminders by container.reminders.status.collectAsStateWithLifecycle()
            val checkpoint by container.tjuImportProgress.checkpoint.collectAsStateWithLifecycle()
            val inboxCountFlow = remember { container.messages.pendingCount() }
            val pendingMessages by inboxCountFlow.collectAsStateWithLifecycle(initialValue = 0)
            var agendaOpen by rememberSaveable { mutableStateOf(false) }
            val openInbox = { startActivity(Intent(this, TjuMessageInboxActivity::class.java)) }
            var reminderCourse by remember { mutableStateOf<CourseOccurrence?>(null) }
            LaunchedEffect(importedWeekDate, state.loading, state.saved) {
                val date = importedWeekDate
                if (date != null && !state.loading && state.saved != null) {
                    model.showDate(date)
                    importedWeekDate = null
                }
            }
            LaunchedEffect(reminderLink, state.loading, state.unavailable, state.saved) {
                val link = reminderLink
                if (link != null && !state.loading && !state.unavailable) {
                    val course = state.saved?.let(link::resolve)
                    if (course != null) { model.showDate(course.start.toLocalDate()); reminderCourse = course }
                    else Toast.makeText(this@MainActivity, R.string.course_changed, Toast.LENGTH_LONG).show()
                    reminderLink = null
                    setIntent(Intent(intent).setData(null))
                }
            }
            ScheduleTheme {
                BackHandler(agendaOpen) { agendaOpen = false }
                if (agendaOpen) {
                    AgendaScreen(state, container.events, now, { editor.createAt(it, 45) },
                        { editor.edit(it) }, openInbox, { agendaOpen = false }, savedEventDate, { savedEventDate = null }, deadlines)
                    DeadlineEditorDialog(deadlines)
                } else ScheduleHomeScreen(state = state, onPreviousWeek = { model.moveWeek(-1) },
                    onNextWeek = { model.moveWeek(1) }, onCurrentWeek = model::returnToCurrentWeek,
                    onRetry = model::retry, onImportClick = {
                        importCourse.launch(Intent(this, TjuImportActivity::class.java))
                    }, onCreateEvent = editor::create, onEditEvent = { editor.edit(it) },
                    onRecognize = openInbox, onAgenda = { agendaOpen = true }, messageInboxCount = pendingMessages,
                    onSettings = { startActivity(Intent(this, SettingsActivity::class.java)) },
                    now = now,
                    schoolNotice = courseNotice(state, checkpoint),
                    reminderWarning = when (reminders.mode) {
                        ReminderMode.BLOCKED -> stringResource(R.string.home_reminder_blocked)
                        ReminderMode.EXACT_REQUIRED -> stringResource(R.string.home_reminder_approximate)
                        ReminderMode.RINGING -> stringResource(R.string.ringing_active_home)
                        ReminderMode.FAILED -> stringResource(R.string.home_reminder_failed)
                        else -> null
                    }, requestedCourse = reminderCourse, onCourseRequestConsumed = { reminderCourse = null })
                editing?.let { draft ->
                    EventEditorDialog(draft, onTitle = editor::title, onLocation = editor::location,
                        onDuration = editor::duration, onSave = editor::save, onDelete = editor::delete, onDismiss = editor::dismiss,
                        presets = state.settings.eventPresets, onStart = editor::start, semester = state.settings.semester,
                        compact = true, onRepeat = editor::repeat)
                }
                LaunchedEffect(agendaOpen, savedEventDate) { if (!agendaOpen) savedEventDate = null }
            }
        }
    }
}


internal fun courseNotice(state: TimetableUiState, checkpoint: TjuImportCheckpoint?): String? {
    val status = when (checkpoint) {
        TjuImportCheckpoint.AUTHENTICATING, TjuImportCheckpoint.READING, TjuImportCheckpoint.SAVING ->
            "上次导入停在「" + checkpoint.lastStep + "」（TJU-07）。"
        TjuImportCheckpoint.REVIEW -> "上次已读取课程，但尚未确认保存。"
        TjuImportCheckpoint.FAILED -> "上次导入失败，已保存的课表未替换。"
        TjuImportCheckpoint.CANCELLED -> "本次导入已退出，未保存新课表。"
        else -> null
    }
    val saved = state.saved
    val schedule = when {
        saved == null -> "本学期尚无已保存的课表。点「同步」导入。"
        state.occurrences.isEmpty() -> "本周无排课。本学期已保存 " + saved.courses.size + " 门课程，可左右切换周次。"
        else -> null
    }
    return listOfNotNull(status, schedule).joinToString(" ").ifEmpty { null }
}
