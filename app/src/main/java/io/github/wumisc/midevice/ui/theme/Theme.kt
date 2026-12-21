package io.github.wumisc.midevice.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val DeepBg = Color(0xFF0B1020)
val CardBg = Color(0xFF141C33)
val CardBgElevated = Color(0xFF1B2544)
val AccentBlue = Color(0xFF5B9BFF)
val AccentCyan = Color(0xFF7FE0C3)
val TextPrimary = Color(0xFFEAF0FF)
val TextSecondary = Color(0xFF9AA8C7)
val DangerRed = Color(0xFFFF6B6B)

private val MiDeviceColors = darkColorScheme(
    primary = AccentBlue,
    onPrimary = Color(0xFF07122A),
    secondary = AccentCyan,
    onSecondary = Color(0xFF062018),
    background = DeepBg,
    onBackground = TextPrimary,
    surface = CardBg,
    onSurface = TextPrimary,
    surfaceVariant = CardBgElevated,
    onSurfaceVariant = TextSecondary,
    outline = Color(0xFF33415F),
    error = DangerRed,
)

@Composable
fun MiDeviceTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = MiDeviceColors, content = content)
}