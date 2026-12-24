package com.localreel.app.core.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object ReelColors {
    val Background = Color(0xFF0A0C12)
    val Surface = Color(0xFF141824)
    val SurfaceElevated = Color(0xFF1D2333)
    val PillSurface = Color(0xF01F2638)
    val PlaceholderBg = Color(0xFF121620)
    val PlaceholderWave = Color(0xFF202636)
    val Accent = Color(0xFF7B9DFF)
    val AccentGreen = Color(0xFF34D399)
    val AccentAmber = Color(0xFFFBBF24)
    val TextPrimary = Color(0xFFF2F5FA)
    val TextSecondary = Color(0xFF94A0B8)
    val Danger = Color(0xFFFF6B6B)
}

private val LocalReelColorScheme = darkColorScheme(
    primary = ReelColors.Accent,
    onPrimary = Color(0xFF081020),
    background = ReelColors.Background,
    onBackground = ReelColors.TextPrimary,
    surface = ReelColors.Surface,
    onSurface = ReelColors.TextPrimary,
    surfaceVariant = ReelColors.SurfaceElevated,
    onSurfaceVariant = ReelColors.TextSecondary,
    error = ReelColors.Danger,
    onError = Color.White
)

@Composable
fun LocalReelTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = LocalReelColorScheme, content = content)
}
