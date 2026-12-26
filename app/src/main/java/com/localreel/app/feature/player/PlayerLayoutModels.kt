package com.localreel.app.feature.player

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject

enum class PlayerZone(val label: String) {
    TOP_RIGHT("Top Bar"),
    QUICK_ROW("Quick Strip"),
    BOTTOM_LEFT("Bottom Left"),
    BOTTOM_RIGHT("Bottom Right")
}

enum class PlayerActionId(val label: String, val shortLabel: String, val hideInVault: Boolean = false) {
    DECODER("Decoder (HW+/SW)", "HW+"),
    CAST("Cast to TV", "Cast", hideInVault = true),
    PIP("Picture-in-Picture", "PiP"),
    SORT("Sort Queue", "Sort"),
    MORE("More Menu", "More"),
    BG_PLAY("Background Play", "BG Play"),
    SPEED("Playback Speed", "Speed"),
    LOOP("Loop / Auto-Next", "Loop"),
    SKIP_SILENCE("Skip Silence", "Skip Sil."),
    EQ_DSP("Equalizer / DSP", "EQ/DSP"),
    LYRICS("Lyrics", "Lyrics"),
    STATS("Playback Stats", "Stats"),
    FRAME_TOOLS("Frame Step Bar", "Frame"),
    TRIM_GIF("Trim / GIF Export", "Trim/GIF", hideInVault = true),
    SNAPSHOT("Screenshot", "Snap"),
    CHAPTERS("Chapters", "Chapters"),
    BOOKMARK("Bookmarks", "Bookmark", hideInVault = true),
    AB_REPEAT("A-B Repeat", "A-B"),
    SLEEP_TIMER("Sleep Timer", "Sleep"),
    MIRROR("Mirror Video", "Mirror"),
    NIGHT_MODE("Night Audio", "Night"),
    MUTE("Mute Audio", "Mute"),
    ROTATION_LOCK("Rotation Lock", "Rot Lock"),
    HIDE_UI("Hide Controls", "Hide UI"),
    LOCK_TOUCH("Lock Touch", "Lock"),
    ROTATE("Rotate Screen", "Rotate"),
    ASPECT_RATIO("Aspect Ratio", "Aspect"),
    RENAME("Rename File", "Rename", hideInVault = true),
    DELETE("Move to Trash", "Trash", hideInVault = true)
}

enum class HorizontalSwipeMode(val label: String) {
    SCRUB("Timeline Scrub"),
    EXIT("Swipe to Exit"),
    OFF("Off")
}

enum class StatusHudMode(val label: String) {
    OFF("Off"),
    WHEN_HIDDEN("When Hidden"),
    ALWAYS("Always")
}

enum class StatusHudPosition(val label: String) {
    TOP_RIGHT("Top Right"),
    TOP_LEFT("Top Left"),
    BOTTOM_RIGHT("Bottom Right"),
    BOTTOM_LEFT("Bottom Left")
}

@Immutable
data class OrientationLayout(
    val zones: Map<PlayerZone, List<PlayerActionId>>
) {
    fun buttonsIn(zone: PlayerZone): List<PlayerActionId> = zones[zone].orEmpty()

    fun zoneOf(action: PlayerActionId): PlayerZone? =
        PlayerZone.entries.firstOrNull { action in zones[it].orEmpty() }

    fun allPlaced(): Set<PlayerActionId> = zones.values.flatten().toSet()
}

@Immutable
data class PlayerLayoutConfig(
    val portrait: OrientationLayout = PlayerLayoutOps.defaultPortrait(),
    val landscape: OrientationLayout = PlayerLayoutOps.defaultLandscape()
) {
    fun forOrientation(isLandscape: Boolean): OrientationLayout = if (isLandscape) landscape else portrait

    fun updateOrientation(isLandscape: Boolean, next: OrientationLayout): PlayerLayoutConfig =
        if (isLandscape) copy(landscape = next) else copy(portrait = next)
}

@Immutable
data class PlayerControlStyle(
    val cornerRadiusDp: Float = 6f,
    val showBackground: Boolean = false,
    val backgroundOpacity: Float = 0.45f,
    val showBorder: Boolean = false,
    val borderOpacity: Float = 0.35f,
    val buttonScale: Float = 1.0f
)

@Immutable
data class PlayerBehaviorConfig(
    val horizontalSwipeMode: HorizontalSwipeMode = HorizontalSwipeMode.SCRUB,
    val doubleTapSeekSec: Int = 10,
    val holdSpeedDefault: Float = 2.0f,
    val holdSpeedStepDp: Int = 32,
    val autoHideControlsSec: Int = 0,
    val statusHudMode: StatusHudMode = StatusHudMode.OFF,
    val statusHudShowClock: Boolean = true,
    val statusHudShowBattery: Boolean = true,
    val statusHudPosition: StatusHudPosition = StatusHudPosition.TOP_RIGHT
)

/**
 * Pure, unit-testable transformations & JSON serialization for [PlayerLayoutConfig]
 * and [PlayerControlStyle] (adapted from REX-Player's PlayerLayoutOps design).
 */
object PlayerLayoutOps {

    fun defaultTopRight(): List<PlayerActionId> = listOf(
        PlayerActionId.DECODER,
        PlayerActionId.CAST,
        PlayerActionId.PIP,
        PlayerActionId.SORT,
        PlayerActionId.MORE
    )

    fun defaultQuickRow(): List<PlayerActionId> = listOf(
        PlayerActionId.BG_PLAY,
        PlayerActionId.SPEED,
        PlayerActionId.LOOP,
        PlayerActionId.SKIP_SILENCE,
        PlayerActionId.EQ_DSP,
        PlayerActionId.LYRICS,
        PlayerActionId.STATS,
        PlayerActionId.FRAME_TOOLS,
        PlayerActionId.TRIM_GIF,
        PlayerActionId.SNAPSHOT,
        PlayerActionId.CHAPTERS,
        PlayerActionId.BOOKMARK,
        PlayerActionId.AB_REPEAT,
        PlayerActionId.SLEEP_TIMER,
        PlayerActionId.MIRROR,
        PlayerActionId.NIGHT_MODE,
        PlayerActionId.MUTE,
        PlayerActionId.ROTATION_LOCK,
        PlayerActionId.HIDE_UI
    )

    fun defaultPortrait(): OrientationLayout = OrientationLayout(
        mapOf(
            PlayerZone.TOP_RIGHT to defaultTopRight(),
            PlayerZone.QUICK_ROW to defaultQuickRow(),
            PlayerZone.BOTTOM_LEFT to listOf(PlayerActionId.LOCK_TOUCH, PlayerActionId.ROTATE),
            PlayerZone.BOTTOM_RIGHT to listOf(PlayerActionId.ASPECT_RATIO, PlayerActionId.RENAME, PlayerActionId.DELETE)
        )
    )

    fun defaultLandscape(): OrientationLayout = OrientationLayout(
        mapOf(
            PlayerZone.TOP_RIGHT to defaultTopRight(),
            PlayerZone.QUICK_ROW to defaultQuickRow(),
            PlayerZone.BOTTOM_LEFT to listOf(PlayerActionId.LOCK_TOUCH, PlayerActionId.ROTATE),
            PlayerZone.BOTTOM_RIGHT to listOf(PlayerActionId.ASPECT_RATIO)
        )
    )

    fun unusedActions(layout: OrientationLayout): List<PlayerActionId> {
        val placed = layout.allPlaced()
        return PlayerActionId.entries.filter { it !in placed }
    }

    fun moveWithinZone(layout: OrientationLayout, zone: PlayerZone, action: PlayerActionId, delta: Int): OrientationLayout {
        val current = layout.buttonsIn(zone).toMutableList()
        val idx = current.indexOf(action)
        if (idx < 0) return layout
        val target = (idx + delta).coerceIn(0, current.lastIndex)
        if (target == idx) return layout
        current.removeAt(idx)
        current.add(target, action)
        return OrientationLayout(layout.zones + (zone to current.toList()))
    }

    fun moveToZone(layout: OrientationLayout, action: PlayerActionId, targetZone: PlayerZone): OrientationLayout {
        val cleaned = layout.zones.mapValues { (_, list) -> list.filterNot { it == action } }.toMutableMap()
        val dest = cleaned[targetZone].orEmpty() + action
        cleaned[targetZone] = dest
        return OrientationLayout(cleaned)
    }

    fun hideAction(layout: OrientationLayout, action: PlayerActionId): OrientationLayout =
        OrientationLayout(layout.zones.mapValues { (_, list) -> list.filterNot { it == action } })

    fun addAction(layout: OrientationLayout, action: PlayerActionId, targetZone: PlayerZone): OrientationLayout =
        moveToZone(layout, action, targetZone)

    fun deduplicate(layout: OrientationLayout): OrientationLayout {
        val seen = HashSet<PlayerActionId>()
        val out = LinkedHashMap<PlayerZone, List<PlayerActionId>>()
        for (z in PlayerZone.entries) {
            out[z] = layout.zones[z].orEmpty().filter { seen.add(it) }
        }
        return OrientationLayout(out)
    }

    fun encodeLayoutJson(config: PlayerLayoutConfig): String = JSONObject()
        .put("version", 1)
        .put("portrait", encodeOrientation(config.portrait))
        .put("landscape", encodeOrientation(config.landscape))
        .toString()

    fun decodeLayoutJson(raw: String): PlayerLayoutConfig? = runCatching {
        val obj = JSONObject(raw)
        val p = obj.optJSONObject("portrait")?.let(::decodeOrientation) ?: defaultPortrait()
        val l = obj.optJSONObject("landscape")?.let(::decodeOrientation) ?: defaultLandscape()
        PlayerLayoutConfig(deduplicate(p), deduplicate(l))
    }.getOrNull()

    fun encodeStyleJson(style: PlayerControlStyle): String = JSONObject()
        .put("cornerRadiusDp", style.cornerRadiusDp.toDouble())
        .put("showBackground", style.showBackground)
        .put("backgroundOpacity", style.backgroundOpacity.toDouble())
        .put("showBorder", style.showBorder)
        .put("borderOpacity", style.borderOpacity.toDouble())
        .put("buttonScale", style.buttonScale.toDouble())
        .toString()

    fun decodeStyleJson(raw: String): PlayerControlStyle? = runCatching {
        val o = JSONObject(raw)
        PlayerControlStyle(
            cornerRadiusDp = o.optDouble("cornerRadiusDp", 6.0).toFloat().coerceIn(0f, 24f),
            showBackground = o.optBoolean("showBackground", false),
            backgroundOpacity = o.optDouble("backgroundOpacity", 0.45).toFloat().coerceIn(0.1f, 1f),
            showBorder = o.optBoolean("showBorder", false),
            borderOpacity = o.optDouble("borderOpacity", 0.35).toFloat().coerceIn(0.1f, 1f),
            buttonScale = o.optDouble("buttonScale", 1.0).toFloat().coerceIn(0.85f, 1.25f)
        )
    }.getOrNull()

    private fun encodeOrientation(o: OrientationLayout): JSONObject = JSONObject().apply {
        for (z in PlayerZone.entries) {
            put(z.name, JSONArray(o.buttonsIn(z).map { it.name }))
        }
    }

    private fun decodeOrientation(obj: JSONObject): OrientationLayout {
        val map = LinkedHashMap<PlayerZone, List<PlayerActionId>>()
        for (z in PlayerZone.entries) {
            val arr = obj.optJSONArray(z.name)
            val list = ArrayList<PlayerActionId>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val name = arr.optString(i)
                    PlayerActionId.entries.firstOrNull { it.name == name }?.let(list::add)
                }
            }
            map[z] = list
        }
        return OrientationLayout(map)
    }
}
