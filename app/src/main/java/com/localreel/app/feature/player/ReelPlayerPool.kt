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
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import java.io.File

/**
 * Hardware-decoder-safe 3-slot ExoPlayer pool (previous, current, next).
 * Uses Compose SnapshotStateMap so newly bound pages attach their TextureView immediately.
 */
class ReelPlayerPool(private val context: Context) {

    private val boundPlayers = mutableStateMapOf<String, ExoPlayer>()
    private val idlePlayers = ArrayDeque<ExoPlayer>(MAX_PLAYERS)
    private var released = false

    fun syncWindow(
        windowPaths: Set<String>,
        activePath: String?,
        shouldPlayActive: Boolean,
        loopEnabled: Boolean,
        playbackSpeed: Float
    ) {
        if (released) return
        val repeatMode = if (loopEnabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF

        val staleKeys = boundPlayers.keys.filterNot { it in windowPaths }
        for (key in staleKeys) {
            boundPlayers.remove(key)?.let { player ->
                player.playWhenReady = false
                player.clearVideoSurface()
                player.stop()
                player.clearMediaItems()
                idlePlayers.addLast(player)
            }
        }

        for (path in windowPaths.take(MAX_PLAYERS)) {
            val existing = boundPlayers[path]
            val player = existing ?: acquireOrCreatePlayer().also { created ->
                created.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(path))))
                created.prepare()
                boundPlayers[path] = created
            }

            player.repeatMode = repeatMode
            if (path == activePath) {
                player.setPlaybackSpeed(playbackSpeed)
                if (shouldPlayActive && player.playbackState == Player.STATE_ENDED) {
                    player.seekTo(0L)
                }
                player.playWhenReady = shouldPlayActive
            } else {
                player.setPlaybackSpeed(1f)
                player.playWhenReady = false
                if (player.currentPosition > 0L) {
                    player.seekTo(0L)
                }
            }
        }
    }

    fun getBoundPlayer(path: String): ExoPlayer? = boundPlayers[path]

    fun pauseAll() {
        boundPlayers.values.forEach { it.playWhenReady = false }
    }

    fun evict(path: String): Long {
        val player = boundPlayers.remove(path) ?: return 0L
        val pos = player.currentPosition.coerceAtLeast(0L)
        player.playWhenReady = false
        player.clearVideoSurface()
        player.stop()
        player.clearMediaItems()
        idlePlayers.addLast(player)
        return pos
    }

    fun releaseAll() {
        released = true
        boundPlayers.values.forEach { runCatching { it.release() } }
        boundPlayers.clear()
        while (idlePlayers.isNotEmpty()) {
            runCatching { idlePlayers.removeFirst().release() }
        }
    }

    fun reopenIfNeeded() {
        released = false
    }

    @OptIn(UnstableApi::class)
    private fun acquireOrCreatePlayer(): ExoPlayer {
        if (idlePlayers.isNotEmpty()) {
            return idlePlayers.removeFirst()
        }
        val renderersFactory = NextRenderersFactory(context.applicationContext)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(1_500, 8_000, 250, 500)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        return ExoPlayer.Builder(context.applicationContext, renderersFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttrs, true)
            .setHandleAudioBecomingNoisy(true)
            .experimentalSetDynamicSchedulingEnabled(true)
            .build()
    }

    companion object {
        const val MAX_PLAYERS = 3
    }
}
