package com.lzx21.schedule.ui.home

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private enum class TimePosition { Above, Below, Center }
private data class ClockLabel(val row: Int, val time: LocalTime, val position: TimePosition)

/** End/start times sit above/below their shared grid tick; identical times appear once. */
@Composable
internal fun BoundaryTimeLabels(axis: CompactTimetableAxis, lines: List<Dp>, modifier: Modifier, color: Color) {
    val time = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val clocks = remember(axis) {
        axis.boundaries.flatMap { boundary ->
            boundary.times.mapIndexed { index, value ->
                val position = when {
                    boundary.row == 0 -> TimePosition.Below
                    boundary.row == axis.rowCount -> TimePosition.Above
                    boundary.times.size == 1 -> TimePosition.Center
                    index == 0 -> TimePosition.Above
                    else -> TimePosition.Below
                }
                ClockLabel(boundary.row, value, position)
            }
        }
    }
    Layout(modifier = modifier, content = {
        clocks.forEach { clock ->
            BasicText(clock.time.format(time),
                style = TextStyle(color = color, textAlign = TextAlign.Right, fontFamily = FontFamily.Monospace),
                softWrap = false, maxLines = 1, autoSize = TextAutoSize.StepBased(4.sp, 8.sp, .5.sp),
                modifier = Modifier.testTag("time-boundary-${clock.row}-${clock.position.name}"))
        }
    }) { measurables, constraints ->
        val width = (constraints.maxWidth - 2.dp.roundToPx()).coerceAtLeast(0)
        val gap = 1.dp.roundToPx()
        val minRowHeight = lines.zipWithNext().minOf { (first, last) -> (last - first).roundToPx() }
        // Each row reserves one half for its start and one half for its end, even in landscape.
        val maxLabelHeight = (minRowHeight / 2 - gap).coerceAtLeast(1)
        val labels = measurables.map { it.measure(Constraints(maxWidth = width, maxHeight = maxLabelHeight)) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            labels.forEachIndexed { index, label ->
                val clock = clocks[index]
                val line = lines[clock.row].roundToPx()
                val y = when (clock.position) {
                    TimePosition.Above -> line - gap - label.height
                    TimePosition.Below -> line + gap
                    TimePosition.Center -> (line - label.height / 2f).roundToInt()
                }
                label.placeRelative(width - label.width, y)
            }
        }
    }
}
