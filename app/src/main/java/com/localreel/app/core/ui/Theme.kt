package com.localreel.app.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object ReelColors {
    val Background = Color(0xFF0A0C12)
    val Surface = Color(0xFF141824)
    val SurfaceElevated = Color(0xFF1D2333)
    val Border = Color(0x28FFFFFF)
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

/** Crisp flat architectural toggle button (replaces Material3 FilterChip / pill bubbles everywhere). */
@Composable
fun FlatToggleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (selected) ReelColors.Accent.copy(alpha = 0.22f) else ReelColors.SurfaceElevated)
            .border(1.dp, if (selected) ReelColors.Accent else ReelColors.Border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) ReelColors.Accent else ReelColors.TextPrimary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}
