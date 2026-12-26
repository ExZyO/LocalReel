package com.localreel.app.data.prefs

import android.content.Context
import com.localreel.app.feature.player.HorizontalSwipeMode
import com.localreel.app.feature.player.PlayerBehaviorConfig
import com.localreel.app.feature.player.PlayerControlStyle
import com.localreel.app.feature.player.PlayerLayoutConfig
import com.localreel.app.feature.player.PlayerLayoutOps
import com.localreel.app.feature.player.StatusHudMode
import com.localreel.app.feature.player.StatusHudPosition
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Dedicated preferences store for customizable player HUD layout, visual button style,
 * gestures, auto-hide controls, and fullscreen status mini-HUD.
 */
class PlayerCustomPrefs(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("localreel_prefs", Context.MODE_PRIVATE)

    private val _layoutConfig = MutableStateFlow(readLayout())
    val layoutConfig: StateFlow<PlayerLayoutConfig> = _layoutConfig.asStateFlow()

    private val _controlStyle = MutableStateFlow(readStyle())
    val controlStyle: StateFlow<PlayerControlStyle> = _controlStyle.asStateFlow()

    private val _behavior = MutableStateFlow(readBehavior())
    val behavior: StateFlow<PlayerBehaviorConfig> = _behavior.asStateFlow()

    fun setLayoutConfig(next: PlayerLayoutConfig) {
        _layoutConfig.value = next
        prefs.edit().putString(KEY_LAYOUT_JSON, PlayerLayoutOps.encodeLayoutJson(next)).apply()
    }

    fun resetLayoutConfig() = setLayoutConfig(PlayerLayoutConfig())

    fun setControlStyle(next: PlayerControlStyle) {
        _controlStyle.value = next
        prefs.edit().putString(KEY_STYLE_JSON, PlayerLayoutOps.encodeStyleJson(next)).apply()
    }

    fun resetControlStyle() = setControlStyle(PlayerControlStyle())

    fun updateBehavior(transform: (PlayerBehaviorConfig) -> PlayerBehaviorConfig) {
        val next = transform(_behavior.value)
        if (next == _behavior.value) return
        _behavior.value = next
        prefs.edit()
            .putString(KEY_HORIZ_SWIPE, next.horizontalSwipeMode.name)
            .putInt(KEY_DOUBLE_TAP_SEC, next.doubleTapSeekSec)
            .putFloat(KEY_HOLD_SPEED_DEFAULT, next.holdSpeedDefault)
            .putInt(KEY_HOLD_SPEED_STEP_DP, next.holdSpeedStepDp)
            .putInt(KEY_AUTO_HIDE_SEC, next.autoHideControlsSec)
            .putString(KEY_STATUS_HUD_MODE, next.statusHudMode.name)
            .putBoolean(KEY_STATUS_HUD_CLOCK, next.statusHudShowClock)
            .putBoolean(KEY_STATUS_HUD_BATTERY, next.statusHudShowBattery)
            .putString(KEY_STATUS_HUD_POS, next.statusHudPosition.name)
            .apply()
    }

    private fun readLayout(): PlayerLayoutConfig {
        val raw = prefs.getString(KEY_LAYOUT_JSON, null) ?: return PlayerLayoutConfig()
        return PlayerLayoutOps.decodeLayoutJson(raw) ?: PlayerLayoutConfig()
    }

    private fun readStyle(): PlayerControlStyle {
        val raw = prefs.getString(KEY_STYLE_JSON, null) ?: return PlayerControlStyle()
        return PlayerLayoutOps.decodeStyleJson(raw) ?: PlayerControlStyle()
    }

    private fun readBehavior(): PlayerBehaviorConfig = PlayerBehaviorConfig(
        horizontalSwipeMode = enumByName(prefs.getString(KEY_HORIZ_SWIPE, null), HorizontalSwipeMode.SCRUB),
        doubleTapSeekSec = prefs.getInt(KEY_DOUBLE_TAP_SEC, 10).coerceIn(5, 30),
        holdSpeedDefault = prefs.getFloat(KEY_HOLD_SPEED_DEFAULT, 2.0f).coerceIn(1.5f, 3.0f),
        holdSpeedStepDp = prefs.getInt(KEY_HOLD_SPEED_STEP_DP, 32).coerceIn(18, 56),
        autoHideControlsSec = prefs.getInt(KEY_AUTO_HIDE_SEC, 0).coerceIn(0, 15),
        statusHudMode = enumByName(prefs.getString(KEY_STATUS_HUD_MODE, null), StatusHudMode.OFF),
        statusHudShowClock = prefs.getBoolean(KEY_STATUS_HUD_CLOCK, true),
        statusHudShowBattery = prefs.getBoolean(KEY_STATUS_HUD_BATTERY, true),
        statusHudPosition = enumByName(prefs.getString(KEY_STATUS_HUD_POS, null), StatusHudPosition.TOP_RIGHT)
    )

    private inline fun <reified T : Enum<T>> enumByName(name: String?, default: T): T =
        if (name == null) default else enumValues<T>().firstOrNull { it.name == name } ?: default

    private companion object {
        const val KEY_LAYOUT_JSON = "player_layout_json_v1"
        const val KEY_STYLE_JSON = "player_style_json_v1"
        const val KEY_HORIZ_SWIPE = "player_horiz_swipe_mode"
        const val KEY_DOUBLE_TAP_SEC = "player_double_tap_seek_sec"
        const val KEY_HOLD_SPEED_DEFAULT = "player_hold_speed_default"
        const val KEY_HOLD_SPEED_STEP_DP = "player_hold_speed_step_dp"
        const val KEY_AUTO_HIDE_SEC = "player_auto_hide_sec"
        const val KEY_STATUS_HUD_MODE = "player_status_hud_mode"
        const val KEY_STATUS_HUD_CLOCK = "player_status_hud_clock"
        const val KEY_STATUS_HUD_BATTERY = "player_status_hud_battery"
        const val KEY_STATUS_HUD_POS = "player_status_hud_pos"
    }
}
