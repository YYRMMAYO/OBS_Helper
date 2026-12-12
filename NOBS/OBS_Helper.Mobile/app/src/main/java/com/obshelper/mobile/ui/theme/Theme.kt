package com.obshelper.mobile.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val DarkColors = darkColorScheme(
    primary = Color(0xFF4DA3FF),
    onPrimary = Color(0xFF04121F),
    primaryContainer = Color(0xFF123A5E),
    onPrimaryContainer = Color(0xFFD6E9FF),
    secondary = Color(0xFF7BD4A9),
    onSecondary = Color(0xFF042014),
    tertiary = Color(0xFFFFC46B),
    background = Color(0xFF0B1220),
    onBackground = Color(0xFFE8EEF7),
    surface = Color(0xFF121C2E),
    onSurface = Color(0xFFE8EEF7),
    surfaceVariant = Color(0xFF1B2740),
    onSurfaceVariant = Color(0xFFB8C6DC),
    outline = Color(0xFF2B3A55),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF250204),
)

private val AppTypography = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp),
    bodyMedium = TextStyle(fontSize = 15.sp),
    bodySmall = TextStyle(fontSize = 13.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun ObsHelperTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkColors, typography = AppTypography, content = content)
}
