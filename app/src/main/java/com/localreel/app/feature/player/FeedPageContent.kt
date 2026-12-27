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
    behavior: PlayerBehaviorConfig,
    isPagerScrolling: () -> Boolean,
    onSingleTapToggleUi: () -> Unit,
    onDoubleTapCenterPlayPause: () -> Unit,
    onDoubleTapSeek: (Int) -> Unit,
    onExitDragProgress: (Float) -> Unit,
    onExitDragEnd: (Boolean) -> Unit,
    onHorizontalScrubStart: () -> Unit,
    onHorizontalScrubDelta: (Float, Float, Float) -> Unit,
    onHorizontalScrubEnd: (Boolean) -> Unit,
    onHoldSpeedStart: (Float) -> Unit,
    onHoldSpeedChange: (Float) -> Unit,
    onHoldSpeedEnd: () -> Unit,
    onEdgeStart: (EdgeAdjustKind) -> Unit,
    onEdgeDelta: (EdgeAdjustKind, Float) -> Unit,
    onEdgeEnd: () -> Unit,
    onSubtitleCue: (String) -> Unit,
    onVideoDimensions: (Int, Int) -> Unit,
    assHandler: io.github.peerless2012.ass.media.AssHandler? = null,
    videoWidth: Int = 16,
    videoHeight: Int = 9,
    isActivePage: Boolean = true
) {
    var lastConsumedGestureMs by remember { mutableLongStateOf(0L) }
    val latestBehavior by rememberUpdatedState(behavior)
    val latestPagerScrolling by rememberUpdatedState(isPagerScrolling)
    val latestSingleTap by rememberUpdatedState(onSingleTapToggleUi)
    val latestCenterDoubleTap by rememberUpdatedState(onDoubleTapCenterPlayPause)
    val latestSeekDoubleTap by rememberUpdatedState(onDoubleTapSeek)
    val latestExitProg by rememberUpdatedState(onExitDragProgress)
    val latestExitEnd by rememberUpdatedState(onExitDragEnd)
    val latestHorizScrubStart by rememberUpdatedState(onHorizontalScrubStart)
    val latestHorizScrubDelta by rememberUpdatedState(onHorizontalScrubDelta)
    val latestHorizScrubEnd by rememberUpdatedState(onHorizontalScrubEnd)
    val latestHoldStart by rememberUpdatedState(onHoldSpeedStart)
    val latestHoldChange by rememberUpdatedState(onHoldSpeedChange)
    val latestHoldEnd by rememberUpdatedState(onHoldSpeedEnd)
    val latestEdgeStart by rememberUpdatedState(onEdgeStart)
    val latestEdgeDelta by rememberUpdatedState(onEdgeDelta)
    val latestEdgeEnd by rememberUpdatedState(onEdgeEnd)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(edgeGesturesEnabled, isTouchLocked, uiHidden, behavior.horizontalSwipeMode, behavior.holdSpeedDefault, behavior.holdSpeedStepDp) {
                detectFeedGestures(
                    edgeGesturesEnabled = edgeGesturesEnabled,
                    isTouchLocked = isTouchLocked,
                    uiHidden = uiHidden,
                    horizontalSwipeMode = latestBehavior.horizontalSwipeMode,
                    holdSpeedDefault = latestBehavior.holdSpeedDefault,
                    holdSpeedStepDp = latestBehavior.holdSpeedStepDp,
                    isPagerScrolling = { latestPagerScrolling() },
                    onExitDragProgress = { latestExitProg(it) },
                    onExitDragEnd = { latestExitEnd(it) },
                    onHorizontalScrubStart = { latestHorizScrubStart() },
                    onHorizontalScrubDelta = { dx, w, spd -> latestHorizScrubDelta(dx, w, spd) },
                    onHorizontalScrubEnd = { latestHorizScrubEnd(it) },
                    onHoldSpeedStart = { latestHoldStart(it) },
                    onHoldSpeedChange = { latestHoldChange(it) },
                    onHoldSpeedEnd = { latestHoldEnd() },
                    onEdgeAdjustStart = { latestEdgeStart(it) },
                    onEdgeAdjustDelta = { k, d -> latestEdgeDelta(k, d) },
                    onEdgeAdjustEnd = { latestEdgeEnd() },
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
                        val seekSec = latestBehavior.doubleTapSeekSec.coerceIn(5, 30)
                        when {
                            ratioX < 0.30f -> latestSeekDoubleTap(-seekSec)
                            ratioX > 0.70f -> latestSeekDoubleTap(seekSec)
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
            modifier = Modifier.fillMaxSize(),
            isActivePage = isActivePage
        )
        AssSubtitleOverlay(assHandler = assHandler, aspectMode = aspectMode, videoWidth = videoWidth, videoHeight = videoHeight)
    }
}
