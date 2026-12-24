package com.localreel.app.feature.player

import android.view.TextureView
import android.view.ViewGroup
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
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

/**
 * Rock-solid video surface using Compose BoxWithConstraints layout sizing instead of
 * fragile TextureView.setTransform matrices. Automatically adapts on the very first frame
 * of Portrait <-> Landscape rotation and Picture-in-Picture resizing with zero stretching.
 */
@Composable
fun TextureVideoSurface(
    player: ExoPlayer?,
    posterPath: String,
    posterCacheKey: String,
    aspectMode: AspectMode,
    mirrored: Boolean,
    onSubtitleCue: (String) -> Unit,
    onVideoDimensions: (Int, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val latestCueCallback by rememberUpdatedState(onSubtitleCue)
    val latestDimCallback by rememberUpdatedState(onVideoDimensions)
    val isAudioOnly = remember(posterPath) { Formatters.isAudioOnly(posterPath) || com.localreel.app.feature.media.YouTubeStreamEngine.isYouTubeAudioOnlyPath(posterPath) }

    var textureViewRef by remember { mutableStateOf<TextureView?>(null) }
    var videoWidth by remember { mutableIntStateOf(0) }
    var videoHeight by remember { mutableIntStateOf(0) }
    var pixelRatio by remember { mutableFloatStateOf(1f) }
    var firstFrameRendered by remember(player) {
        mutableStateOf(player != null && player.currentPosition > 80L && !isAudioOnly)
    }

    LaunchedEffect(player) {
        val vs = player?.videoSize
        if (vs != null && vs.width > 0 && vs.height > 0) {
            videoWidth = vs.width
            videoHeight = vs.height
            pixelRatio = vs.pixelWidthHeightRatio.takeIf { it > 0f } ?: 1f
            latestDimCallback(vs.width, vs.height)
            if (player.currentPosition > 80L && !isAudioOnly) firstFrameRendered = true
        } else {
            videoWidth = 0; videoHeight = 0; pixelRatio = 1f; firstFrameRendered = false
        }
    }

    val posterAlpha by animateFloatAsState(
        targetValue = if (firstFrameRendered && !isAudioOnly) 0f else 1f,
        animationSpec = tween(durationMillis = 100),
        label = "posterFade"
    )

    DisposableEffect(player, textureViewRef) {
        val tv = textureViewRef
        if (player == null || tv == null || isAudioOnly) return@DisposableEffect onDispose {}

        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    videoWidth = videoSize.width
                    videoHeight = videoSize.height
                    pixelRatio = videoSize.pixelWidthHeightRatio.takeIf { it > 0f } ?: 1f
                    latestDimCallback(videoSize.width, videoSize.height)
                }
            }
            override fun onRenderedFirstFrame() { firstFrameRendered = true }
            override fun onCues(cueGroup: CueGroup) {
                val text = cueGroup.cues.mapNotNull { it.text?.toString()?.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
                latestCueCallback(text)
            }
        }
        player.addListener(listener)
        tv.setTransform(null)
        player.setVideoTextureView(tv)
        val curSize = player.videoSize
        if (curSize.width > 0 && curSize.height > 0) {
            videoWidth = curSize.width
            videoHeight = curSize.height
            pixelRatio = curSize.pixelWidthHeightRatio.takeIf { it > 0f } ?: 1f
            latestDimCallback(curSize.width, curSize.height)
        }

        onDispose {
            player.removeListener(listener)
            player.clearVideoTextureView(tv)
        }
    }

    BoxWithConstraints(
        modifier = modifier.clipToBounds(),
        contentAlignment = Alignment.Center
    ) {
        val boxW = maxWidth
        val boxH = maxHeight
        val hasSize = videoWidth > 0 && videoHeight > 0 && boxW.value > 0f && boxH.value > 0f
        val videoAspect = if (hasSize) (videoWidth.toFloat() * pixelRatio) / videoHeight.toFloat() else 16f / 9f
        val viewAspect = if (boxH.value > 0f) boxW.value / boxH.value else 1f

        val surfaceModifier = when {
            !hasSize || aspectMode == AspectMode.STRETCH -> Modifier.fillMaxSize()
            aspectMode == AspectMode.FILL -> {
                if (videoAspect > viewAspect) Modifier.size(width = boxH * videoAspect, height = boxH)
                else Modifier.size(width = boxW, height = boxW / videoAspect)
            }
            else -> { // AspectMode.FIT
                if (videoAspect > viewAspect) Modifier.size(width = boxW, height = boxW / videoAspect)
                else Modifier.size(width = boxH * videoAspect, height = boxH)
            }
        }

        if (!isAudioOnly) {
            AndroidView(
                modifier = surfaceModifier.graphicsLayer { scaleX = if (mirrored) -1f else 1f },
                factory = { ctx ->
                    TextureView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        isOpaque = false
                        textureViewRef = this
                    }
                },
                update = { tv ->
                    textureViewRef = tv
                    FrameCaptureRegistry.register(posterPath, tv)
                },
                onRelease = { tv -> FrameCaptureRegistry.unregister(posterPath, tv) }
            )
        }

        if (posterAlpha > 0.01f) {
            if (isAudioOnly) WaveformPlaceholder(Modifier.fillMaxSize())
            else VideoThumbImage(
                posterPath, posterCacheKey,
                contentScale = if (aspectMode == AspectMode.FILL) ContentScale.Crop else ContentScale.Fit,
                sizePx = 720, enableCrossfade = false,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    alpha = posterAlpha
                    scaleX = if (mirrored) -1f else 1f
                }
            )
        }
    }
}
