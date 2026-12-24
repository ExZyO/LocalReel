package com.localreel.app.feature.player

import android.graphics.Matrix
import android.view.TextureView
import android.view.ViewGroup
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.exoplayer.ExoPlayer
import com.localreel.app.core.model.AspectMode
import com.localreel.app.core.util.Formatters
import com.localreel.app.feature.browser.VideoThumbImage
import com.localreel.app.feature.browser.WaveformPlaceholder

@Composable
fun TextureVideoSurface(
    player: ExoPlayer?,
    posterPath: String,
    posterCacheKey: String,
    aspectMode: AspectMode,
    mirrored: Boolean,
    onSubtitleCue: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val latestAspect by rememberUpdatedState(aspectMode)
    val latestMirror by rememberUpdatedState(mirrored)
    val latestCueCallback by rememberUpdatedState(onSubtitleCue)
    val isAudioOnly = remember(posterPath) { Formatters.isAudioOnly(posterPath) }

    var textureViewRef by remember { mutableStateOf<TextureView?>(null) }
    var videoWidth by remember(player) { mutableIntStateOf(player?.videoSize?.width ?: 0) }
    var videoHeight by remember(player) { mutableIntStateOf(player?.videoSize?.height ?: 0) }
    var firstFrameRendered by remember(posterPath, player) {
        mutableStateOf(player != null && player.isPlaying && player.currentPosition > 100L && !isAudioOnly)
    }

    val posterAlpha by animateFloatAsState(
        targetValue = if (firstFrameRendered && !isAudioOnly) 0f else 1f,
        animationSpec = tween(durationMillis = 110),
        label = "posterFade"
    )

    DisposableEffect(player, textureViewRef) {
        val tv = textureViewRef
        if (player == null || tv == null || isAudioOnly) return@DisposableEffect onDispose {}

        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                videoWidth = videoSize.width
                videoHeight = videoSize.height
                applyVideoMatrix(tv, videoSize.width, videoSize.height, latestAspect, latestMirror)
            }

            override fun onRenderedFirstFrame() { firstFrameRendered = true }

            override fun onCues(cueGroup: CueGroup) {
                val text = cueGroup.cues
                    .mapNotNull { it.text?.toString()?.trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString("\n")
                latestCueCallback(text)
            }
        }
        player.addListener(listener)
        player.setVideoTextureView(tv)
        applyVideoMatrix(tv, player.videoSize.width, player.videoSize.height, latestAspect, latestMirror)

        onDispose {
            player.removeListener(listener)
            player.clearVideoTextureView(tv)
        }
    }

    Box(modifier = modifier) {
        if (!isAudioOnly) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    TextureView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        isOpaque = false
                        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                            applyVideoMatrix(this, videoWidth, videoHeight, latestAspect, latestMirror)
                        }
                        textureViewRef = this
                    }
                },
                update = { tv ->
                    textureViewRef = tv
                    applyVideoMatrix(tv, videoWidth, videoHeight, latestAspect, latestMirror)
                }
            )
        }

        if (posterAlpha > 0.01f) {
            if (isAudioOnly) {
                WaveformPlaceholder(Modifier.fillMaxSize())
            } else {
                VideoThumbImage(
                    path = posterPath,
                    cacheKey = posterCacheKey,
                    contentScale = if (aspectMode == AspectMode.FILL) ContentScale.Crop else ContentScale.Fit,
                    sizePx = 720,
                    enableCrossfade = false,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        alpha = posterAlpha
                        scaleX = if (mirrored) -1f else 1f
                    }
                )
            }
        }
    }
}

private fun applyVideoMatrix(
    textureView: TextureView,
    videoWidth: Int,
    videoHeight: Int,
    aspectMode: AspectMode,
    mirrored: Boolean
) {
    val viewW = textureView.width.toFloat()
    val viewH = textureView.height.toFloat()
    if (viewW <= 0f || viewH <= 0f || videoWidth <= 0 || videoHeight <= 0) return

    val videoAspect = videoWidth.toFloat() / videoHeight.toFloat()
    val viewAspect = viewW / viewH
    val scaleX: Float
    val scaleY: Float
    when (aspectMode) {
        AspectMode.STRETCH -> { scaleX = 1f; scaleY = 1f }
        AspectMode.FILL -> {
            if (videoAspect > viewAspect) { scaleX = videoAspect / viewAspect; scaleY = 1f }
            else { scaleX = 1f; scaleY = viewAspect / videoAspect }
        }
        AspectMode.FIT -> {
            if (videoAspect > viewAspect) { scaleX = 1f; scaleY = viewAspect / videoAspect }
            else { scaleX = videoAspect / viewAspect; scaleY = 1f }
        }
    }
    val finalX = if (mirrored) -scaleX else scaleX
    textureView.setTransform(Matrix().apply { setScale(finalX, scaleY, viewW / 2f, viewH / 2f) })
}
