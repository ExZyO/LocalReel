package com.localreel.app.feature.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.mutableStateMapOf
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import com.localreel.app.feature.media.YouTubeStreamEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.localreel.app.core.model.DspSettings
import com.localreel.app.core.model.MediaTechInfo
import com.localreel.app.core.model.TrackChoice
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import java.io.File

class ReelPlayerPool(private val context: Context) {

    private val boundPlayers = mutableStateMapOf<String, ExoPlayer>()
    private val idlePlayers = ArrayDeque<ExoPlayer>(MAX_PLAYERS)
    private val processors = HashMap<ExoPlayer, ReelAudioProcessor>(MAX_PLAYERS)
    private val poolScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val resolveJobs = HashMap<String, Job>(MAX_PLAYERS)
    private val mediaSourceFactory by lazy { DefaultMediaSourceFactory(VaultAwareDataSourceFactory(context.applicationContext)) }
    private var preferSoftware: Boolean = false
    private var released = false
    private var activeListenerPlayer: ExoPlayer? = null

    var onActivePlaybackEnded: (() -> Unit)? = null
    var onActiveStateEvent: (() -> Unit)? = null

    private val activePlayerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            onActiveStateEvent?.invoke()
            if (playbackState == Player.STATE_ENDED) onActivePlaybackEnded?.invoke()
        }
        override fun onIsPlayingChanged(isPlaying: Boolean) { onActiveStateEvent?.invoke() }
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { onActiveStateEvent?.invoke() }
        override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) { onActiveStateEvent?.invoke() }
        override fun onPositionDiscontinuity(oldPos: Player.PositionInfo, newPos: Player.PositionInfo, reason: Int) { onActiveStateEvent?.invoke() }
        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) { onActiveStateEvent?.invoke() }
    }

    fun syncWindow(
        windowPaths: Set<String>,
        activePath: String?,
        shouldPlayActive: Boolean,
        loopEnabled: Boolean,
        playbackSpeed: Float,
        isMuted: Boolean,
        dspSettings: DspSettings,
        preferSwDecoder: Boolean
    ) {
        if (released) return
        if (preferSwDecoder != preferSoftware) {
            preferSoftware = preferSwDecoder
            val savedPos = activePath?.let { boundPlayers[it]?.currentPosition } ?: 0L
            releaseAll()
            released = false
            if (activePath != null) {
                val rebuilt = acquireOrCreatePlayer()
                boundPlayers[activePath] = rebuilt
                preparePlayerForPath(rebuilt, activePath, savedPos)
            }
        }

        val repeatMode = if (loopEnabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        val staleKeys = boundPlayers.keys.filterNot { it in windowPaths }
        for (key in staleKeys) boundPlayers.remove(key)?.let { recycle(it) }

        for (path in windowPaths.take(MAX_PLAYERS)) {
            val player = boundPlayers[path] ?: acquireOrCreatePlayer().also { created ->
                boundPlayers[path] = created
                preparePlayerForPath(created, path, 0L)
            }

            player.repeatMode = repeatMode
            if (path == activePath) {
                attachActiveListener(player)
                player.volume = if (isMuted) 0f else 1f
                if (kotlin.math.abs(player.playbackParameters.speed - playbackSpeed) > 0.01f) player.setPlaybackSpeed(playbackSpeed)
                if (shouldPlayActive && player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
                player.playWhenReady = shouldPlayActive
                processors[player]?.updateSettings(if (isMuted) DspSettings() else dspSettings)
            } else {
                player.volume = 0f
                player.setPlaybackSpeed(1f)
                player.playWhenReady = false
                processors[player]?.updateSettings(DspSettings())
                if (player.currentPosition > 0L) player.seekTo(0L)
            }
        }
    }

    fun getBoundPlayer(path: String): ExoPlayer? = boundPlayers[path]

    fun isActiveSilent(path: String): Boolean {
        val player = boundPlayers[path] ?: return false
        return processors[player]?.isCurrentlySilent == true
    }

    fun setSpeedImmediate(path: String, speed: Float) {
        boundPlayers[path]?.setPlaybackSpeed(speed.coerceIn(0.25f, 4f))
    }

    @OptIn(UnstableApi::class)
    fun seekPrecision(path: String, targetMs: Long, exactFrame: Boolean) {
        val player = boundPlayers[path] ?: return
        player.setSeekParameters(if (exactFrame) SeekParameters.EXACT else SeekParameters.CLOSEST_SYNC)
        player.seekTo(targetMs.coerceIn(0L, player.duration.coerceAtLeast(0L)))
    }

    @OptIn(UnstableApi::class)
    fun stepFrames(path: String, frames: Int): Long {
        val player = boundPlayers[path] ?: return 0L
        val fps = player.videoFormat?.frameRate?.takeIf { it in 10f..240f } ?: 30f
        val stepMs = (1000.0 / fps * frames).toLong()
        val next = (player.currentPosition + stepMs).coerceIn(0L, player.duration.coerceAtLeast(0L))
        player.playWhenReady = false
        player.setSeekParameters(SeekParameters.EXACT)
        player.seekTo(next)
        return next
    }

    fun setRepeatModeAll(loopEnabled: Boolean) {
        val mode = if (loopEnabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        boundPlayers.values.forEach { it.repeatMode = mode }
    }

    fun pauseAll() { boundPlayers.values.forEach { it.playWhenReady = false } }

    private fun attachActiveListener(player: ExoPlayer?) {
        if (activeListenerPlayer === player) return
        activeListenerPlayer?.removeListener(activePlayerListener)
        activeListenerPlayer = player
        player?.addListener(activePlayerListener)
    }

    fun remapPath(oldPath: String, newPath: String): Boolean {
        if (oldPath == newPath) return true
        val player = boundPlayers.remove(oldPath) ?: return false
        boundPlayers[newPath] = player
        return true
    }

    fun evict(path: String): Long {
        val player = boundPlayers.remove(path) ?: return 0L
        val pos = player.currentPosition.coerceAtLeast(0L)
        recycle(player)
        return pos
    }

    fun releaseAll() {
        released = true
        resolveJobs.values.forEach { it.cancel() }; resolveJobs.clear()
        attachActiveListener(null)
        boundPlayers.values.forEach { runCatching { it.release() } }
        boundPlayers.clear()
        while (idlePlayers.isNotEmpty()) runCatching { idlePlayers.removeFirst().release() }
        processors.clear()
    }

    fun reopenIfNeeded() { released = false }

    fun getTracks(player: ExoPlayer?, trackType: Int): List<TrackChoice> = PlayerTracksHelper.getTracks(player, trackType)

    fun attachExternalSubtitle(path: String, subUri: Uri, label: String) {
        val player = boundPlayers[path] ?: return
        val pos = player.currentPosition.coerceAtLeast(0L); val wasPlaying = player.playWhenReady
        val mime = when { label.endsWith(".vtt", true) -> MimeTypes.TEXT_VTT; label.endsWith(".ass", true) || label.endsWith(".ssa", true) -> MimeTypes.TEXT_SSA; else -> MimeTypes.APPLICATION_SUBRIP }
        val subCfg = MediaItem.SubtitleConfiguration.Builder(subUri).setMimeType(mime).setLabel(label).setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
        val uri = if (path.startsWith("content://")) Uri.parse(path) else Uri.fromFile(File(path))
        player.setMediaItem(MediaItem.Builder().setUri(uri).setSubtitleConfigurations(listOf(subCfg)).build(), pos)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
        player.prepare(); player.playWhenReady = wasPlaying
    }

    fun selectTrack(player: ExoPlayer?, trackType: Int, choice: TrackChoice?) = PlayerTracksHelper.selectTrack(player, trackType, choice)
    fun extractMediaInfo(player: ExoPlayer?): MediaTechInfo = PlayerTracksHelper.extractMediaInfo(player, preferSoftware)

    private fun recycle(player: ExoPlayer) {
        if (activeListenerPlayer === player) attachActiveListener(null)
        player.playWhenReady = false; player.clearVideoSurface(); player.stop(); player.clearMediaItems()
        processors[player]?.resetEnvelope()
        idlePlayers.addLast(player)
    }

    @OptIn(UnstableApi::class)
    private fun acquireOrCreatePlayer(): ExoPlayer {
        if (idlePlayers.isNotEmpty()) return idlePlayers.removeFirst()

        val dspProcessor = ReelAudioProcessor()
        val extMode = if (preferSoftware) DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
        else DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON

        val renderersFactory = object : NextRenderersFactory(context.applicationContext) {
            override fun buildAudioSink(
                context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
                .setAudioProcessors(arrayOf(dspProcessor))
                .build()
        }
            .setExtensionRendererMode(extMode)
            .setEnableDecoderFallback(true)
            .setEnableAudioFloatOutput(true)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(1_500, 8_000, 250, 500)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()

        val player = ExoPlayer.Builder(context.applicationContext, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttrs, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)
            .experimentalSetDynamicSchedulingEnabled(true)
            .build()

        processors[player] = dspProcessor
        return player
    }

    private fun preparePlayerForPath(player: ExoPlayer, path: String, seekMs: Long) {
        if (!YouTubeStreamEngine.isYouTubePath(path)) {
            player.setMediaItem(toMediaItem(path))
            player.prepare()
            if (seekMs > 0L) player.seekTo(seekMs)
            return
        }
        resolveJobs.remove(path)?.cancel()
        resolveJobs[path] = poolScope.launch {
            YouTubeStreamEngine.resolvePlayableStream(path).onSuccess { stream ->
                if (boundPlayers[path] !== player) return@onSuccess
                val vidUrl = stream.videoUrl; val audUrl = stream.audioUrl
                if (vidUrl != null && audUrl != null) {
                    val vSrc = mediaSourceFactory.createMediaSource(MediaItem.fromUri(Uri.parse(vidUrl)))
                    val aSrc = mediaSourceFactory.createMediaSource(MediaItem.fromUri(Uri.parse(audUrl)))
                    player.setMediaSource(MergingMediaSource(vSrc, aSrc))
                } else {
                    val single = vidUrl ?: audUrl ?: return@onSuccess
                    player.setMediaItem(MediaItem.fromUri(Uri.parse(single)))
                }
                player.prepare()
                if (seekMs > 0L) player.seekTo(seekMs)
            }
        }
    }

    private fun toMediaItem(path: String): MediaItem =
        MediaItem.fromUri(if (path.startsWith("content://") || path.startsWith("http://") || path.startsWith("https://")) Uri.parse(path) else Uri.fromFile(File(path)))

    companion object { const val MAX_PLAYERS = 3 }
}
