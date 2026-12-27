package com.localreel.app.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.ScreenLockRotation
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.model.AspectMode
import com.localreel.app.core.ui.ReelColors
import java.util.Locale

private val QuickChipTextStyle = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))

internal data class PlayerHudRenderState(
    val playbackSpeed: Float,
    val isMuted: Boolean,
    val loopEnabled: Boolean,
    val aspectMode: AspectMode,
    val backgroundPlay: Boolean,
    val mirrored: Boolean,
    val nightMode: Boolean,
    val skipSilence: Boolean,
    val preferSw: Boolean,
    val orientationLocked: Boolean,
    val fromVault: Boolean,
    val abLabel: String?,
    val sleepMinutesLeft: Int?,
    val chapterCount: Int,
    val showStatsHud: Boolean,
    val showFrameTools: Boolean
)

internal fun actionPreviewIcon(id: PlayerActionId): ImageVector = when (id) {
    PlayerActionId.DECODER -> Icons.Rounded.Memory
    PlayerActionId.CAST -> Icons.Rounded.Cast
    PlayerActionId.PIP -> Icons.Rounded.PictureInPictureAlt
    PlayerActionId.SORT -> Icons.AutoMirrored.Rounded.Sort
    PlayerActionId.MORE -> Icons.Rounded.MoreVert
    PlayerActionId.BG_PLAY -> Icons.Rounded.Headphones
    PlayerActionId.SPEED -> Icons.Rounded.Speed
    PlayerActionId.LOOP -> Icons.Rounded.Repeat
    PlayerActionId.SKIP_SILENCE -> Icons.Rounded.GraphicEq
    PlayerActionId.EQ_DSP -> Icons.Rounded.Equalizer
    PlayerActionId.LYRICS -> Icons.Rounded.Subtitles
    PlayerActionId.STATS -> Icons.Rounded.Info
    PlayerActionId.FRAME_TOOLS -> Icons.Rounded.Tune
    PlayerActionId.TRIM_GIF -> Icons.Rounded.ContentCut
    PlayerActionId.SNAPSHOT -> Icons.Rounded.CameraAlt
    PlayerActionId.CHAPTERS -> Icons.AutoMirrored.Rounded.List
    PlayerActionId.BOOKMARK -> Icons.Rounded.Bookmark
    PlayerActionId.AB_REPEAT -> Icons.Rounded.Repeat
    PlayerActionId.SLEEP_TIMER -> Icons.Rounded.Bedtime
    PlayerActionId.MIRROR -> Icons.Rounded.Flip
    PlayerActionId.NIGHT_MODE -> Icons.Rounded.Bedtime
    PlayerActionId.MUTE -> Icons.AutoMirrored.Rounded.VolumeUp
    PlayerActionId.ROTATION_LOCK -> Icons.Rounded.ScreenLockRotation
    PlayerActionId.HIDE_UI -> Icons.Rounded.VisibilityOff
    PlayerActionId.LOCK_TOUCH -> Icons.Rounded.Lock
    PlayerActionId.ROTATE -> Icons.Rounded.ScreenRotation
    PlayerActionId.ASPECT_RATIO -> Icons.Rounded.AspectRatio
    PlayerActionId.RENAME -> Icons.Rounded.Edit
    PlayerActionId.DELETE -> Icons.Rounded.Delete
}

internal fun Modifier.applyControlStyle(style: PlayerControlStyle, active: Boolean = false): Modifier {
    val shape = RoundedCornerShape(style.cornerRadiusDp.dp)
    var m = this.clip(shape)
    if (style.showBackground) {
        val bg = if (active) ReelColors.Accent.copy(alpha = (style.backgroundOpacity * 0.45f).coerceIn(0.12f, 0.55f))
        else Color.Black.copy(alpha = style.backgroundOpacity.coerceIn(0.1f, 0.9f))
        m = m.background(bg, shape)
    }
    if (style.showBorder) {
        val borderColor = if (active) ReelColors.Accent.copy(alpha = (style.borderOpacity + 0.25f).coerceAtMost(1f))
        else Color.White.copy(alpha = style.borderOpacity.coerceIn(0.1f, 0.9f))
        m = m.border(1.dp, borderColor, shape)
    }
    return m
}

@Composable
internal fun RenderPlayerAction(
    id: PlayerActionId,
    compact: Boolean,
    state: PlayerHudRenderState,
    style: PlayerControlStyle,
    menuOpen: Boolean,
    onOpenMenu: () -> Unit,
    onDismissMenu: () -> Unit,
    castButton: @Composable () -> Unit,
    moreMenuContent: @Composable () -> Unit,
    onInvoke: (PlayerActionId) -> Unit
) {
    if (id.hideInVault && state.fromVault) return
    if (id == PlayerActionId.CHAPTERS && state.chapterCount <= 0) return

    val scale = style.buttonScale.coerceIn(0.85f, 1.25f)

    if (id == PlayerActionId.CAST) {
        if (compact) {
            Box(modifier = Modifier.size((38f * scale).dp).applyControlStyle(style), contentAlignment = Alignment.Center) { castButton() }
        } else {
            Column(
                modifier = Modifier.applyControlStyle(style).padding(horizontal = 6.dp, vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(modifier = Modifier.size((24f * scale).dp), contentAlignment = Alignment.Center) { castButton() }
                Text("Cast", color = Color.White.copy(alpha = 0.85f), fontSize = (10f * scale).sp, style = QuickChipTextStyle, maxLines = 1, softWrap = false)
            }
        }
        return
    }

    if (id == PlayerActionId.MORE) {
        Box {
            if (compact) {
                Box(
                    modifier = Modifier.size((38f * scale).dp).applyControlStyle(style).clickable(onClick = onOpenMenu),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.MoreVert, "More", tint = Color.White, modifier = Modifier.size((21f * scale).dp)) }
            } else {
                StyledQuickChip(Icons.Rounded.MoreVert, "More", false, Color.White, style, onOpenMenu)
            }
            if (menuOpen) {
                DropdownMenu(expanded = true, onDismissRequest = onDismissMenu, containerColor = ReelColors.SurfaceElevated) {
                    moreMenuContent()
                }
            }
        }
        return
    }

    if (id == PlayerActionId.DECODER) {
        val label = if (state.preferSw) "SW" else "HW+"
        val tint = if (state.preferSw) ReelColors.AccentAmber else Color.White
        if (compact) {
            Box(
                modifier = Modifier.applyControlStyle(style, state.preferSw).clickable { onInvoke(id) }.padding(horizontal = 8.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) { Text(label, color = tint, fontSize = (11f * scale).sp, fontWeight = FontWeight.Bold) }
        } else {
            StyledQuickChip(Icons.Rounded.Memory, label, state.preferSw, tint, style) { onInvoke(id) }
        }
        return
    }

    val (icon, label, active, tintOverride) = resolveVisuals(id, state)
    val tint = tintOverride ?: if (active) ReelColors.Accent else Color.White

    if (compact) {
        Box(
            modifier = Modifier.size((38f * scale).dp).applyControlStyle(style, active).clickable { onInvoke(id) },
            contentAlignment = Alignment.Center
        ) { Icon(icon, label, tint = tint, modifier = Modifier.size((20f * scale).dp)) }
    } else {
        StyledQuickChip(icon, label, active, tint, style) { onInvoke(id) }
    }
}

private data class ActionVisuals(val icon: ImageVector, val label: String, val active: Boolean, val tintOverride: Color? = null)

private fun resolveVisuals(id: PlayerActionId, s: PlayerHudRenderState): ActionVisuals = when (id) {
    PlayerActionId.BG_PLAY -> ActionVisuals(Icons.Rounded.Headphones, "BG Play", s.backgroundPlay)
    PlayerActionId.SPEED -> ActionVisuals(Icons.Rounded.Speed, String.format(Locale.US, "%.2gx", s.playbackSpeed), s.playbackSpeed != 1f)
    PlayerActionId.LOOP -> ActionVisuals(if (s.loopEnabled) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, if (s.loopEnabled) "Loop" else "Next", s.loopEnabled)
    PlayerActionId.SKIP_SILENCE -> ActionVisuals(Icons.Rounded.GraphicEq, "Skip Sil.", s.skipSilence)
    PlayerActionId.EQ_DSP -> ActionVisuals(Icons.Rounded.Equalizer, "EQ/DSP", false)
    PlayerActionId.LYRICS -> ActionVisuals(Icons.Rounded.Subtitles, "Lyrics", false)
    PlayerActionId.STATS -> ActionVisuals(Icons.Rounded.Info, "Stats", s.showStatsHud)
    PlayerActionId.FRAME_TOOLS -> ActionVisuals(Icons.Rounded.Tune, "Frame", s.showFrameTools)
    PlayerActionId.TRIM_GIF -> ActionVisuals(Icons.Rounded.ContentCut, "Trim/GIF", false)
    PlayerActionId.SNAPSHOT -> ActionVisuals(Icons.Rounded.CameraAlt, "Snap", false)
    PlayerActionId.CHAPTERS -> ActionVisuals(Icons.AutoMirrored.Rounded.List, "Ch (${s.chapterCount})", false)
    PlayerActionId.BOOKMARK -> ActionVisuals(Icons.Rounded.Bookmark, "Bookmark", false)
    PlayerActionId.AB_REPEAT -> ActionVisuals(Icons.Rounded.Repeat, s.abLabel ?: "A-B", s.abLabel != null)
    PlayerActionId.SLEEP_TIMER -> ActionVisuals(Icons.Rounded.Bedtime, s.sleepMinutesLeft?.let { "${it}m" } ?: "Sleep", s.sleepMinutesLeft != null)
    PlayerActionId.MIRROR -> ActionVisuals(Icons.Rounded.Flip, "Mirror", s.mirrored)
    PlayerActionId.NIGHT_MODE -> ActionVisuals(Icons.Rounded.Bedtime, "Night", s.nightMode)
    PlayerActionId.MUTE -> ActionVisuals(if (s.isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, if (s.isMuted) "Muted" else "Mute", s.isMuted)
    PlayerActionId.ROTATION_LOCK -> ActionVisuals(Icons.Rounded.ScreenLockRotation, "Rot Lock", s.orientationLocked)
    PlayerActionId.HIDE_UI -> ActionVisuals(Icons.Rounded.VisibilityOff, "Hide UI", false)
    PlayerActionId.LOCK_TOUCH -> ActionVisuals(Icons.Rounded.Lock, "Lock", false)
    PlayerActionId.ROTATE -> ActionVisuals(Icons.Rounded.ScreenRotation, "Rotate", false)
    PlayerActionId.ASPECT_RATIO -> ActionVisuals(Icons.Rounded.AspectRatio, s.aspectMode.label, s.aspectMode != AspectMode.FIT)
    PlayerActionId.RENAME -> ActionVisuals(Icons.Rounded.Edit, "Rename", false)
    PlayerActionId.DELETE -> ActionVisuals(Icons.Rounded.Delete, "Trash", false, ReelColors.Danger)
    PlayerActionId.PIP -> ActionVisuals(Icons.Rounded.PictureInPictureAlt, "PiP", false)
    PlayerActionId.SORT -> ActionVisuals(Icons.AutoMirrored.Rounded.Sort, "Sort", false)
    else -> ActionVisuals(actionPreviewIcon(id), id.shortLabel, false)
}

@Composable
private fun StyledQuickChip(icon: ImageVector, label: String, active: Boolean, tint: Color, style: PlayerControlStyle, onClick: () -> Unit) {
    val scale = style.buttonScale.coerceIn(0.85f, 1.25f)
    Column(
        modifier = Modifier
            .applyControlStyle(style, active)
            .clickable(onClick = onClick)
            .padding(horizontal = (8f * scale).dp, vertical = (4f * scale).dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(icon, label, tint = if (active) tint else tint.copy(alpha = 0.9f), modifier = Modifier.size((18f * scale).dp))
        Text(
            text = label,
            color = if (active) tint else Color.White.copy(alpha = 0.85f),
            fontSize = (10f * scale).sp,
            lineHeight = (14f * scale).sp,
            style = QuickChipTextStyle,
            maxLines = 1,
            softWrap = false,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
        )
    }
}
