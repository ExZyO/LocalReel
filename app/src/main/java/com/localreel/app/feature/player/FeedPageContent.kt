package com.localreel.app.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.media3.exoplayer.ExoPlayer
import com.localreel.app.core.model.AspectMode
import com.localreel.app.core.model.VideoItem

@Composable
fun FeedPageContent(
    item: VideoItem,
    player: ExoPlayer?,
    aspectMode: AspectMode,
    mirrored: Boolean,
    edgeGesturesEnabled: Boolean,
    isTouchLocked: Boolean,
    uiHidden: Boolean,
    onTapTogglePlay: () -> Unit,
    onDoubleTapSeek: (Int) -> Unit,
    onSetUiHidden: (Boolean) -> Unit,
    onHoldSpeedStart: (Float) -> Unit,
    onHoldSpeedChange: (Float) -> Unit,
    onHoldSpeedEnd: () -> Unit,
    onEdgeStart: (EdgeAdjustKind) -> Unit,
    onEdgeDelta: (EdgeAdjustKind, Float) -> Unit,
    onEdgeEnd: () -> Unit,
    onSubtitleCue: (String) -> Unit,
    onVideoDimensions: (Int, Int) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(edgeGesturesEnabled, isTouchLocked, uiHidden) {
                detectFeedGestures(
                    edgeGesturesEnabled = edgeGesturesEnabled,
                    isTouchLocked = isTouchLocked,
                    uiHidden = uiHidden,
                    onSetHidden = onSetUiHidden,
                    onHoldSpeedStart = onHoldSpeedStart,
                    onHoldSpeedChange = onHoldSpeedChange,
                    onHoldSpeedEnd = onHoldSpeedEnd,
                    onEdgeAdjustStart = onEdgeStart,
                    onEdgeAdjustDelta = onEdgeDelta,
                    onEdgeAdjustEnd = onEdgeEnd
                )
            }
            .pointerInput(item.path, isTouchLocked) {
                detectTapGestures(
                    onTap = { onTapTogglePlay() },
                    onDoubleTap = { offset ->
                        if (!isTouchLocked) onDoubleTapSeek(if (offset.x < size.width / 2f) -10 else 10)
                    }
                )
            }
    ) {
        TextureVideoSurface(
            player = player,
            posterPath = item.path,
            posterCacheKey = item.thumbKey,
            aspectMode = aspectMode,
            mirrored = mirrored,
            onSubtitleCue = onSubtitleCue,
            onVideoDimensions = onVideoDimensions,
            modifier = Modifier.fillMaxSize()
        )
    }
}
