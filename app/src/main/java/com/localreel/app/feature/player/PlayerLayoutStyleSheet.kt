package com.localreel.app.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.ui.ReelColors

/**
 * Floating visual style card for the live Player Layout Editor (adapted from REX-Player's
 * LayoutEditorStyleSheet — sits cleanly in the middle so top & bottom bars stay visible live).
 */
@Composable
fun PlayerLayoutStyleCard(
    style: PlayerControlStyle,
    onStyleChange: (PlayerControlStyle) -> Unit,
    onResetStyle: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pillVisible = style.showBackground || style.showBorder
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xEB141822))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Button Style (Live Preview)", color = ReelColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = onResetStyle) { Text("Reset", color = ReelColors.TextSecondary, fontSize = 12.sp) }
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Close", tint = Color.White) }
        }

        StyleSliderRow(
            label = "Pill / Corner Roundness",
            hint = if (pillVisible) "Shapes button backgrounds & borders (square → full pill)" else "Turns on button background automatically when dragged",
            valueLabel = "${style.cornerRadiusDp.toInt()}dp",
            value = style.cornerRadiusDp,
            range = 0f..24f
        ) { radius ->
            val autoBg = if (!style.showBackground && !style.showBorder) true else style.showBackground
            onStyleChange(style.copy(cornerRadiusDp = radius, showBackground = autoBg))
        }

        StyleSliderRow(
            label = "Button Size",
            hint = "Scales all top, quick-strip, and bottom buttons",
            valueLabel = "${(style.buttonScale * 100f).toInt()}%",
            value = style.buttonScale,
            range = 0.85f..1.25f
        ) { onStyleChange(style.copy(buttonScale = it)) }

        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Button Background Pill", color = Color.White, fontSize = 13.sp)
            Switch(checked = style.showBackground, onCheckedChange = { onStyleChange(style.copy(showBackground = it)) })
        }
        if (style.showBackground) {
            StyleSliderRow("Background Opacity", "", "${(style.backgroundOpacity * 100f).toInt()}%", style.backgroundOpacity, 0.12f..0.90f) {
                onStyleChange(style.copy(backgroundOpacity = it))
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Button Outline Border", color = Color.White, fontSize = 13.sp)
            Switch(checked = style.showBorder, onCheckedChange = { onStyleChange(style.copy(showBorder = it)) })
        }
        if (style.showBorder) {
            StyleSliderRow("Border Opacity", "", "${(style.borderOpacity * 100f).toInt()}%", style.borderOpacity, 0.12f..0.90f) {
                onStyleChange(style.copy(borderOpacity = it))
            }
        }
    }
}

@Composable
private fun StyleSliderRow(label: String, hint: String, valueLabel: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Color(0xEEFFFFFF), fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(valueLabel, color = ReelColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (hint.isNotEmpty()) Text(hint, color = ReelColors.TextSecondary, fontSize = 10.5.sp)
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = ReelColors.Accent, activeTrackColor = ReelColors.Accent)
        )
    }
}

@Composable
internal fun EditableButtonToken(id: PlayerActionId, compact: Boolean, selected: Boolean, style: PlayerControlStyle, onClick: () -> Unit) {
    val scale = style.buttonScale.coerceIn(0.85f, 1.25f)
    val ring = if (selected) Modifier.border(2.dp, ReelColors.Accent, RoundedCornerShape(style.cornerRadiusDp.dp)) else Modifier
    if (compact) {
        Box(
            modifier = Modifier.size((36f * scale).dp).applyControlStyle(style, selected).then(ring).clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(actionPreviewIcon(id), id.shortLabel, tint = if (selected) ReelColors.Accent else Color.White, modifier = Modifier.size((19f * scale).dp))
        }
    } else {
        Column(
            modifier = Modifier.applyControlStyle(style, selected).then(ring).clickable(onClick = onClick).padding(horizontal = 7.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(actionPreviewIcon(id), id.shortLabel, tint = if (selected) ReelColors.Accent else Color.White, modifier = Modifier.size((17f * scale).dp))
            Text(id.shortLabel, color = if (selected) ReelColors.Accent else Color.White, fontSize = (9.5f * scale).sp, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
internal fun MoveChip(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier = modifier.clip(RoundedCornerShape(8.dp)).background(ReelColors.SurfaceElevated).clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, label, tint = ReelColors.Accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
    }
}
