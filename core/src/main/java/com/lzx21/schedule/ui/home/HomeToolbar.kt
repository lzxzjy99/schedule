package com.lzx21.schedule.ui.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lzx21.schedule.core.R
import com.lzx21.schedule.domain.time.SchoolEnvironment
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** The week is the primary heading; utility actions keep distinct, accessible labels. */
@Composable
fun HomeToolbar(state: TimetableUiState, monday: LocalDate, today: LocalDate?, onEvents: () -> Unit,
    onSync: () -> Unit, onSettings: () -> Unit, onPrevious: () -> Unit, onNext: () -> Unit, onCurrent: () -> Unit,
    syncing: Boolean = false, onRecognize: () -> Unit = {}, schoolActions: Boolean = true, messageInboxCount: Int? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = onRecognize, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) {
                if (messageInboxCount == null) Text("识别") else Row(
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("收件箱", maxLines = 1)
                    if (messageInboxCount > 0) Badge(Modifier.semantics { contentDescription = "${messageInboxCount} 项待处理" }) {
                        Text(if (messageInboxCount <= 99) messageInboxCount.toString() else "99+")
                    }
                }
            }
            FilledTonalButton(onClick = onEvents, enabled = !state.eventsLoading && !state.eventsUnavailable,
                shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                Text(stringResource(R.string.home_events))
            }
            if (schoolActions) IconButton(onClick = onSync, enabled = !syncing) { HomeGlyph(HomeSymbol.Sync, stringResource(R.string.timetable_import)) }
            IconButton(onClick = onSettings) { HomeGlyph(HomeSymbol.Settings, stringResource(R.string.settings_title)) }
        }
        if (!state.loading && !state.unavailable) {
            Row(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.week_number, state.week), style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold)
                    val dates = DateTimeFormatter.ofPattern("MM.dd")
                    Text("${monday.format(dates)}—${monday.plusDays(6).format(dates)} · ${state.settings.academicYear} ${if (state.settings.term == 1) "秋" else "春"}",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (today == null || today !in monday..monday.plusDays(6)) {
                    TextButton(onClick = onCurrent) { Text(stringResource(R.string.week_current)) }
                }
                IconButton(onClick = onPrevious, enabled = state.week > 1) {
                    HomeGlyph(HomeSymbol.Previous, stringResource(R.string.week_previous))
                }
                IconButton(onClick = onNext, enabled = state.week < SchoolEnvironment.calendar.MAX_SUPPORTED_WEEK) {
                    HomeGlyph(HomeSymbol.Next, stringResource(R.string.week_next))
                }
            }
        }
    }
}

private enum class HomeSymbol { Sync, Settings, Previous, Next }

@Composable
private fun HomeGlyph(symbol: HomeSymbol, label: String) {
    val color = LocalContentColor.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(imageVector = rememberHomeIcon(symbol), contentDescription = label, tint = color, modifier = Modifier.size(20.dp))
        if (symbol == HomeSymbol.Sync || symbol == HomeSymbol.Settings) {
            Text(if (symbol == HomeSymbol.Sync) "同步" else label, fontSize = 9.sp, lineHeight = 12.sp)
        }
    }
}

@Composable
private fun rememberHomeIcon(symbol: HomeSymbol) = androidx.compose.runtime.remember(symbol) {
    androidx.compose.ui.graphics.vector.ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f).apply {
        val path = androidx.compose.ui.graphics.vector.PathBuilder().apply {
            when (symbol) {
                HomeSymbol.Previous -> { moveTo(14f, 6f); lineTo(8f, 12f); lineTo(14f, 18f) }
                HomeSymbol.Next -> { moveTo(10f, 6f); lineTo(16f, 12f); lineTo(10f, 18f) }
                HomeSymbol.Sync -> {
                    moveTo(20f, 9f); curveTo(18f, 3f, 9f, 2f, 5f, 8f)
                    moveTo(20f, 4f); lineTo(20f, 9f); lineTo(15f, 9f)
                    moveTo(4f, 15f); curveTo(6f, 21f, 15f, 22f, 19f, 16f)
                    moveTo(4f, 20f); lineTo(4f, 15f); lineTo(9f, 15f)
                }
                HomeSymbol.Settings -> {
                    moveTo(5f, 4f); lineTo(5f, 20f); moveTo(12f, 4f); lineTo(12f, 20f)
                    moveTo(19f, 4f); lineTo(19f, 20f)
                    moveTo(2f, 9f); lineTo(8f, 9f); moveTo(9f, 15f); lineTo(15f, 15f)
                    moveTo(16f, 8f); lineTo(22f, 8f)
                }
            }
        }.nodes
        addPath(path, stroke = androidx.compose.ui.graphics.SolidColor(androidx.compose.ui.graphics.Color.Black),
            strokeLineWidth = 1.7f, strokeLineCap = StrokeCap.Round,
            strokeLineJoin = androidx.compose.ui.graphics.StrokeJoin.Round)
    }.build()
}
