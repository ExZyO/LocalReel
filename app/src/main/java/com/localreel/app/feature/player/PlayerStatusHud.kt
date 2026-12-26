package com.localreel.app.feature.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.ui.ReelColors
import kotlinx.coroutines.delay
import java.util.Date

private val MiniHudShadow = Shadow(color = Color(0xE6000000), offset = Offset(0f, 1.5f), blurRadius = 6f)
private val MiniHudPillShape = RoundedCornerShape(6.dp)

/**
 * Minimal fullscreen corner status HUD showing live clock and battery percentage
 * (adapted from mpvRx's PersistentStatusHud design).
 */
@Composable
fun PlayerStatusHud(
    behavior: PlayerBehaviorConfig,
    uiHidden: Boolean,
    modifier: Modifier = Modifier
) {
    val visible = when (behavior.statusHudMode) {
        StatusHudMode.OFF -> false
        StatusHudMode.WHEN_HIDDEN -> uiHidden
        StatusHudMode.ALWAYS -> true
    }
    if (!visible || (!behavior.statusHudShowClock && !behavior.statusHudShowBattery)) return

    val context = LocalContext.current
    var clockText by remember { mutableStateOf(DateFormat.getTimeFormat(context).format(Date())) }
    var batteryPct by remember { mutableIntStateOf(readBatteryPercent(context)) }
    var isCharging by remember { mutableStateOf(readIsCharging(context)) }

    LaunchedEffect(behavior.statusHudShowClock) {
        if (!behavior.statusHudShowClock) return@LaunchedEffect
        val fmt = DateFormat.getTimeFormat(context)
        while (true) {
            clockText = fmt.format(Date())
            val msIntoMinute = System.currentTimeMillis() % 60_000L
            delay((60_000L - msIntoMinute).coerceAtLeast(1_000L))
        }
    }

    DisposableEffect(context, behavior.statusHudShowBattery) {
        if (!behavior.statusHudShowBattery) return@DisposableEffect onDispose {}
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent == null) return
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                if (level >= 0) batteryPct = ((level * 100f) / scale).toInt().coerceIn(0, 100)
                val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            }
        }
        runCatching { context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    val align = when (behavior.statusHudPosition) {
        StatusHudPosition.TOP_RIGHT -> Alignment.TopEnd
        StatusHudPosition.TOP_LEFT -> Alignment.TopStart
        StatusHudPosition.BOTTOM_RIGHT -> Alignment.BottomEnd
        StatusHudPosition.BOTTOM_LEFT -> Alignment.BottomStart
    }
    val isTop = behavior.statusHudPosition == StatusHudPosition.TOP_RIGHT || behavior.statusHudPosition == StatusHudPosition.TOP_LEFT

    Box(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .align(align)
                .windowInsetsPadding(if (isTop) WindowInsets.statusBars else WindowInsets.navigationBars)
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(horizontal = 12.dp, vertical = if (isTop) 8.dp else 10.dp)
                .background(Color(0x66000000), MiniHudPillShape)
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            if (behavior.statusHudShowClock) {
                Text(
                    text = clockText,
                    style = TextStyle(color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, shadow = MiniHudShadow)
                )
            }
            if (behavior.statusHudShowBattery && batteryPct >= 0) {
                val battTint = when {
                    isCharging -> ReelColors.AccentGreen
                    batteryPct <= 15 -> ReelColors.Danger
                    else -> Color.White
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    Icon(
                        imageVector = if (isCharging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryFull,
                        contentDescription = null,
                        tint = battTint,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "$batteryPct%",
                        style = TextStyle(color = battTint, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, shadow = MiniHudShadow)
                    )
                }
            }
        }
    }
}

private fun readBatteryPercent(context: Context): Int = runCatching {
    val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager ?: return -1
    bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
}.getOrDefault(-1)

private fun readIsCharging(context: Context): Boolean = runCatching {
    val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager ?: return false
    bm.isCharging
}.getOrDefault(false)
