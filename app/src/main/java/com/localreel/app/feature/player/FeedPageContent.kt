package com.localreel.app.feature.player

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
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
    onSingleTapToggleUi: () -> Unit,
    onDoubleTapCenterPlayPause: () -> Unit,
    onDoubleTapSeek: (Int) -> Unit,
    onPinchExitProgress: (Float) -> Unit,
    onPinchExitCommit: (Boolean) -> Unit,
    onHoldSpeedStart: (Float) -> Unit,
    onHoldSpeedChange: (Float) -> Unit,
    onHoldSpeedEnd: () -> Unit,
    onEdgeStart: (EdgeAdjustKind) -> Unit,
    onEdgeDelta: (EdgeAdjustKind, Float) -> Unit,
    onEdgeEnd: () -> Unit,
    onSubtitleCue: (String) -> Unit,
    onVideoDimensions: (Int, Int) -> Unit
) {
    var lastConsumedGestureMs by remember { mutableLongStateOf(0L) }
    val latestSingleTap by rememberUpdatedState(onSingleTapToggleUi)
    val latestCenterDoubleTap by rememberUpdatedState(onDoubleTapCenterPlayPause)
    val latestSeekDoubleTap by rememberUpdatedState(onDoubleTapSeek)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(edgeGesturesEnabled, isTouchLocked, uiHidden) {
                detectFeedGestures(
                    edgeGesturesEnabled = edgeGesturesEnabled,
                    isTouchLocked = isTouchLocked,
                    uiHidden = uiHidden,
                    onPinchExitProgress = onPinchExitProgress,
                    onPinchExitCommit = onPinchExitCommit,
                    onHoldSpeedStart = onHoldSpeedStart,
                    onHoldSpeedChange = onHoldSpeedChange,
                    onHoldSpeedEnd = onHoldSpeedEnd,
                    onEdgeAdjustStart = onEdgeStart,
                    onEdgeAdjustDelta = onEdgeDelta,
                    onEdgeAdjustEnd = onEdgeEnd,
                    onGestureConsumedEnd = { lastConsumedGestureMs = SystemClock.uptimeMillis() }
                )
            }
            .pointerInput(item.path, isTouchLocked) {
                detectTapGestures(
                    onTap = {
                        if (!isTouchLocked && SystemClock.uptimeMillis() - lastConsumedGestureMs > 140L) {
                            latestSingleTap()
                        }
                    },
                    onDoubleTap = { offset ->
                        if (isTouchLocked) return@detectTapGestures
                        val ratioX = offset.x / size.width.coerceAtLeast(1).toFloat()
                        when {
                            ratioX < 0.30f -> latestSeekDoubleTap(-10)
                            ratioX > 0.70f -> latestSeekDoubleTap(10)
                            else -> latestCenterDoubleTap()
                        }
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
