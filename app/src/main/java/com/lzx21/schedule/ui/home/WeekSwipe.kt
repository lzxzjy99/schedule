package com.lzx21.schedule.ui.home

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.abs

@Composable
fun Modifier.weekSwipe(enabled: Boolean, onPrevious: () -> Unit, onNext: () -> Unit): Modifier {
    val previous = rememberUpdatedState(onPrevious)
    val next = rememberUpdatedState(onNext)
    val threshold = with(LocalDensity.current) { 48.dp.toPx() }
    return pointerInput(enabled, threshold) {
        if (!enabled) return@pointerInput
        var horizontal = 0f
        var vertical = 0f
        detectHorizontalDragGestures(onDragStart = { horizontal = 0f; vertical = 0f },
            onDragCancel = { horizontal = 0f; vertical = 0f }, onDragEnd = {
                if (abs(horizontal) >= threshold && abs(horizontal) > abs(vertical) * 1.25f) {
                    if (horizontal > 0) previous.value() else next.value()
                }
            }, onHorizontalDrag = { change, amount ->
                horizontal += amount
                vertical += change.position.y - change.previousPosition.y
                change.consume()
            })
    }
}
