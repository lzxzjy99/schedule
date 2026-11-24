package com.lzx21.schedule.ui.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lzx21.schedule.R
import com.lzx21.schedule.domain.time.BitAcademicCalendar
import com.lzx21.schedule.ui.common.BrandMark
import java.time.format.DateTimeFormatter

@Composable
internal fun HomeHeader(state: TimetableUiState, onEvents: () -> Unit, onSync: () -> Unit, onSettings: () -> Unit,
    onPrevious: () -> Unit, onNext: () -> Unit, onCurrent: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BrandMark()
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, color = colors.primary,
                fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        FilledTonalButton(onClick = onEvents, enabled = !state.eventsLoading && !state.eventsUnavailable,
            colors = ButtonDefaults.filledTonalButtonColors(containerColor = colors.tertiaryContainer, contentColor = colors.onTertiaryContainer),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
            Text(stringResource(R.string.brand_moment_entry), style = MaterialTheme.typography.labelMedium)
        }
        IconButton(onClick = onSync) {
            Icon(painterResource(R.drawable.ic_action_sync), stringResource(R.string.timetable_import), Modifier.size(21.dp), tint = colors.onSurfaceVariant)
        }
        IconButton(onClick = onSettings) {
            Icon(painterResource(R.drawable.ic_action_settings), stringResource(R.string.settings_title), Modifier.size(21.dp), tint = colors.onSurfaceVariant)
        }
    }
    if (!state.loading && !state.unavailable) {
        val monday = BitAcademicCalendar.monday(state.week, state.settings.semester)
        val format = DateTimeFormatter.ofPattern("MM.dd")
        Surface(color = colors.surfaceContainerLow, shape = RoundedCornerShape(16.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onPrevious, enabled = state.week > 1) {
                    Icon(painterResource(R.drawable.ic_week_previous), stringResource(R.string.week_previous), Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f).padding(vertical = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.week_number, state.week), style = MaterialTheme.typography.titleMedium)
                    Text("${monday.format(format)}—${monday.plusDays(6).format(format)}", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
                IconButton(onClick = onNext, enabled = state.week < BitAcademicCalendar.MAX_SUPPORTED_WEEK) {
                    Icon(painterResource(R.drawable.ic_week_next), stringResource(R.string.week_next), Modifier.size(20.dp))
                }
                TextButton(onClick = onCurrent, contentPadding = PaddingValues(horizontal = 10.dp)) {
                    Text(stringResource(R.string.week_current), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        Text(state.settings.semester.name, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 5.dp, top = 5.dp, bottom = 3.dp))
    }
}
