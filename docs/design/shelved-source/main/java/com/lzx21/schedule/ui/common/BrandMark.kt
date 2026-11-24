package com.lzx21.schedule.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/** A page for classes, a small clock for personal time. Decorative, with the adjacent wordmark providing the name. */
@Composable
fun BrandMark(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Canvas(modifier.size(32.dp)) {
        val unit = size.minDimension / 32f
        val stroke = 1.7f * unit
        drawRoundRect(colors.primary, Offset(3f * unit, 3f * unit), Size(19f * unit, 25f * unit),
            CornerRadius(3.5f * unit), style = Stroke(stroke))
        drawLine(colors.primary, Offset(8f * unit, 10f * unit), Offset(17f * unit, 10f * unit), stroke, StrokeCap.Round)
        drawLine(colors.primary, Offset(8f * unit, 15f * unit), Offset(14f * unit, 15f * unit), stroke, StrokeCap.Round)
        val center = Offset(23f * unit, 23f * unit)
        drawCircle(colors.surface, 8.5f * unit, center)
        drawCircle(colors.tertiary, 6.5f * unit, center, style = Stroke(stroke))
        drawLine(colors.tertiary, center, Offset(23f * unit, 19.5f * unit), stroke, StrokeCap.Round)
        drawLine(colors.tertiary, center, Offset(26f * unit, 24f * unit), stroke, StrokeCap.Round)
    }
}
