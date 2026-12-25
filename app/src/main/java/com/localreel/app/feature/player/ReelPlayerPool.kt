package com.localreel.app.feature.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.mutableStateMapOf
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.extractor.mp4.Mp4Extractor
import com.localreel.app.core.model.DspSettings
import com.localreel.app.core.model.MediaTechInfo
import com.localreel.app.core.model.TrackChoice
import com.localreel.app.feature.media.YouTubeStreamEngine
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import io.github.peerless2012.ass.media.AssHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

@OptIn(UnstableApi::class)
class ReelPlayerPool(private val context: Context, private val networkServersProvider: (() -> com.localreel.app.feature.network.NetworkServerStore)? = null) {

    private val boundPlayers = mutableStateMapOf<String, ExoPlayer>()
    private val idlePlayers = ArrayDeque<ExoPlayer>(MAX_PLAYERS)
    private val processors = HashMap<ExoPlayer, ReelAudioProcessor>(MAX_PLAYERS)
    private val poolScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val resolveJobs = HashMap<String, Job>(MAX_PLAYERS)
    private val retriedPaths = HashSet<String>(4)
    private val audioOnlyPaths = HashSet<String>(4)
    private val remuxedPaths = HashMap<String, String>(4) // original path -> cached .m4a
    private val remuxAttemptedPaths = HashSet<String>(4)
    private val remuxFailedPaths = HashSet<String>(4)
    private val remuxCacheRetryPaths = HashSet<String>(4)
    private val terminalErrorPaths = HashSet<String>(4)
    private val ignoreEditListPaths = HashSet<String>(4)
    private var activeShouldPlay = false
    private val vaultDataSourceFactory by lazy { val v = VaultAwareDataSourceFactory(context.applicationContext); networkServersProvider?.let { com.localreel.app.feature.network.NetworkAwareDataSourceFactory(it, v) } ?: v }
    private val assHandlers = HashMap<ExoPlayer, AssHandler>(MAX_PLAYERS); private var libassEnabled: Boolean = true
    private var preferSoftware: Boolean = false
    private var released = false
    private var activeListenerPlayer: ExoPlayer? = null
    private var activeBoundPath: String? = null
    private val rgTracker = ReplayGainTracker()
    private var activeMuted = false; private var activeDsp = DspSettings()

    var onActivePlaybackEnded: (() -> Unit)? = null
    var onActiveStateEvent: (() -> Unit)? = null
    var onStreamError: ((String) -> Unit)? = null
    var onActiveEmbeddedLyrics: ((com.localreel.app.feature.media.LyricsDocument) -> Unit)? = null

    /**
     * LAZY start prevents Dispatchers.Main.immediate from running the finally
     * (removing resolveJobs[path]) before the job is even assigned to the map,
     * which previously left completed jobs in the map forever and broke both
     * syncWindow error recovery and the in-flight remux guard.
     */
    private fun launchResolve(path: String, block: suspend CoroutineScope.() -> Unit) {
        resolveJobs.remove(path)?.cancel()
        lateinit var job: Job
        job = poolScope.launch(start = CoroutineStart.LAZY) {
            try {
                block()
            } finally {
                if (resolveJobs[path] === job) resolveJobs.remove(path)
            }
        }
        resolveJobs[path] = job
        job.start()
    }

    private fun isOomError(error: Throwable): Boolean {
        var cur: Throwable? = error
        repeat(8) {
            if (cur is OutOfMemoryError) return true
            cur = cur?.cause ?: return false
        }
        return false
    }

    private fun clearTransientPathState(path: String) {
        resolveJobs.remove(path)?.cancel()
        retriedPaths.remove(path)
        remuxFailedPaths.remove(path)
        remuxAttemptedPaths.remove(path)
        remuxCacheRetryPaths.remove(path)
        terminalErrorPaths.remove(path)
    }

    private fun isMp4FamilyExtension(path: String): Boolean =
        path.substringAfterLast('.', "").lowercase() in setOf("mp4", "m4v", "mov", "3gp", "3gpp")

    private val activePlayerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            onActiveStateEvent?.invoke()
            if (playbackState == Player.STATE_ENDED) onActivePlaybackEnded?.invoke()
        }
        override fun onIsPlayingChanged(isPlaying: Boolean) { onActiveStateEvent?.invoke() }
        override fun onTracksChanged(tracks: Tracks) { activeListenerPlayer?.let { rgTracker.onTracks(it, tracks, processors[it], activeDsp, activeMuted) } }
        override fun onMetadata(metadata: Metadata) { activeListenerPlayer?.let { rgTracker.onMetadata(it, metadata, processors[it], activeDsp, activeMuted) }; com.localreel.app.feature.media.LyricsEngine.extractFromMetadata(metadata)?.let { onActiveEmbeddedLyrics?.invoke(it) } }
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { onActiveStateEvent?.invoke() }
        override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) { onActiveStateEvent?.invoke() }
        override fun onPositionDiscontinuity(oldPos: Player.PositionInfo, newPos: Player.PositionInfo, reason: Int) { onActiveStateEvent?.invoke() }
        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) { onActiveStateEvent?.invoke() }
        override fun onPlayerError(error: PlaybackException) {
            val path = activeBoundPath
            val player = activeListenerPlayer
            if (path != null) {
                val cached = remuxedPaths[path]
                if (cached != null) {
                    // The remuxed .m4a itself source-errored (or vanished).
                    // Delete it so it cannot poison every future play, and
                    // allow exactly one fresh remux below.
                    runCatching { File(cached).delete() }
                    remuxedPaths.remove(path)
                    if (remuxCacheRetryPaths.add(path)) remuxAttemptedPaths.remove(path)
                }
            }
            if (path != null && player != null && YouTubeStreamEngine.isYouTubePath(path) && retriedPaths.add(path)) {
                YouTubeStreamEngine.invalidateCache(path)
                preparePlayerForPath(player, path, player.currentPosition.coerceAtLeast(0L), forceRefresh = true)
            } else if (
                path != null && player != null &&
                AudioRemuxer.isLocalPath(path) && !AudioRemuxer.isAudioExtension(path) &&
                isMp4FamilyExtension(path) && path !in remuxedPaths &&
                ignoreEditListPaths.add(path)
            ) {
                // Keep the video: retry once with Mp4Extractor ignoring the
                // edit list, bypassing a corrupt edts box (COTE S4.mp4 OOMs
                // in parseEdts) instead of dropping straight to audio-only
                // remux. Only if this also fails do the branches below run.
                val wasPlaying = player.playWhenReady
                preparePlayerForPath(player, path, player.currentPosition.coerceAtLeast(0L))
                player.playWhenReady = wasPlaying
            } else if (
                path != null && player != null &&
                AudioRemuxer.isLocalPath(path) &&
                (AudioRemuxer.isAudioExtension(path) || path in audioOnlyPaths || isOomError(error)) &&
                path !in remuxedPaths &&
                remuxAttemptedPaths.add(path)
            ) {
                // Audio extensions and OOM container-parse failures remux
                // immediately instead of allocating ~2.1GB a second time;
                // other local video errors reach here after the ignore-edit-
                // lists and audio-only retries failed: extract just the
                // audio track instead of source-erroring.
                val pos = player.currentPosition.coerceAtLeast(0L)
                launchResolve(path) {
                    val remuxed = AudioRemuxer.remuxAudioTrack(context.cacheDir, path)
                    if (boundPlayers[path] !== player) return@launchResolve
                    if (remuxed != null) {
                        remuxedPaths[path] = remuxed.absolutePath
                        terminalErrorPaths.remove(path)
                        preparePlayerForPath(player, path, pos)
                        // Remux takes seconds: never start an off-screen or
                        // since-paused reel when it finishes.
                        player.playWhenReady = (path == activeBoundPath) && activeShouldPlay
                    } else {
                        terminalErrorPaths.add(path)
                        if (path == activeBoundPath) {
                            onStreamError?.invoke(error.localizedMessage ?: "Playback failed")
                        } else {
                            remuxFailedPaths.add(path)
                        }
                    }
                }
            } else if (path != null && player != null && AudioRemuxer.isLocalPath(path) && !AudioRemuxer.isAudioExtension(path) && audioOnlyPaths.add(path)) {
                val wasPlaying = player.playWhenReady
                preparePlayerForPath(player, path, player.currentPosition.coerceAtLeast(0L))
                player.playWhenReady = wasPlaying
            } else {
                if (path != null) terminalErrorPaths.add(path)
                onStreamError?.invoke(error.localizedMessage ?: "Playback failed")
            }
        }
    }

    fun syncWindow(
        windowPaths: Set<String>, activePath: String?, shouldPlayActive: Boolean,
        loopEnabled: Boolean, playbackSpeed: Float, isMuted: Boolean,
        dspSettings: DspSettings, preferSwDecoder: Boolean, useLibass: Boolean = true
    ) {
        if (released) return
        if (preferSwDecoder != preferSoftware || useLibass != libassEnabled) {
            preferSoftware = preferSwDecoder; libassEnabled = useLibass
            val savedPos = activePath?.let { boundPlayers[it]?.currentPosition } ?: 0L
            releaseAll(); released = false
            if (activePath != null) {
                val rebuilt = acquireOrCreatePlayer()
                boundPlayers[activePath] = rebuilt
                preparePlayerForPath(rebuilt, activePath, savedPos)
            }
        }

        val repeatMode = if (loopEnabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        val staleKeys = boundPlayers.keys.filterNot { it in windowPaths }
        for (key in staleKeys) {
            clearTransientPathState(key)
            boundPlayers.remove(key)?.let { recycle(it) }
        }

        for (path in windowPaths.take(MAX_PLAYERS)) {
            val player = boundPlayers[path] ?: acquireOrCreatePlayer().also { created ->
                boundPlayers[path] = created
                preparePlayerForPath(created, path, 0L)
            }
            player.repeatMode = repeatMode
            if (path == activePath) {
                val becameActive = activeBoundPath != path
                activeBoundPath = path; activeMuted = isMuted; activeDsp = dspSettings; activeShouldPlay = shouldPlayActive
                attachActiveListener(player)
                if (remuxFailedPaths.remove(path)) onStreamError?.invoke("Could not extract audio from this file")
                // A neighbour preload can error before the active listener
                // is attached; ExoPlayer then sits in its error state and
                // playWhenReady alone never retries. Re-prepare once now
                // that errors are observed (guarded so a final, already
                // handled error does not loop on every syncWindow).
                // Terminal errors (incl. YouTube/network, never added to
                // remuxAttemptedPaths) must not re-prepare on every
                // syncWindow; one fresh attempt when the reel becomes
                // active again is allowed.
                if (player.playerError != null && resolveJobs[path]?.isActive != true &&
                    (path !in terminalErrorPaths || becameActive)) {
                    terminalErrorPaths.remove(path)
                    preparePlayerForPath(player, path, player.currentPosition.coerceAtLeast(0L))
                }
                player.volume = if (isMuted) 0f else 1f
                if (kotlin.math.abs(player.playbackParameters.speed - playbackSpeed) > 0.01f || kotlin.math.abs(player.playbackParameters.pitch - (if (pitchFollowsSpeed) (1f + (playbackSpeed - 1f) * pitchAmount) else 1f)) > 0.01f) applySpeed(player, playbackSpeed)
                if (shouldPlayActive && player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
                player.playWhenReady = shouldPlayActive
                processors[player]?.apply { updateSettings(if (isMuted) DspSettings() else dspSettings); setPlaybackSpeed(playbackSpeed) }
                rgTracker.apply(player, processors[player], dspSettings, isMuted)
            } else {
                player.volume = 0f; player.playbackParameters = androidx.media3.common.PlaybackParameters(1f, 1f); player.playWhenReady = false
                processors[player]?.apply { updateSettings(DspSettings()); setReplayGainDb(0f); setPlaybackSpeed(1f) }
                if (player.currentPosition > 0L) player.seekTo(0L)
            }
        }
    }

    fun getBoundPlayer(path: String): ExoPlayer? = boundPlayers[path]
    fun getAssHandler(path: String): AssHandler? = boundPlayers[path]?.let { assHandlers[it] }
    fun applyActiveDsp(dsp: DspSettings) {
        activeDsp = dsp
        activeBoundPath?.let { boundPlayers[it] }?.let { p ->
            processors[p]?.updateSettings(if (activeMuted) DspSettings() else dsp)
            rgTracker.apply(p, processors[p], dsp, activeMuted)
        }
    }
    fun isActiveSilent(path: String): Boolean = boundPlayers[path]?.let { processors[it]?.isCurrentlySilent == true } ?: false
    @Volatile var pitchFollowsSpeed: Boolean = false
    @Volatile var pitchAmount: Float = 1f
    @Volatile var slowReverbAmt: Float = 0.45f
    fun setSlowReverbAmount(amount: Float) { slowReverbAmt = amount.coerceIn(0f, 1f); processors.values.forEach { it.setSlowReverbAmount(slowReverbAmt) } }
    fun applySpeed(player: ExoPlayer, speed: Float) {
        val sp = speed.coerceIn(0.25f, 4f)
        // pitch=speed = slowed style: tempo+pitch drop together, no time-stretch jitter
        player.playbackParameters = androidx.media3.common.PlaybackParameters(sp, if (pitchFollowsSpeed) (1f + (sp - 1f) * pitchAmount).coerceIn(0.25f, 4f) else 1f)
        processors[player]?.apply { setPlaybackSpeed(sp); setSlowReverbAmount(slowReverbAmt) }
    }
    fun setSpeedImmediate(path: String, speed: Float) { boundPlayers[path]?.let { applySpeed(it, speed) } }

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
        val next = (player.currentPosition + (1000.0 / fps * frames).toLong()).coerceIn(0L, player.duration.coerceAtLeast(0L))
        player.playWhenReady = false; player.setSeekParameters(SeekParameters.EXACT); player.seekTo(next)
        return next
    }

    fun setRepeatModeAll(loopEnabled: Boolean) {
        val mode = if (loopEnabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        boundPlayers.values.forEach { it.repeatMode = mode }
    }

    fun pauseAll() { activeShouldPlay = false; boundPlayers.values.forEach { it.playWhenReady = false } }
    fun setVideoTrackEnabled(enabled: Boolean) { boundPlayers.forEach { (path, p) -> p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_VIDEO, !enabled || path in audioOnlyPaths || AudioRemuxer.isAudioExtension(path)).build() } }
    fun trimToActive() { val keep = activeBoundPath; boundPlayers.keys.filter { it != keep }.forEach { k -> clearTransientPathState(k); boundPlayers.remove(k)?.let { recycle(it) } } }

    fun remapPath(oldPath: String, newPath: String): Boolean { if (audioOnlyPaths.remove(oldPath)) audioOnlyPaths.add(newPath); remuxedPaths.remove(oldPath)?.let { remuxedPaths[newPath] = it }; if (remuxAttemptedPaths.remove(oldPath)) remuxAttemptedPaths.add(newPath); if (remuxFailedPaths.remove(oldPath)) remuxFailedPaths.add(newPath); if (remuxCacheRetryPaths.remove(oldPath)) remuxCacheRetryPaths.add(newPath); if (terminalErrorPaths.remove(oldPath)) terminalErrorPaths.add(newPath); if (ignoreEditListPaths.remove(oldPath)) ignoreEditListPaths.add(newPath)
        if (oldPath == newPath) return true
        val player = boundPlayers.remove(oldPath) ?: return false
        boundPlayers[newPath] = player
        if (activeBoundPath == oldPath) activeBoundPath = newPath
        return true
    }

    fun evict(path: String): Long {
        clearTransientPathState(path)
        val player = boundPlayers.remove(path) ?: return 0L
        val pos = player.currentPosition.coerceAtLeast(0L)
        recycle(player)
        return pos
    }

    fun releaseAll() {
        released = true; activeBoundPath = null; activeShouldPlay = false
        resolveJobs.values.forEach { it.cancel() }; resolveJobs.clear(); retriedPaths.clear(); audioOnlyPaths.clear(); remuxedPaths.clear(); remuxAttemptedPaths.clear(); remuxFailedPaths.clear(); remuxCacheRetryPaths.clear(); terminalErrorPaths.clear() // ignoreEditListPaths kept: avoids re-parsing a known corrupt edts
        attachActiveListener(null)
        boundPlayers.values.forEach { runCatching { it.release() } }; boundPlayers.clear()
        while (idlePlayers.isNotEmpty()) runCatching { idlePlayers.removeFirst().release() }
        processors.clear(); rgTracker.clear(); assHandlers.clear()
    }

    fun reopenIfNeeded() { released = false }
    fun getTracks(player: ExoPlayer?, trackType: Int): List<TrackChoice> = PlayerTracksHelper.getTracks(player, trackType)
    fun selectTrack(player: ExoPlayer?, trackType: Int, choice: TrackChoice?) = PlayerTracksHelper.selectTrack(player, trackType, choice)
    fun extractMediaInfo(player: ExoPlayer?): MediaTechInfo = PlayerTracksHelper.extractMediaInfo(player, preferSoftware)

    fun attachExternalSubtitle(path: String, subUri: Uri, label: String) {
        val player = boundPlayers[path] ?: return
        val pos = player.currentPosition.coerceAtLeast(0L); val wasPlaying = player.playWhenReady
        val mime = when { label.endsWith(".vtt", true) -> MimeTypes.TEXT_VTT; label.endsWith(".ass", true) || label.endsWith(".ssa", true) -> MimeTypes.TEXT_SSA; else -> MimeTypes.APPLICATION_SUBRIP }
        val subCfg = MediaItem.SubtitleConfiguration.Builder(subUri).setMimeType(mime).setLabel(label).setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
        val uri = if (path.startsWith("content://") || com.localreel.app.feature.network.NetworkServerStore.isNetworkPath(path)) Uri.parse(path) else Uri.fromFile(File(path))
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
        prepareMediaItemForPath(player, path, MediaItem.Builder().setUri(uri).setSubtitleConfigurations(listOf(subCfg)).build(), pos)
        player.playWhenReady = wasPlaying
    }

    private fun attachActiveListener(player: ExoPlayer?) {
        if (activeListenerPlayer === player) return
        activeListenerPlayer?.removeListener(activePlayerListener)
        activeListenerPlayer = player
        player?.addListener(activePlayerListener)
    }

    private fun recycle(player: ExoPlayer) {
        if (activeListenerPlayer === player) attachActiveListener(null)
        player.playWhenReady = false; player.clearVideoSurface(); player.stop(); player.clearMediaItems()
        processors[player]?.apply { resetEnvelope(); setReplayGainDb(0f) }; rgTracker.reset(player)
        idlePlayers.addLast(player)
    }

    @OptIn(UnstableApi::class)
    private fun acquireOrCreatePlayer(): ExoPlayer {
        if (idlePlayers.isNotEmpty()) return idlePlayers.removeFirst()
        val dspProcessor = ReelAudioProcessor()
        val extMode = if (preferSoftware) DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER else DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
        val renderersFactory: DefaultRenderersFactory = runCatching {
            object : NextRenderersFactory(context.applicationContext) {
                override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean): AudioSink =
                    DefaultAudioSink.Builder(context).setEnableFloatOutput(false).setEnableAudioOutputPlaybackParameters(false).setAudioProcessors(arrayOf(dspProcessor)).build()
            }.setExtensionRendererMode(extMode).setEnableDecoderFallback(true).setEnableAudioFloatOutput(false)
        }.getOrElse {
            object : DefaultRenderersFactory(context.applicationContext) {
                override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean): AudioSink =
                    DefaultAudioSink.Builder(context).setEnableFloatOutput(false).setEnableAudioOutputPlaybackParameters(false).setAudioProcessors(arrayOf(dspProcessor)).build()
            }.setEnableDecoderFallback(true)
        }

        val loadControl = DefaultLoadControl.Builder().setBufferDurationsMs(1_500, 8_000, 250, 500).setPrioritizeTimeOverSizeThresholds(true).build()
        val audioAttrs = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()

        val wiring = AssSubtitleEngine.createWiring(vaultDataSourceFactory, renderersFactory, libassEnabled)
        return runCatching {
            ExoPlayer.Builder(context.applicationContext, wiring.renderersFactory)
                .setMediaSourceFactory(wiring.mediaSourceFactory).setLoadControl(loadControl)
                .setAudioAttributes(audioAttrs, true).setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_LOCAL)
                .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)
                .experimentalSetDynamicSchedulingEnabled(true).build()
        }.getOrElse {
            val fallbackFactory = object : DefaultRenderersFactory(context.applicationContext) {
                override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean): AudioSink =
                    DefaultAudioSink.Builder(context).setEnableFloatOutput(false).setEnableAudioOutputPlaybackParameters(false).setAudioProcessors(arrayOf(dspProcessor)).build()
            }.setEnableDecoderFallback(true)
            val fbWiring = AssSubtitleEngine.createWiring(vaultDataSourceFactory, fallbackFactory, libassEnabled)
            ExoPlayer.Builder(context.applicationContext, fbWiring.renderersFactory)
                .setMediaSourceFactory(fbWiring.mediaSourceFactory).setLoadControl(loadControl)
                .setAudioAttributes(audioAttrs, true).setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_LOCAL)
                .build().also { p -> fbWiring.handler?.let { h -> AssSubtitleEngine.attachToPlayer(h, p); assHandlers[p] = h } }
        }.also { p -> processors[p] = dspProcessor; if (p !in assHandlers) wiring.handler?.let { h -> AssSubtitleEngine.attachToPlayer(h, p); assHandlers[p] = h } }
    }

    /**
     * Prepares [item] for [path]; paths that already failed once with a
     * corrupt edit list get a per-source factory with
     * FLAG_WORKAROUND_IGNORE_EDIT_LISTS (libass wiring preserved), so the
     * video track survives instead of falling back to audio-only remux.
     */
    @OptIn(UnstableApi::class)
    private fun prepareMediaItemForPath(player: ExoPlayer, path: String, item: MediaItem, seekMs: Long) {
        if (path in ignoreEditListPaths) {
            val factory = AssSubtitleEngine.createMediaSourceFactory(
                vaultDataSourceFactory,
                assHandlers[player],
                Mp4Extractor.FLAG_WORKAROUND_IGNORE_EDIT_LISTS
            )
            player.setMediaSource(factory.createMediaSource(item), seekMs.coerceAtLeast(0L))
        } else {
            player.setMediaItem(item)
            if (seekMs > 0L) player.seekTo(seekMs)
        }
        player.prepare()
    }

    @OptIn(UnstableApi::class)
    private fun preparePlayerForPath(player: ExoPlayer, path: String, seekMs: Long, forceRefresh: Boolean = false) {
        rgTracker.reset(player); processors[player]?.setReplayGainDb(0f)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, path in audioOnlyPaths || AudioRemuxer.isAudioExtension(path)).setAudioOffloadPreferences(androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.Builder().setAudioOffloadMode(androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED).build()).build()
        if (!YouTubeStreamEngine.isYouTubePath(path)) {
            val cachedRemux = remuxedPaths[path]
            if (cachedRemux != null) {
                if (File(cachedRemux).let { it.isFile && it.length() > 0L }) {
                    prepareMediaItemForPath(player, path, toMediaItem(cachedRemux), seekMs)
                    return
                }
                remuxedPaths.remove(path); remuxAttemptedPaths.remove(path)
            }
            if (AudioRemuxer.isMisnamedAudioCandidate(path) && path in remuxAttemptedPaths && resolveJobs[path]?.isActive == true) {
                return // remux already in flight; its job prepares the player
            }
            if (AudioRemuxer.isMisnamedAudioCandidate(path) && path !in remuxAttemptedPaths) {
                launchResolve(path) {
                    val needsRemux = AudioRemuxer.shouldRemuxProactivelyAsync(path)
                    if (boundPlayers[path] !== player) return@launchResolve
                    if (!needsRemux) {
                        prepareMediaItemForPath(player, path, toMediaItem(path), seekMs)
                        return@launchResolve
                    }
                    remuxAttemptedPaths.add(path)
                    val out = AudioRemuxer.remuxAudioTrack(context.cacheDir, path)
                    if (boundPlayers[path] !== player) return@launchResolve
                    if (out != null) {
                        remuxedPaths[path] = out.absolutePath; remuxFailedPaths.remove(path); terminalErrorPaths.remove(path)
                        prepareMediaItemForPath(player, path, toMediaItem(out.absolutePath), seekMs)
                    } else if (path == activeBoundPath) {
                        terminalErrorPaths.add(path)
                        onStreamError?.invoke("Could not extract audio from this file")
                    } else {
                        remuxFailedPaths.add(path)
                    }
                }
                return
            }
            prepareMediaItemForPath(player, path, toMediaItem(path), seekMs)
            return
        }
        launchResolve(path) {
            YouTubeStreamEngine.resolvePlayableStream(path, forceRefresh)
                .onSuccess { stream ->
                    if (boundPlayers[path] !== player) return@onSuccess
                    val httpFactory = DefaultHttpDataSource.Factory()
                        .setUserAgent(stream.userAgent)
                        .setAllowCrossProtocolRedirects(true)
                        .setConnectTimeoutMs(12_000).setReadTimeoutMs(15_000)
                    val ytFactory = DefaultMediaSourceFactory(httpFactory)
                    val vidUrl = stream.videoUrl; val audUrl = stream.audioUrl; val hlsUrl = stream.hlsManifestUrl

                    if (vidUrl != null && audUrl != null) {
                        val vSrc = ytFactory.createMediaSource(MediaItem.fromUri(Uri.parse(vidUrl)))
                        val aSrc = ytFactory.createMediaSource(MediaItem.fromUri(Uri.parse(audUrl)))
                        player.setMediaSource(MergingMediaSource(vSrc, aSrc))
                    } else if (hlsUrl != null && (vidUrl == null && audUrl == null)) {
                        val hlsSrc = HlsMediaSource.Factory(httpFactory).createMediaSource(MediaItem.fromUri(Uri.parse(hlsUrl)))
                        player.setMediaSource(hlsSrc)
                    } else {
                        val single = vidUrl ?: audUrl ?: return@onSuccess
                        player.setMediaSource(ytFactory.createMediaSource(MediaItem.fromUri(Uri.parse(single))))
                    }
                    player.prepare()
                    if (seekMs > 0L) player.seekTo(seekMs)
                }
                .onFailure { err ->
                    terminalErrorPaths.add(path)
                    if (path == activeBoundPath) onStreamError?.invoke("YouTube: ${err.message ?: "Stream unavailable"}")
                }
        }
    }

    private fun toMediaItem(path: String): MediaItem =
        MediaItem.fromUri(if (path.startsWith("content://") || path.startsWith("http://") || path.startsWith("https://") || com.localreel.app.feature.network.NetworkServerStore.isNetworkPath(path)) Uri.parse(path) else Uri.fromFile(File(path)))

    companion object { const val MAX_PLAYERS = 3 }
}