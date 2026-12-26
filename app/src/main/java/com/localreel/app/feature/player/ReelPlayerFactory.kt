package com.localreel.app.feature.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import com.localreel.app.feature.media.ResolvedYouTubeStream
import com.localreel.app.feature.network.NetworkServerStore
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import io.github.peerless2012.ass.media.AssHandler
import java.io.File

@OptIn(UnstableApi::class)
internal data class CreatedPoolPlayer(
    val player: ExoPlayer,
    val processor: ReelAudioProcessor,
    val assHandler: AssHandler?
)

@OptIn(UnstableApi::class)
internal object ReelPlayerFactory {

    fun createPlayer(
        appContext: Context,
        dataSourceFactory: DataSource.Factory,
        preferSoftware: Boolean,
        libassEnabled: Boolean
    ): CreatedPoolPlayer {
        val dspProcessor = ReelAudioProcessor()
        val extMode = if (preferSoftware) {
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
        } else {
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
        }

        val renderersFactory: DefaultRenderersFactory = runCatching {
            object : NextRenderersFactory(appContext) {
                override fun buildAudioSink(
                    context: Context,
                    enableFloatOutput: Boolean,
                    enableAudioOutputPlaybackParams: Boolean
                ): AudioSink = buildReelAudioSink(context, dspProcessor)
            }.setExtensionRendererMode(extMode).setEnableDecoderFallback(true).setEnableAudioFloatOutput(false)
        }.getOrElse {
            buildFallbackRenderersFactory(appContext, dspProcessor)
        }

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(1_500, 8_000, 250, 500)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val wiring = AssSubtitleEngine.createWiring(dataSourceFactory, renderersFactory, libassEnabled)
        var attachedHandler: AssHandler? = null
        val player = runCatching {
            ExoPlayer.Builder(appContext, wiring.renderersFactory)
                .setMediaSourceFactory(wiring.mediaSourceFactory)
                .setLoadControl(loadControl)
                .setAudioAttributes(audioAttrs, true)
                .setHandleAudioBecomingNoisy(true)
                .setWakeMode(C.WAKE_MODE_LOCAL)
                .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)
                .experimentalSetDynamicSchedulingEnabled(true)
                .build()
                .also { p ->
                    wiring.handler?.let { h ->
                        AssSubtitleEngine.attachToPlayer(h, p)
                        attachedHandler = h
                    }
                }
        }.getOrElse {
            val fbWiring = AssSubtitleEngine.createWiring(
                dataSourceFactory,
                buildFallbackRenderersFactory(appContext, dspProcessor),
                libassEnabled
            )
            ExoPlayer.Builder(appContext, fbWiring.renderersFactory)
                .setMediaSourceFactory(fbWiring.mediaSourceFactory)
                .setLoadControl(loadControl)
                .setAudioAttributes(audioAttrs, true)
                .setHandleAudioBecomingNoisy(true)
                .setWakeMode(C.WAKE_MODE_LOCAL)
                .build()
                .also { p ->
                    fbWiring.handler?.let { h ->
                        AssSubtitleEngine.attachToPlayer(h, p)
                        attachedHandler = h
                    }
                }
        }
        return CreatedPoolPlayer(player, dspProcessor, attachedHandler)
    }

    fun buildYouTubeMediaSource(stream: ResolvedYouTubeStream): MediaSource? {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(stream.userAgent)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(12_000)
            .setReadTimeoutMs(15_000)
        val ytFactory = DefaultMediaSourceFactory(httpFactory)
        val vidUrl = stream.videoUrl
        val audUrl = stream.audioUrl
        val hlsUrl = stream.hlsManifestUrl

        return when {
            vidUrl != null && audUrl != null -> MergingMediaSource(
                ytFactory.createMediaSource(MediaItem.fromUri(Uri.parse(vidUrl))),
                ytFactory.createMediaSource(MediaItem.fromUri(Uri.parse(audUrl)))
            )
            hlsUrl != null && vidUrl == null && audUrl == null ->
                HlsMediaSource.Factory(httpFactory).createMediaSource(MediaItem.fromUri(Uri.parse(hlsUrl)))
            else -> {
                val single = vidUrl ?: audUrl ?: return null
                ytFactory.createMediaSource(MediaItem.fromUri(Uri.parse(single)))
            }
        }
    }

    fun toMediaItem(path: String): MediaItem = MediaItem.fromUri(
        if (path.startsWith("content://") || path.startsWith("http://") || path.startsWith("https://") || NetworkServerStore.isNetworkPath(path)) {
            Uri.parse(path)
        } else {
            Uri.fromFile(File(path))
        }
    )

    fun buildExternalSubtitleItem(effectivePath: String, subUri: Uri, label: String): MediaItem {
        val mime = when {
            label.endsWith(".vtt", true) -> androidx.media3.common.MimeTypes.TEXT_VTT
            label.endsWith(".ass", true) || label.endsWith(".ssa", true) -> androidx.media3.common.MimeTypes.TEXT_SSA
            else -> androidx.media3.common.MimeTypes.APPLICATION_SUBRIP
        }
        val subCfg = MediaItem.SubtitleConfiguration.Builder(subUri)
            .setMimeType(mime)
            .setLabel(label)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
        val uri = if (effectivePath.startsWith("content://") || effectivePath.startsWith("http://") || effectivePath.startsWith("https://") || NetworkServerStore.isNetworkPath(effectivePath)) {
            Uri.parse(effectivePath)
        } else {
            Uri.fromFile(File(effectivePath))
        }
        return MediaItem.Builder().setUri(uri).setSubtitleConfigurations(listOf(subCfg)).build()
    }

    fun isOomError(error: Throwable): Boolean {
        var cur: Throwable? = error
        repeat(8) {
            if (cur is OutOfMemoryError) return true
            cur = cur?.cause ?: return false
        }
        return false
    }

    fun isMp4FamilyExtension(path: String): Boolean =
        path.substringAfterLast('.', "").lowercase() in setOf("mp4", "m4v", "mov", "3gp", "3gpp")

    private fun buildFallbackRenderersFactory(appContext: Context, dspProcessor: ReelAudioProcessor): DefaultRenderersFactory =
        object : DefaultRenderersFactory(appContext) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioOutputPlaybackParams: Boolean
            ): AudioSink = buildReelAudioSink(context, dspProcessor)
        }.setEnableDecoderFallback(true)

    private fun buildReelAudioSink(context: Context, dspProcessor: ReelAudioProcessor): AudioSink =
        DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(false)
            .setEnableAudioOutputPlaybackParameters(false)
            .setAudioProcessors(arrayOf(dspProcessor))
            .build()
}
