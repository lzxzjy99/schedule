package com.lzx21.schedule.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lzx21.schedule.domain.model.CourseOccurrence
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.time.TimeSlot
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
fun TimetableBoard(monday: LocalDate, occurrences: List<CourseOccurrence>, onCourseClick: (CourseOccurrence) -> Unit,
    events: List<PersonalEvent> = emptyList(), onEventClick: (PersonalEvent) -> Unit = {},
    onEmptyClick: (LocalDate, TimeSlot) -> Unit = { _, _ -> }, now: LocalDateTime? = null) {
    val axis = remember { CompactTimetableAxis() }
    val density = LocalDensity.current
    val date = remember { DateTimeFormatter.ofPattern("M/d") }
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .65f)
    val textColor = MaterialTheme.colorScheme.onSurfaceVariant
    val highlightColor = MaterialTheme.colorScheme.primary
    val highlight = now?.let { timetableHighlight(monday, it, axis) }
    val cardColors = listOf(MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer,
        MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer,
        MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer)
    val layout = remember(monday, occurrences, events, axis) { boardItems(monday, occurrences, events, axis) }
    BoxWithConstraints(modifier = Modifier.fillMaxSize().testTag("timetable-board")) {
        val labelWidth = 24.dp
        val clockWidth = 34.dp
        val axisWidth = labelWidth + clockWidth
        val dayWidth = (maxWidth - axisWidth).coerceAtLeast(0.dp) / 7
        val headerHeight = 32.dp
        val top = headerHeight + 12.dp
        val bodyHeight = (maxHeight - top - 6.dp).coerceAtLeast(0.dp)
        val lines = (0..axis.rowCount).map { row ->
            with(density) { (top.toPx() + bodyHeight.toPx() * row / axis.rowCount).roundToInt().toDp() }
        }
        fun rowPosition(row: Float): androidx.compose.ui.unit.Dp {
            val index = row.toInt().coerceIn(0, axis.rowCount)
            if (index == axis.rowCount) return lines.last()
            return with(density) { (lines[index].toPx() + (lines[index + 1] - lines[index]).toPx() * (row - index)).roundToInt().toDp() }
        }

        highlight?.let { current ->
            Box(Modifier.offset(x = axisWidth + dayWidth * current.day, y = lines.first())
                .width(dayWidth).height(lines.last() - lines.first()).background(highlightColor.copy(alpha = .045f))
                .testTag("today-column"))
            current.activeRow?.let { row ->
                Box(Modifier.offset(x = axisWidth + dayWidth * current.day, y = lines[row])
                    .width(dayWidth).height(lines[row + 1] - lines[row]).background(highlightColor.copy(alpha = .08f)))
            }
        }
        HeaderLabel("节次", Modifier.width(labelWidth).height(headerHeight))
        HeaderLabel("时刻", Modifier.offset(x = labelWidth).width(clockWidth).height(headerHeight))
        repeat(7) { day ->
            HeaderLabel("${CourseDisplay.weekdays[day]}\n${monday.plusDays(day.toLong()).format(date)}",
                Modifier.offset(x = axisWidth + dayWidth * day).width(dayWidth).height(headerHeight).testTag("day-${day + 1}")
                    .semantics {
                        selected = day == highlight?.day
                        if (day == highlight?.day) contentDescription = "今天 ${monday.plusDays(day.toLong())}"
                    }, highlighted = day == highlight?.day)
        }
        Canvas(modifier = Modifier.fillMaxSize()) {
            val start = top.toPx()
            val bottom = (top + bodyHeight).toPx()
            listOf(0.dp, labelWidth, axisWidth).forEach { x -> drawLine(gridColor, Offset(x.toPx(), start), Offset(x.toPx(), bottom)) }
            repeat(8) { day ->
                val x = (axisWidth + dayWidth * day).toPx()
                drawLine(gridColor, Offset(x, start), Offset(x, bottom))
            }
            axis.boundaries.forEach { boundary ->
                val y = lines[boundary.row].toPx()
                drawLine(gridColor, Offset(0f, y), Offset(labelWidth.toPx(), y))
                drawLine(gridColor, Offset((axisWidth - 1.dp).toPx(), y), Offset(size.width, y))
            }
        }
        axis.slots.forEachIndexed { row, slot ->
            val active = row == highlight?.activeRow
            Box(modifier = Modifier.offset(y = lines[row]).width(labelWidth).height(lines[row + 1] - lines[row]).testTag("slot-$row")
                .background(if (active) highlightColor.copy(alpha = .14f) else Color.Transparent),
                contentAlignment = Alignment.Center) {
                BasicText(slot.label, style = TextStyle(color = if (active) highlightColor else textColor,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, textAlign = TextAlign.Center),
                    maxLines = 2, autoSize = TextAutoSize.StepBased(7.sp, 10.sp, .5.sp))
            }
        }
        BoundaryTimeLabels(axis, lines,
            Modifier.offset(x = labelWidth).width(clockWidth).fillMaxSize(), textColor)
        repeat(7) { day ->
            axis.slots.forEachIndexed { row, slot ->
                Box(Modifier.offset(x = axisWidth + dayWidth * day, y = lines[row])
                    .width(dayWidth).height(lines[row + 1] - lines[row]).testTag("empty-$day-$row")
                    .semantics { contentDescription = "${monday.plusDays(day.toLong())} ${slot.start} 添加日程" }
                    .clickable(role = Role.Button) { onEmptyClick(monday.plusDays(day.toLong()), slot) })
            }
        }
        layout.forEach { placement ->
            val item = placement.item.value
            val laneWidth = dayWidth / placement.laneCount
            val color = item.course?.let { cardColors[it.course.id.hashCode().ushr(1) % cardColors.size] }
                ?: (MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer)
            ScheduleBlock(item, color.first, color.second, {
                item.course?.let(onCourseClick) ?: item.event?.let(onEventClick)
            }, Modifier.offset(x = axisWidth + dayWidth * item.day + laneWidth * placement.lane, y = rowPosition(item.firstRow))
                .width(laneWidth).height((rowPosition(item.endRow) - rowPosition(item.firstRow)).coerceAtLeast(1.dp)).padding(1.dp))
        }
        highlight?.let { current ->
            current.activeRow?.let { row ->
                val slot = axis.slots[row]
                TimetableTimeMarker(false, "当前时段 ${slot.label} ${slot.start}—${slot.end}",
                    Modifier.offset(x = axisWidth + dayWidth * current.day, y = lines[row])
                        .width(dayWidth).height(lines[row + 1] - lines[row]))
            }
            current.breakBoundary?.let { row ->
                TimetableTimeMarker(true, "当前为课间或休息时间",
                    Modifier.offset(x = axisWidth + dayWidth * current.day, y = lines[row] - 2.dp)
                        .width(dayWidth).height(4.dp))
            }
        }
    }
}

@Composable
private fun HeaderLabel(text: String, modifier: Modifier, highlighted: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.padding(horizontal = 2.dp).clip(RoundedCornerShape(7.dp)).background(if (highlighted) colors.primary else Color.Transparent),
        contentAlignment = Alignment.Center) {
        BasicText(text, style = TextStyle(color = if (highlighted) colors.onPrimary else colors.onSurfaceVariant,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Normal, textAlign = TextAlign.Center),
            maxLines = 2, autoSize = TextAutoSize.StepBased(7.sp, 10.sp, .5.sp))
    }
}

@Composable
private fun ScheduleBlock(item: BoardBlock, color: Color, contentColor: Color, onClick: () -> Unit, modifier: Modifier) {
    Box(modifier = modifier.testTag(item.tag).clip(RoundedCornerShape(5.dp)).background(color)
        .clickable(role = Role.Button, onClick = onClick)) {
        if (item.event != null) Box(Modifier.width(2.dp).fillMaxSize().background(contentColor.copy(alpha = .6f)))
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp, vertical = 1.dp)) {
            BasicText(item.title,
                style = TextStyle(color = contentColor, fontWeight = FontWeight.Medium),
                maxLines = 6, overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(7.sp, 10.5.sp, .5.sp),
                modifier = Modifier.weight(.65f))
            BasicText(item.subtitle, style = TextStyle(color = contentColor.copy(alpha = .8f)),
                maxLines = 3, overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(7.sp, 9.sp, .5.sp),
                modifier = Modifier.weight(.35f))
        }
    }
}
