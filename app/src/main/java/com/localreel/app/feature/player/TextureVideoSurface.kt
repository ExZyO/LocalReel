package com.localreel.app.feature.player

import android.graphics.Matrix
import android.view.TextureView
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer

@Composable
fun TextureVideoSurface(
    player: ExoPlayer?,
    fillScreen: Boolean,
    modifier: Modifier = Modifier
) {
    val latestFill by rememberUpdatedState(fillScreen)
    var textureViewRef by remember { mutableStateOf<TextureView?>(null) }
    var videoWidth by remember(player) { mutableIntStateOf(player?.videoSize?.width ?: 0) }
    var videoHeight by remember(player) { mutableIntStateOf(player?.videoSize?.height ?: 0) }

    DisposableEffect(player, textureViewRef) {
        val tv = textureViewRef
        if (player == null || tv == null) {
            return@DisposableEffect onDispose {}
        }

        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                videoWidth = videoSize.width
                videoHeight = videoSize.height
                applyAspectMatrix(tv, videoSize.width, videoSize.height, latestFill)
            }
        }
        player.addListener(listener)
        player.setVideoTextureView(tv)
        applyAspectMatrix(tv, player.videoSize.width, player.videoSize.height, latestFill)

        onDispose {
            player.removeListener(listener)
            player.clearVideoTextureView(tv)
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                isOpaque = false
                addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    applyAspectMatrix(this, videoWidth, videoHeight, latestFill)
                }
                textureViewRef = this
            }
        },
        update = { tv ->
            textureViewRef = tv
            applyAspectMatrix(tv, videoWidth, videoHeight, latestFill)
        }
    )
}

private fun applyAspectMatrix(
    textureView: TextureView,
    videoWidth: Int,
    videoHeight: Int,
    fillScreen: Boolean
) {
    val viewW = textureView.width.toFloat()
    val viewH = textureView.height.toFloat()
    if (viewW <= 0f || viewH <= 0f || videoWidth <= 0 || videoHeight <= 0) return

    val videoAspect = videoWidth.toFloat() / videoHeight.toFloat()
    val viewAspect = viewW / viewH

    val scaleX: Float
    val scaleY: Float

    if (fillScreen) {
        if (videoAspect > viewAspect) {
            scaleX = videoAspect / viewAspect
            scaleY = 1f
        } else {
            scaleX = 1f
            scaleY = viewAspect / videoAspect
        }
    } else {
        if (videoAspect > viewAspect) {
            scaleX = 1f
            scaleY = viewAspect / videoAspect
        } else {
            scaleX = videoAspect / viewAspect
            scaleY = 1f
        }
    }

    val matrix = Matrix().apply {
        setScale(scaleX, scaleY, viewW / 2f, viewH / 2f)
    }
    textureView.setTransform(matrix)
}
