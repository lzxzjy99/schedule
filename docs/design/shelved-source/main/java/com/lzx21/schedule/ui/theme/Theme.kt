package com.lzx21.schedule.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LightColors = lightColorScheme(
    primary = Color(0xFF315C4B), onPrimary = Color.White,
    primaryContainer = Color(0xFFDFEBE2), onPrimaryContainer = Color(0xFF243F31),
    secondary = Color(0xFF49645B), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE6ECE8), onSecondaryContainer = Color(0xFF324A40),
    tertiary = Color(0xFF886638), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF0E6D6), onTertiaryContainer = Color(0xFF614A2B),
    background = Color(0xFFF6F5F0), surface = Color(0xFFFCFBF7),
    surfaceContainerLowest = Color(0xFFFFFEFA), surfaceContainerLow = Color(0xFFF1F1EA),
    surfaceContainer = Color(0xFFEDEEE6), surfaceContainerHigh = Color(0xFFE7EAE1),
    surfaceContainerHighest = Color(0xFFE0E5DA),
    onBackground = Color(0xFF202A23), onSurface = Color(0xFF202A23), onSurfaceVariant = Color(0xFF5E6960),
    outline = Color(0xFF829084), outlineVariant = Color(0xFFDCE1D6),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFA0D1B9), onPrimary = Color(0xFF073827),
    primaryContainer = Color(0xFF293F34), onPrimaryContainer = Color(0xFFD7EBDD),
    secondary = Color(0xFFADCABE), onSecondary = Color(0xFF1C372D),
    secondaryContainer = Color(0xFF2E3D36), onSecondaryContainer = Color(0xFFD4E5D9),
    tertiary = Color(0xFFDDC096), onTertiary = Color(0xFF402E13),
    tertiaryContainer = Color(0xFF493B27), onTertiaryContainer = Color(0xFFF0DDBF),
    background = Color(0xFF121713), surface = Color(0xFF19201A),
    surfaceContainerLowest = Color(0xFF101511), surfaceContainerLow = Color(0xFF1E261F),
    surfaceContainer = Color(0xFF252D26), surfaceContainerHigh = Color(0xFF2B342C),
    surfaceContainerHighest = Color(0xFF333D34),
    onBackground = Color(0xFFE4EADF), onSurface = Color(0xFFE4EADF), onSurfaceVariant = Color(0xFFBDC9BF),
    outline = Color(0xFF89978B), outlineVariant = Color(0xFF374539),
)

private val ScheduleTypography = Typography(
    headlineSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 24.sp, lineHeight = 32.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 23.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 17.sp),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 15.sp),
)

private val ScheduleShapes = Shapes(extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(22.dp), extraLarge = RoundedCornerShape(28.dp))

@Composable
fun ScheduleTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = ScheduleTypography, shapes = ScheduleShapes, content = content)
}
