package com.localreel.app.feature.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.mutableStateMapOf
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.extractor.mp4.Mp4Extractor
import com.localreel.app.core.model.DspSettings
import com.localreel.app.core.model.MediaTechInfo
import com.localreel.app.core.model.TrackChoice
import com.localreel.app.feature.media.YouTubeStreamEngine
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
    private val pathState = ReelPathState()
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
        pathState.resolveJobs.remove(path)?.cancel()
        lateinit var job: Job
        job = poolScope.launch(start = CoroutineStart.LAZY) {
            try {
                block()
            } finally {
                if (pathState.resolveJobs[path] === job) pathState.resolveJobs.remove(path)
            }
        }
        pathState.resolveJobs[path] = job
        job.start()
    }

    private fun clearTransientPathState(path: String) = pathState.clearTransient(path)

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
                val cached = pathState.remuxedPaths[path]
                if (cached != null) {
                    runCatching { File(cached).delete() }
                    pathState.remuxedPaths.remove(path)
                    if (pathState.remuxCacheRetryPaths.add(path)) pathState.remuxAttemptedPaths.remove(path)
                }
            }
            if (path != null && player != null && YouTubeStreamEngine.isYouTubePath(path) && pathState.retriedPaths.add(path)) {
                YouTubeStreamEngine.invalidateCache(path)
                preparePlayerForPath(player, path, player.currentPosition.coerceAtLeast(0L), forceRefresh = true)
            } else if (
                path != null && player != null &&
                AudioRemuxer.isLocalPath(path) && !AudioRemuxer.isAudioExtension(path) &&
                ReelPlayerFactory.isMp4FamilyExtension(path) && path !in pathState.remuxedPaths &&
                pathState.ignoreEditListPaths.add(path)
            ) {
                val wasPlaying = player.playWhenReady
                preparePlayerForPath(player, path, player.currentPosition.coerceAtLeast(0L))
                player.playWhenReady = wasPlaying
            } else if (
                path != null && player != null &&
                AudioRemuxer.isLocalPath(path) &&
                (AudioRemuxer.isAudioExtension(path) || path in pathState.audioOnlyPaths || ReelPlayerFactory.isOomError(error)) &&
                path !in pathState.remuxedPaths &&
                pathState.remuxAttemptedPaths.add(path)
            ) {
                val pos = player.currentPosition.coerceAtLeast(0L)
                launchResolve(path) {
                    val remuxed = AudioRemuxer.remuxAudioTrack(context.cacheDir, path)
                    if (boundPlayers[path] !== player) return@launchResolve
                    if (remuxed != null) {
                        pathState.remuxedPaths[path] = remuxed.absolutePath
                        pathState.terminalErrorPaths.remove(path)
                        preparePlayerForPath(player, path, pos)
                        player.playWhenReady = (path == activeBoundPath) && activeShouldPlay
                    } else {
                        pathState.terminalErrorPaths.add(path)
                        if (path == activeBoundPath) {
                            onStreamError?.invoke(error.localizedMessage ?: "Playback failed")
                        } else {
                            pathState.remuxFailedPaths.add(path)
                        }
                    }
                }
            } else if (path != null && player != null && AudioRemuxer.isLocalPath(path) && !AudioRemuxer.isAudioExtension(path) && pathState.audioOnlyPaths.add(path)) {
                val wasPlaying = player.playWhenReady
                preparePlayerForPath(player, path, player.currentPosition.coerceAtLeast(0L))
                player.playWhenReady = wasPlaying
            } else {
                if (path != null) pathState.terminalErrorPaths.add(path)
                onStreamError?.invoke(error.localizedMessage ?: "Playback failed")
            }
        }
    }

    fun syncWindow(
        windowPaths: Set<String>, activePath: String?, shouldPlayActive: Boolean,
        loopEnabled: Boolean, playbackSpeed: Float, isMuted: Boolean,
        dspSettings: DspSettings, preferSwDecoder: Boolean, useLibass: Boolean = true, initialSeekMs: Long = 0L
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
                preparePlayerForPath(created, path, if (path == activePath) initialSeekMs else 0L)
            }
            player.repeatMode = repeatMode
            if (path == activePath) {
                val becameActive = activeBoundPath != path
                activeBoundPath = path; activeMuted = isMuted; activeDsp = dspSettings; activeShouldPlay = shouldPlayActive
                attachActiveListener(player)
                if (pathState.remuxFailedPaths.remove(path)) onStreamError?.invoke("Could not extract audio from this file")
                if (player.playerError != null && pathState.resolveJobs[path]?.isActive != true &&
                    (path !in pathState.terminalErrorPaths || becameActive)) {
                    pathState.terminalErrorPaths.remove(path)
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
        val dur = player.duration
        val clamped = if (dur > 0L) targetMs.coerceIn(0L, dur) else targetMs.coerceAtLeast(0L)
        player.seekTo(clamped)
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
    fun setVideoTrackEnabled(enabled: Boolean) { boundPlayers.forEach { (path, p) -> p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_VIDEO, !enabled || path in pathState.audioOnlyPaths || AudioRemuxer.isAudioExtension(path)).build() } }
    fun trimToActive() { val keep = activeBoundPath; boundPlayers.keys.filter { it != keep }.forEach { k -> clearTransientPathState(k); boundPlayers.remove(k)?.let { recycle(it) } } }

    fun remapPath(oldPath: String, newPath: String): Boolean {
        pathState.remap(oldPath, newPath)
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
        BackgroundPlaybackService.onPlayerPoolReleased()
        pathState.resetOnRelease()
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
        if (YouTubeStreamEngine.isYouTubePath(path)) return
        val pos = player.currentPosition.coerceAtLeast(0L); val wasPlaying = player.playWhenReady
        val effectivePath = pathState.remuxedPaths[path] ?: path
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
        prepareMediaItemForPath(player, path, ReelPlayerFactory.buildExternalSubtitleItem(effectivePath, subUri, label), pos)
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
        val created = ReelPlayerFactory.createPlayer(
            appContext = context.applicationContext,
            dataSourceFactory = vaultDataSourceFactory,
            preferSoftware = preferSoftware,
            libassEnabled = libassEnabled
        )
        processors[created.player] = created.processor
        created.assHandler?.let { assHandlers[created.player] = it }
        return created.player
    }

    /**
     * Prepares [item] for [path]; paths that already failed once with a
     * corrupt edit list get a per-source factory with
     * FLAG_WORKAROUND_IGNORE_EDIT_LISTS (libass wiring preserved), so the
     * video track survives instead of falling back to audio-only remux.
     */
    @OptIn(UnstableApi::class)
    private fun prepareMediaItemForPath(player: ExoPlayer, path: String, item: MediaItem, seekMs: Long) {
        if (path in pathState.ignoreEditListPaths) {
            val factory = AssSubtitleEngine.createMediaSourceFactory(
                vaultDataSourceFactory,
                assHandlers[player],
                Mp4Extractor.FLAG_WORKAROUND_IGNORE_EDIT_LISTS
            )
            player.setMediaSource(factory.createMediaSource(item), seekMs.coerceAtLeast(0L))
        } else {
            if (seekMs > 0L) player.setMediaItem(item, seekMs) else player.setMediaItem(item)
        }
        player.prepare()
    }

    @OptIn(UnstableApi::class)
    private fun preparePlayerForPath(player: ExoPlayer, path: String, seekMs: Long, forceRefresh: Boolean = false) {
        rgTracker.reset(player); processors[player]?.setReplayGainDb(0f)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, path in pathState.audioOnlyPaths || AudioRemuxer.isAudioExtension(path)).setAudioOffloadPreferences(androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.Builder().setAudioOffloadMode(androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED).build()).build()
        if (!YouTubeStreamEngine.isYouTubePath(path)) {
            val cachedRemux = pathState.remuxedPaths[path]
            if (cachedRemux != null) {
                if (File(cachedRemux).let { it.isFile && it.length() > 0L }) {
                    prepareMediaItemForPath(player, path, ReelPlayerFactory.toMediaItem(cachedRemux), seekMs)
                    return
                }
                pathState.remuxedPaths.remove(path); pathState.remuxAttemptedPaths.remove(path)
            }
            if (AudioRemuxer.isMisnamedAudioCandidate(path) && path in pathState.remuxAttemptedPaths && pathState.resolveJobs[path]?.isActive == true) {
                return
            }
            if (AudioRemuxer.isMisnamedAudioCandidate(path) && path !in pathState.remuxAttemptedPaths) {
                launchResolve(path) {
                    val needsRemux = AudioRemuxer.shouldRemuxProactivelyAsync(path)
                    if (boundPlayers[path] !== player) return@launchResolve
                    if (!needsRemux) {
                        prepareMediaItemForPath(player, path, ReelPlayerFactory.toMediaItem(path), seekMs)
                        return@launchResolve
                    }
                    pathState.remuxAttemptedPaths.add(path)
                    val out = AudioRemuxer.remuxAudioTrack(context.cacheDir, path)
                    if (boundPlayers[path] !== player) return@launchResolve
                    if (out != null) {
                        pathState.remuxedPaths[path] = out.absolutePath; pathState.remuxFailedPaths.remove(path); pathState.terminalErrorPaths.remove(path)
                        prepareMediaItemForPath(player, path, ReelPlayerFactory.toMediaItem(out.absolutePath), seekMs)
                    } else if (path == activeBoundPath) {
                        pathState.terminalErrorPaths.add(path)
                        onStreamError?.invoke("Could not extract audio from this file")
                    } else {
                        pathState.remuxFailedPaths.add(path)
                    }
                }
                return
            }
            prepareMediaItemForPath(player, path, ReelPlayerFactory.toMediaItem(path), seekMs)
            return
        }
        launchResolve(path) {
            YouTubeStreamEngine.resolvePlayableStream(path, forceRefresh)
                .onSuccess { stream ->
                    if (boundPlayers[path] !== player) return@onSuccess
                    val source = ReelPlayerFactory.buildYouTubeMediaSource(stream) ?: return@onSuccess
                    player.setMediaSource(source)
                    if (seekMs > 0L) player.seekTo(seekMs)
                    player.prepare()
                }
                .onFailure { err ->
                    pathState.terminalErrorPaths.add(path)
                    if (path == activeBoundPath) onStreamError?.invoke("YouTube: ${err.message ?: "Stream unavailable"}")
                }
        }
    }

    companion object { const val MAX_PLAYERS = 3 }
}