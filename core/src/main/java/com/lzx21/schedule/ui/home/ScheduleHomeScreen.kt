package com.lzx21.schedule.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lzx21.schedule.core.R
import com.lzx21.schedule.domain.model.CourseOccurrence
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.time.SchoolEnvironment
import com.lzx21.schedule.domain.time.TimeSlot
import com.lzx21.schedule.ui.events.EventListDialog
import java.time.LocalDate
import java.time.LocalDateTime

@Composable
fun ScheduleHomeScreen(state: TimetableUiState, onPreviousWeek: () -> Unit, onNextWeek: () -> Unit,
    onCurrentWeek: () -> Unit, onRetry: () -> Unit, onImportClick: () -> Unit,
    onCreateEvent: (LocalDate, TimeSlot) -> Unit, onEditEvent: (PersonalEvent) -> Unit, onSettings: () -> Unit = {},
    updateMessage: String? = null, onUpdateAction: () -> Unit = {}, now: LocalDateTime? = null,
    reminderWarning: String? = null, requestedCourse: CourseOccurrence? = null, onCourseRequestConsumed: () -> Unit = {},
    syncPercent: Int? = null, syncMessage: String? = null, syncFailure: String? = null, onCancelSync: () -> Unit = {}, onManualSync: () -> Unit = {}, onRecognize: () -> Unit = {}, schoolActions: Boolean = true, schoolNotice: String? = null,
    onAgenda: (() -> Unit)? = null, messageInboxCount: Int? = null) {
    var selectedCourse by remember { mutableStateOf<CourseOccurrence?>(null) }
    LaunchedEffect(requestedCourse) {
        if (requestedCourse != null) { selectedCourse = requestedCourse; onCourseRequestConsumed() }
    }
    var showNotes by remember { mutableStateOf(false) }
    var showEvents by remember { mutableStateOf(false) }
    val semester = state.settings.semester
    val monday = SchoolEnvironment.calendar.monday(state.week, semester)
    val hiddenEvents = remember(monday, state.events) { hiddenBoardEvents(monday, state.events, CompactTimetableAxis()) }
    val selected = selectedCourse?.let { current ->
        val inShownWeek = current.start.toLocalDate() in monday..monday.plusDays(6)
        state.occurrences.firstOrNull { it.rule.id == current.rule.id && it.start == current.start }
            ?: if (inShownWeek && state.saved != null) null else current
    }
    Scaffold(topBar = {
        Column(modifier = Modifier.statusBarsPadding()) {
            HomeToolbar(state, monday, now?.toLocalDate(), onEvents = onAgenda ?: { showEvents = true },
                onSync = onImportClick, onSettings = onSettings, onPrevious = onPreviousWeek,
                onNext = onNextWeek, onCurrent = onCurrentWeek, syncing = syncMessage != null, onRecognize = onRecognize,
                schoolActions = schoolActions, messageInboxCount = messageInboxCount)
            Column(Modifier.padding(horizontal = 12.dp)) {
            if (!state.loading && !state.unavailable) {
                val saved = state.saved
                if (reminderWarning != null) androidx.compose.material3.FilledTonalButton(onClick = onSettings, modifier = Modifier.fillMaxWidth()) {
                    Text(reminderWarning, style = MaterialTheme.typography.bodyMedium)
                }
                if (syncMessage != null) com.lzx21.schedule.ui.common.SyncProgressPanel(syncMessage, onCancelSync, percent = syncPercent)
                else if (updateMessage != null) {
                    TextButton(onClick = onUpdateAction) { Text(updateMessage, style = MaterialTheme.typography.bodySmall) }
                    syncFailure?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    TextButton(onClick = onManualSync) { Text(stringResource(R.string.sync_manual)) }
                }
                schoolNotice?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 6.dp)) }
                if (saved == null && schoolActions && schoolNotice == null) {
                    Text(stringResource(R.string.home_empty), style = MaterialTheme.typography.bodySmall)
                } else if (saved != null) {
                    val unarranged = saved.courses.count { course -> saved.meetings.none { it.courseId == course.id } }
                    if (saved.unresolvedCount > 0 || unarranged > 0) {
                        TextButton(onClick = { showNotes = true }) { Text(stringResource(R.string.timetable_review_notes, saved.unresolvedCount, unarranged)) }
                    }
                }
                if (hiddenEvents.isNotEmpty()) {
                    TextButton(onClick = { if (hiddenEvents.size == 1) onEditEvent(hiddenEvents.single()) else showEvents = true }) {
                        Text(stringResource(R.string.home_hidden_events, hiddenEvents.size), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            }
        }
    }, modifier = Modifier.navigationBarsPadding().weekSwipe(!state.loading && !state.eventsLoading && !state.unavailable && !state.eventsUnavailable,
        onPrevious = { if (state.week > 1) onPreviousWeek() },
        onNext = { if (state.week < SchoolEnvironment.calendar.MAX_SUPPORTED_WEEK) onNextWeek() })) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                state.loading || state.eventsLoading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                state.unavailable || state.eventsUnavailable -> EmptyTimetable(stringResource(R.string.timetable_load_failed), stringResource(R.string.timetable_retry), onRetry)
                else -> TimetableBoard(monday, state.occurrences, onCourseClick = { selectedCourse = it }, events = state.events,
                    onEventClick = onEditEvent, onEmptyClick = onCreateEvent, now = now)
            }
        }
    }
    selected?.let { CourseDetailDialog(it, onDismiss = { selectedCourse = null }) }
    if (showNotes && state.saved != null) SavedReviewNotes(state.saved, onDismiss = { showNotes = false })
    if (showEvents) EventListDialog(state.events, onSelect = { showEvents = false; onEditEvent(it) }, onDismiss = { showEvents = false })
}

@Composable
private fun EmptyTimetable(text: String, action: String, onAction: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(bottom = 20.dp))
        Button(onClick = onAction) { Text(action) }
    }
}
