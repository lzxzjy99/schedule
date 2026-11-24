package com.lzx21.schedule.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Drawn above cards, without a pointer handler so all existing clicks pass through. */
@Composable
fun TimetableTimeMarker(isBreak: Boolean, description: String, modifier: Modifier) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier.testTag(if (isBreak) "current-time-break" else "current-time-block")
        .semantics { contentDescription = description }) {
        if (isBreak) {
            drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), strokeWidth = 3.dp.toPx())
        } else {
            val stroke = 2.dp.toPx()
            drawRoundRect(color, topLeft = Offset(stroke / 2, stroke / 2),
                size = Size((size.width - stroke).coerceAtLeast(0f), (size.height - stroke).coerceAtLeast(0f)),
                cornerRadius = CornerRadius(3.dp.toPx()), style = Stroke(stroke))
        }
    }
}
