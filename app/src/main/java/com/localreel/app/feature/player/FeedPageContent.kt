package com.localreel.app.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.media3.exoplayer.ExoPlayer
import com.localreel.app.core.model.VideoItem

@Composable
fun FeedPageContent(
    item: VideoItem,
    player: ExoPlayer?,
    fillScreen: Boolean,
    edgeGesturesEnabled: Boolean,
    onTapTogglePlay: () -> Unit,
    onDoubleTapSeek: (Int) -> Unit,
    onSpeedBoostChange: (Boolean) -> Unit,
    onSetUiHidden: (Boolean) -> Unit,
    onToggleUiHidden: () -> Unit,
    onEdgeStart: (EdgeAdjustKind) -> Unit,
    onEdgeDelta: (EdgeAdjustKind, Float) -> Unit,
    onEdgeEnd: () -> Unit,
    onSubtitleCue: (String) -> Unit
) {
    var longPressHeld by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(edgeGesturesEnabled) {
                detectFeedGestures(
                    edgeGesturesEnabled = edgeGesturesEnabled,
                    onSetHidden = onSetUiHidden,
                    onToggleHidden = onToggleUiHidden,
                    onEdgeAdjustStart = onEdgeStart,
                    onEdgeAdjustDelta = onEdgeDelta,
                    onEdgeAdjustEnd = onEdgeEnd
                )
            }
            .pointerInput(item.path) {
                detectTapGestures(
                    onTap = { onTapTogglePlay() },
                    onDoubleTap = { offset ->
                        onDoubleTapSeek(if (offset.x < size.width / 2f) -10 else 10)
                    },
                    onLongPress = {
                        longPressHeld = true
                        onSpeedBoostChange(true)
                    },
                    onPress = {
                        tryAwaitRelease()
                        if (longPressHeld) {
                            longPressHeld = false
                            onSpeedBoostChange(false)
                        }
                    }
                )
            }
    ) {
        TextureVideoSurface(
            player = player,
            posterPath = item.path,
            posterCacheKey = item.thumbKey,
            fillScreen = fillScreen,
            onSubtitleCue = onSubtitleCue,
            modifier = Modifier.fillMaxSize()
        )
    }
}
