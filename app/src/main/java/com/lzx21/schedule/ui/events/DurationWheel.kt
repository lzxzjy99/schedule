package com.lzx21.schedule.ui.events

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.lzx21.schedule.R
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import java.util.Locale
import java.time.LocalTime
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@Composable
internal fun DurationWheel(duration: Int, enabled: Boolean, onChange: (Int, Int) -> Unit) {
    HourMinuteWheels(duration / 60, duration % 60, enabled, "duration", onChange)
}

@Composable
internal fun StartTimeWheel(time: LocalTime, enabled: Boolean, onChange: (LocalTime) -> Unit) {
    HourMinuteWheels(time.hour, time.minute, enabled, "start") { hour, minute -> onChange(LocalTime.of(hour, minute)) }
}

@Composable
private fun HourMinuteWheels(hours: Int, minutes: Int, enabled: Boolean, tag: String, onChange: (Int, Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Wheel(stringResource(if (tag == "start") R.string.wheel_hour else R.string.wheel_hours),
            stringResource(R.string.wheel_hours), hours, 23, enabled, "$tag-hours") { onChange(it, minutes) }
        Wheel(stringResource(if (tag == "start") R.string.wheel_minute else R.string.wheel_minutes),
            stringResource(R.string.wheel_minutes), minutes, 59, enabled, "$tag-minutes") { onChange(hours, it) }
    }
}

@Composable
private fun Wheel(label: String, description: String, value: Int, maximum: Int, enabled: Boolean, tag: String, onChange: (Int) -> Unit) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = value)
    val scope = rememberCoroutineScope()
    val notify by rememberUpdatedState(onChange)
    LaunchedEffect(value) {
        if (!list.isScrollInProgress && list.firstVisibleItemIndex != value) list.scrollToItem(value)
    }
    LaunchedEffect(list) {
        snapshotFlow { if (list.isScrollInProgress) null else list.firstVisibleItemIndex }
            .distinctUntilChanged().collect { selected -> if (selected != null) notify(selected) }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label)
        Box(Modifier.width(88.dp).height(120.dp)) {
            Box(Modifier.align(Alignment.Center).fillMaxWidth().height(40.dp)
                .background(MaterialTheme.colorScheme.secondaryContainer))
            LazyColumn(state = list, flingBehavior = rememberSnapFlingBehavior(list), userScrollEnabled = enabled,
                contentPadding = PaddingValues(vertical = 40.dp),
                modifier = Modifier.fillMaxSize().testTag(tag).semantics { contentDescription = description }) {
                items((0..maximum).toList()) { number ->
                    Box(Modifier.fillMaxWidth().height(40.dp).clickable(enabled = enabled) {
                        scope.launch { list.animateScrollToItem(number) }
                    }, contentAlignment = Alignment.Center) {
                        Text(String.format(Locale.ROOT, "%02d", number),
                            color = if (number == value) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}
