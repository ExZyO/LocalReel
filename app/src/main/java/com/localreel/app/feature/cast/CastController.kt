package com.localreel.app.feature.cast

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.media3.cast.RemoteCastPlayer
import androidx.media3.cast.SessionAvailabilityListener
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.localreel.app.core.model.VideoItem
import com.localreel.app.feature.media.YouTubeStreamEngine
import com.localreel.app.feature.network.NetworkMediaClient
import com.localreel.app.feature.network.NetworkProtocol
import com.localreel.app.feature.network.NetworkServerStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Immutable
data class CastUiState(
    val isAvailable: Boolean = false,
    val isSessionConnected: Boolean = false,
    val isCastingActive: Boolean = false,
    val isPlaying: Boolean = false,
    val castingTitle: String = "",
    val castingPath: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val statusMessage: String? = null
)

/**
 * Coordinates Media3 RemoteCastPlayer alongside ReelPlayerPool + LocalCastHttpServer.
 * Fails gracefully (isAvailable = false) on devices without Google Play Services.
 */
@OptIn(UnstableApi::class)
class CastController(
    context: Context,
    private val scope: CoroutineScope,
    private val networkServersProvider: () -> NetworkServerStore
) {
    private val appCtx = context.applicationContext
    private val httpServer = LocalCastHttpServer()
    private var remotePlayer: RemoteCastPlayer? = null
    private var pollJob: Job? = null
    private var castJob: Job? = null

    private val _state = MutableStateFlow(CastUiState())
    val state: StateFlow<CastUiState> = _state.asStateFlow()

    var onCastConnected: (() -> Unit)? = null
    var onCastStopped: ((lastPositionMs: Long) -> Unit)? = null
    var onCastTrackEnded: (() -> Unit)? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val rp = remotePlayer ?: return
            _state.update { it.copy(isPlaying = rp.isPlaying, durationMs = rp.duration.coerceAtLeast(0L)) }
            if (playbackState == Player.STATE_ENDED && _state.value.isCastingActive) {
                onCastTrackEnded?.invoke()
            }
        }
    }

    fun ensureInitialized() {
        if (remotePlayer != null) return
        // Cast/GMS singleton init deferred from Application.onCreate to first
        // feed open; must precede RemoteCastPlayer/MediaRouteButton use.
        runCatching { androidx.media3.cast.Cast.getSingletonInstance(appCtx).initialize() }
        val built = runCatching { RemoteCastPlayer.Builder(appCtx).build() }.getOrNull() ?: return
        remotePlayer = built
        built.addListener(playerListener)
        built.setSessionAvailabilityListener(object : SessionAvailabilityListener {
            override fun onCastSessionAvailable() {
                _state.update { it.copy(isSessionConnected = true, isCastingActive = true, statusMessage = null) }
                startPositionPolling()
                onCastConnected?.invoke()
            }

            override fun onCastSessionUnavailable() {
                val resumePos = built.currentPosition.coerceAtLeast(0L)
                stopPositionPolling()
                httpServer.clearHostedFile()
                httpServer.stop()
                val wasCasting = _state.value.isCastingActive
                _state.update {
                    it.copy(isSessionConnected = false, isCastingActive = false, isPlaying = false, castingPath = null, castingTitle = "", statusMessage = null)
                }
                if (wasCasting) onCastStopped?.invoke(resumePos)
            }
        })
        val connected = built.isCastSessionAvailable
        _state.update { it.copy(isAvailable = true, isSessionConnected = connected, isCastingActive = connected) }
        if (connected) startPositionPolling()
    }

    fun castVideo(video: VideoItem, startPositionMs: Long) {
        val rp = remotePlayer ?: return
        if (!rp.isCastSessionAvailable) return

        castJob?.cancel()
        castJob = scope.launch {
            _state.update { it.copy(isCastingActive = true, castingPath = video.path, castingTitle = video.displayName, statusMessage = "Preparing Cast stream…") }
            resolveCastMediaItem(video)
                .onSuccess { mediaItem ->
                    if (!rp.isCastSessionAvailable) return@onSuccess
                    rp.setMediaItem(mediaItem, startPositionMs.coerceAtLeast(0L))
                    rp.prepare()
                    rp.play()
                    startPositionPolling()
                    _state.update {
                        it.copy(
                            isCastingActive = true,
                            castingPath = video.path,
                            castingTitle = video.displayName,
                            positionMs = startPositionMs.coerceAtLeast(0L),
                            durationMs = video.durationMs.coerceAtLeast(0L),
                            statusMessage = null
                        )
                    }
                }
                .onFailure { err ->
                    _state.update { it.copy(statusMessage = err.message ?: "Unable to cast this item") }
                }
        }
    }

    fun togglePlayPause() {
        val rp = remotePlayer ?: return
        if (rp.playWhenReady) rp.pause() else rp.play()
    }

    fun seekTo(positionMs: Long) {
        val rp = remotePlayer ?: return
        val clamped = positionMs.coerceAtLeast(0L)
        rp.seekTo(clamped)
        _state.update { it.copy(positionMs = clamped) }
    }

    fun seekBy(deltaMs: Long) {
        val rp = remotePlayer ?: return
        val dur = rp.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
        seekTo((rp.currentPosition.coerceAtLeast(0L) + deltaMs).coerceIn(0L, dur))
    }

    fun stopCasting() {
        castJob?.cancel(); castJob = null
        val rp = remotePlayer
        val lastPos = rp?.currentPosition?.coerceAtLeast(0L) ?: _state.value.positionMs
        runCatching { rp?.stop(); rp?.clearMediaItems() }
        stopPositionPolling()
        httpServer.clearHostedFile()
        httpServer.stop()
        _state.update {
            it.copy(
                isSessionConnected = rp?.isCastSessionAvailable == true,
                isCastingActive = false,
                isPlaying = false,
                castingPath = null,
                castingTitle = "",
                statusMessage = null
            )
        }
        onCastStopped?.invoke(lastPos)
    }

    fun release() {
        castJob?.cancel(); castJob = null
        stopPositionPolling()
        httpServer.stop()
        remotePlayer?.apply {
            setSessionAvailabilityListener(null)
            removeListener(playerListener)
            release()
        }
        remotePlayer = null
    }

    private suspend fun resolveCastMediaItem(video: VideoItem): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            val path = video.path
            require(!path.endsWith(".lrv", ignoreCase = true)) { "Encrypted Vault files cannot be cast over LAN" }
            require(!path.startsWith("content://")) { "External content:// URIs cannot be cast directly" }

            val (streamUrl, mimeType) = when {
                YouTubeStreamEngine.isYouTubePath(path) -> {
                    httpServer.clearHostedFile()
                    val resolved = YouTubeStreamEngine.resolvePlayableStream(path).getOrThrow()
                    when {
                        resolved.isAudioOnly && !resolved.audioUrl.isNullOrBlank() -> resolved.audioUrl to "audio/mp4"
                        !resolved.hlsManifestUrl.isNullOrBlank() -> resolved.hlsManifestUrl to "application/x-mpegURL"
                        !resolved.videoUrl.isNullOrBlank() && resolved.audioUrl == null -> resolved.videoUrl to "video/mp4"
                        else -> error("Split adaptive YouTube stream is not directly supported by Default Cast Receiver")
                    }
                }
                NetworkServerStore.isNetworkPath(path) -> {
                    httpServer.clearHostedFile()
                    val parsed = NetworkServerStore.parsePath(path) ?: error("Invalid network path")
                    val server = networkServersProvider().getById(parsed.serverId) ?: error("Saved server not found")
                    require(server.protocol == NetworkProtocol.WEBDAV) { "SMB shares cannot be cast directly to TV" }
                    require(server.username.isBlank() && server.password.isBlank()) { "Password-protected WebDAV cannot be cast directly" }
                    NetworkMediaClient.buildWebDavUrl(server, parsed.relativePath) to LocalCastHttpServer.guessCastMimeType(video.name)
                }
                else -> {
                    val file = File(path)
                    val hostedUrl = httpServer.hostFile(file)
                        ?: error("Connect to Wi-Fi on the same LAN as your TV to cast local files")
                    hostedUrl to LocalCastHttpServer.guessCastMimeType(file.name)
                }
            }

            MediaItem.Builder()
                .setUri(Uri.parse(streamUrl))
                .setMimeType(mimeType)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(video.displayName).setArtist(video.parentName).build())
                .build()
        }
    }

    private fun startPositionPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive) {
                val rp = remotePlayer ?: break
                if (!rp.isCastSessionAvailable || !_state.value.isCastingActive) break
                _state.update {
                    it.copy(
                        isPlaying = rp.isPlaying,
                        positionMs = rp.currentPosition.coerceAtLeast(0L),
                        durationMs = rp.duration.takeIf { d -> d > 0L } ?: it.durationMs
                    )
                }
                delay(500L)
            }
        }
    }

    private fun stopPositionPolling() { pollJob?.cancel(); pollJob = null }
}
