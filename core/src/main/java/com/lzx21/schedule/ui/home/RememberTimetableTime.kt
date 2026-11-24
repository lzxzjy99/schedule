package com.lzx21.schedule.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lzx21.schedule.domain.time.SchoolEnvironment
import com.lzx21.schedule.platform.time.timetableTime
import java.time.Clock
import java.time.LocalDateTime

@Composable
fun rememberTimetableTime(clock: Clock = Clock.system(SchoolEnvironment.calendar.zone)): State<LocalDateTime> {
    val context = LocalContext.current.applicationContext
    val updates = remember(context, clock) { timetableTime(context, clock) }
    val initial = remember(clock) { LocalDateTime.now(clock.withZone(SchoolEnvironment.calendar.zone)) }
    return updates.collectAsStateWithLifecycle(initialValue = initial, minActiveState = Lifecycle.State.RESUMED)
}
