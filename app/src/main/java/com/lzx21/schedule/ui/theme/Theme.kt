package com.lzx21.schedule.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF344B71),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE1E9F6),
    onPrimaryContainer = Color(0xFF273D60),
    secondaryContainer = Color(0xFFE0EDE7),
    onSecondaryContainer = Color(0xFF294D40),
    tertiaryContainer = Color(0xFFF4E8D7),
    onTertiaryContainer = Color(0xFF654C2F),
    background = Color(0xFFF6F7FA),
    surface = Color(0xFFFCFCFE),
    surfaceContainerLow = Color(0xFFF0F2F7),
    surfaceContainerHigh = Color(0xFFE9EDF4),
    outlineVariant = Color(0xFFDDE2EB),
    onSurface = Color(0xFF202C40),
    onSurfaceVariant = Color(0xFF677387),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFB5C7E8),
    onPrimary = Color(0xFF213551),
    primaryContainer = Color(0xFF2B3D59),
    onPrimaryContainer = Color(0xFFDCE7FB),
    secondaryContainer = Color(0xFF293F37),
    onSecondaryContainer = Color(0xFFCEE8DA),
    tertiaryContainer = Color(0xFF493D2D),
    onTertiaryContainer = Color(0xFFEEDCC3),
    background = Color(0xFF121820),
    surface = Color(0xFF171F29),
    surfaceContainerLow = Color(0xFF1E2835),
    surfaceContainerHigh = Color(0xFF263140),
    outlineVariant = Color(0xFF313D4E),
    onSurface = Color(0xFFE5EAF2),
    onSurfaceVariant = Color(0xFFA9B6C8),
)

@Composable
fun ScheduleTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
