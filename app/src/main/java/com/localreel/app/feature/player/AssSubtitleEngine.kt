package com.localreel.app.feature.player

import android.content.Context
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.roundToInt
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import com.localreel.app.core.model.AspectMode
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.factory.AssRenderersFactory
import io.github.peerless2012.ass.media.kt.withAssMkvSupport
import io.github.peerless2012.ass.media.parser.AssSubtitleParserFactory
import io.github.peerless2012.ass.media.type.AssRenderType
import io.github.peerless2012.ass.media.widget.AssSubtitleView

@OptIn(UnstableApi::class)
internal data class AssPlayerWiring(
    val handler: AssHandler?,
    val renderersFactory: RenderersFactory,
    val mediaSourceFactory: MediaSource.Factory
)

internal data class OverlayFrameSize(val widthDp: Float, val heightDp: Float)

@OptIn(UnstableApi::class)
internal object AssSubtitleEngine {

    /**
     * Wraps LocalReel's existing RenderersFactory (NextRenderersFactory + ReelAudioProcessor)
     * and VaultAwareDataSourceFactory with libass support when [enabled] is true.
     */
    fun createWiring(
        dataSourceFactory: DataSource.Factory,
        baseRenderersFactory: RenderersFactory,
        enabled: Boolean
    ): AssPlayerWiring {
        if (!enabled) {
            return AssPlayerWiring(
                handler = null,
                renderersFactory = baseRenderersFactory,
                mediaSourceFactory = createMediaSourceFactory(dataSourceFactory, null)
            )
        }
        val assHandler = AssHandler(AssRenderType.OVERLAY_CANVAS)
        val renderersFactory = AssRenderersFactory(assHandler, baseRenderersFactory)
        return AssPlayerWiring(
            handler = assHandler,
            renderersFactory = renderersFactory,
            mediaSourceFactory = createMediaSourceFactory(dataSourceFactory, assHandler)
        )
    }

    /**
     * Per-source factory for retries that need custom extractor flags (e.g.
     * Mp4Extractor.FLAG_WORKAROUND_IGNORE_EDIT_LISTS for a corrupt edts box),
     * preserving the player's libass wiring instead of dropping to a plain
     * DefaultMediaSourceFactory.
     */
    fun createMediaSourceFactory(
        dataSourceFactory: DataSource.Factory,
        handler: AssHandler?,
        mp4ExtractorFlags: Int = 0
    ): MediaSource.Factory {
        val extractorsFactory = DefaultExtractorsFactory().setMp4ExtractorFlags(mp4ExtractorFlags)
        if (handler == null) return DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
        val parserFactory = AssSubtitleParserFactory(handler)
        return DefaultMediaSourceFactory(
            dataSourceFactory,
            extractorsFactory.withAssMkvSupport(parserFactory, handler)
        ).setSubtitleParserFactory(parserFactory)
    }

    fun attachToPlayer(handler: AssHandler?, player: ExoPlayer) {
        if (handler != null) {
            runCatching { handler.init(player) }
        }
    }

    fun isAssSubtitleMime(mimeType: String?): Boolean {
        val m = mimeType?.lowercase().orEmpty()
        return m == MimeTypes.TEXT_SSA || m == "text/x-ass" || m == "application/x-substation-alpha"
    }

    fun isAssFileName(label: String?): Boolean {
        val lower = label?.lowercase().orEmpty()
        return lower.endsWith(".ass") || lower.endsWith(".ssa")
    }

    /**
     * Computes exact subtitle overlay bounds inside [containerW] x [containerH] so positioned
     * ASS tags (\pos, \move, signs) line up with the letterboxed video frame in FIT mode.
     */
    fun computeOverlayBounds(
        containerW: Float,
        containerH: Float,
        videoW: Int,
        videoH: Int,
        fitInsideContainer: Boolean
    ): OverlayFrameSize {
        if (containerW <= 0f || containerH <= 0f) return OverlayFrameSize(0f, 0f)
        if (!fitInsideContainer || videoW <= 0 || videoH <= 0) {
            return OverlayFrameSize(containerW, containerH)
        }
        val videoAspect = videoW.toFloat() / videoH.toFloat()
        val containerAspect = containerW / containerH
        return if (videoAspect > containerAspect) {
            OverlayFrameSize(containerW, (containerW / videoAspect).coerceAtMost(containerH))
        } else {
            OverlayFrameSize((containerH * videoAspect).coerceAtMost(containerW), containerH)
        }
    }
}

/**
 * Hardware-accelerated Canvas overlay rendering styled ASS/SSA subtitles via libass.
 * Mounted as a sibling above TextureVideoSurface (outside any mirror flip transform).
 */
@OptIn(UnstableApi::class)
@Composable
fun AssSubtitleOverlay(
    assHandler: AssHandler?,
    aspectMode: AspectMode,
    videoWidth: Int,
    videoHeight: Int,
    modifier: Modifier = Modifier
) {
    if (assHandler == null) return

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier.layout { measurable, constraints ->
                val maxW = constraints.maxWidth.coerceAtLeast(1)
                val maxH = constraints.maxHeight.coerceAtLeast(1)
                val bounds = AssSubtitleEngine.computeOverlayBounds(
                    containerW = maxW.toFloat(),
                    containerH = maxH.toFloat(),
                    videoW = videoWidth,
                    videoH = videoHeight,
                    fitInsideContainer = aspectMode == AspectMode.FIT
                )
                val targetW = bounds.widthDp.roundToInt().coerceIn(1, maxW)
                val targetH = bounds.heightDp.roundToInt().coerceIn(1, maxH)
                val placeable = measurable.measure(Constraints.fixed(targetW, targetH))
                layout(maxW, maxH) {
                    placeable.place((maxW - targetW) / 2, (maxH - targetH) / 2)
                }
            }
        ) {
            key(assHandler) {
                AndroidView(
                    factory = { ctx: Context ->
                        AssSubtitleView(ctx, assHandler).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}
