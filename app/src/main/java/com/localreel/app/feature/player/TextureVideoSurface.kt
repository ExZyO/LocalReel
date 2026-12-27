package com.localreel.app.feature.player

import android.view.TextureView
import android.view.ViewGroup
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.roundToInt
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
    modifier: Modifier = Modifier,
    isActivePage: Boolean = true
) {
    val latestCueCallback by rememberUpdatedState(onSubtitleCue)
    val latestDimCallback by rememberUpdatedState(onVideoDimensions)
    val isAudioOnly = remember(posterPath) { Formatters.isAudioOnly(posterPath) || com.localreel.app.feature.media.YouTubeStreamEngine.isYouTubeAudioOnlyPath(posterPath) }

    var textureViewRef by remember { mutableStateOf<TextureView?>(null) }
    var videoWidth by remember { mutableIntStateOf(0) }
    var videoHeight by remember { mutableIntStateOf(0) }
    var pixelRatio by remember { mutableFloatStateOf(1f) }
    var firstFrameRendered by remember(posterPath) {
        mutableStateOf(
            player != null && !isAudioOnly &&
                (player.isPlaying || player.currentPosition > 0L || (player.videoSize.width > 0 && player.playbackState == Player.STATE_READY))
        )
    }
    var posterDelayElapsed by remember(posterPath) { mutableStateOf(false) }

    // Avoid flashing a low-res thumbnail when local video frames decode in < 140ms;
    // still show poster smoothly for audio-only tracks or slower network streams.
    LaunchedEffect(posterPath, firstFrameRendered, isAudioOnly) {
        if (isAudioOnly) { posterDelayElapsed = true; return@LaunchedEffect }
        if (firstFrameRendered) { posterDelayElapsed = false; return@LaunchedEffect }
        kotlinx.coroutines.delay(140L)
        if (!firstFrameRendered) posterDelayElapsed = true
    }

    LaunchedEffect(player) {
        val vs = player?.videoSize
        if (vs != null && vs.width > 0 && vs.height > 0) {
            videoWidth = vs.width
            videoHeight = vs.height
            pixelRatio = vs.pixelWidthHeightRatio.takeIf { it > 0f } ?: 1f
            latestDimCallback(vs.width, vs.height)
            if (!isAudioOnly && (player.isPlaying || player.currentPosition > 0L || player.playbackState == Player.STATE_READY)) {
                firstFrameRendered = true
            }
        } else if (player == null) {
            videoWidth = 0; videoHeight = 0; pixelRatio = 1f
        }
    }

    // Re-report cached video dimensions whenever a preloaded pager page becomes active.
    LaunchedEffect(isActivePage, videoWidth, videoHeight) {
        if (isActivePage && videoWidth > 0 && videoHeight > 0) {
            latestDimCallback(videoWidth, videoHeight)
        }
    }

    val posterAlphaState = animateFloatAsState(
        targetValue = if (isAudioOnly) 1f else if (!firstFrameRendered && posterDelayElapsed) 1f else 0f,
        animationSpec = tween(durationMillis = 60),
        label = "posterFade"
    )
    val showPoster by remember { derivedStateOf { isAudioOnly || (!firstFrameRendered && posterDelayElapsed) || posterAlphaState.value > 0.01f } }

    DisposableEffect(player, textureViewRef, isAudioOnly) {
        val tv = textureViewRef
        if (player == null) return@DisposableEffect onDispose {}
        if (!isAudioOnly && tv == null) return@DisposableEffect onDispose {}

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
        if (!isAudioOnly && tv != null) {
            tv.setTransform(null)
            player.setVideoTextureView(tv)
            val curSize = player.videoSize
            if (curSize.width > 0 && curSize.height > 0) {
                videoWidth = curSize.width
                videoHeight = curSize.height
                pixelRatio = curSize.pixelWidthHeightRatio.takeIf { it > 0f } ?: 1f
                latestDimCallback(curSize.width, curSize.height)
            }
        }

        onDispose {
            player.removeListener(listener)
            if (!isAudioOnly && tv != null) player.clearVideoTextureView(tv)
        }
    }

    Box(
        modifier = modifier.clipToBounds(),
        contentAlignment = Alignment.Center
    ) {
        if (!isAudioOnly) {
            AndroidView(
                modifier = Modifier
                    .layout { measurable, constraints ->
                        val maxW = constraints.maxWidth.coerceAtLeast(1)
                        val maxH = constraints.maxHeight.coerceAtLeast(1)
                        val hasSize = videoWidth > 0 && videoHeight > 0
                        val targetW: Int
                        val targetH: Int
                        if (!hasSize || aspectMode == AspectMode.STRETCH) {
                            targetW = maxW
                            targetH = maxH
                        } else {
                            val videoAspect = (videoWidth.toFloat() * pixelRatio) / videoHeight.toFloat()
                            val viewAspect = maxW.toFloat() / maxH.toFloat()
                            if (aspectMode == AspectMode.FILL) {
                                if (videoAspect > viewAspect) {
                                    targetW = (maxH * videoAspect).roundToInt().coerceAtLeast(1)
                                    targetH = maxH
                                } else {
                                    targetW = maxW
                                    targetH = (maxW / videoAspect).roundToInt().coerceAtLeast(1)
                                }
                            } else {
                                if (videoAspect > viewAspect) {
                                    targetW = maxW
                                    targetH = (maxW / videoAspect).roundToInt().coerceAtLeast(1)
                                } else {
                                    targetW = (maxH * videoAspect).roundToInt().coerceAtLeast(1)
                                    targetH = maxH
                                }
                            }
                        }
                        val placeable = measurable.measure(Constraints.fixed(targetW, targetH))
                        layout(maxW, maxH) {
                            placeable.place((maxW - targetW) / 2, (maxH - targetH) / 2)
                        }
                    }
                    .graphicsLayer { scaleX = if (mirrored) -1f else 1f },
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

        if (showPoster) {
            if (isAudioOnly) WaveformPlaceholder(Modifier.fillMaxSize())
            else VideoThumbImage(
                posterPath, posterCacheKey,
                contentScale = if (aspectMode == AspectMode.FILL) ContentScale.Crop else ContentScale.Fit,
                sizePx = 720, enableCrossfade = false,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    alpha = posterAlphaState.value
                    scaleX = if (mirrored) -1f else 1f
                }
            )
        }
    }
}
