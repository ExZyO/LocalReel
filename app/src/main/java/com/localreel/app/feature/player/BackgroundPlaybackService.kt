package com.localreel.app.feature.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.localreel.app.LocalReelApp
import com.localreel.app.MainActivity
import com.localreel.app.R
import com.localreel.app.core.util.Formatters
import com.localreel.app.feature.media.YouTubeStreamEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * First-class Media3 MediaSessionService wrapping the active pooled ExoPlayer via ForwardingPlayer.
 * Delivers native Android 13+/One UI scrubbing seekbar, lockscreen & Bluetooth AVRCP controls,
 * Prev/Next queue navigation, embedded/video/YouTube artwork, and Loop + Stop CommandButtons.
 */
@OptIn(UnstableApi::class)
class BackgroundPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var idlePlayer: ExoPlayer? = null
    private var lastBoundExo: ExoPlayer? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var artJob: Job? = null
    private var cachedArtPath: String? = null
    private var cachedArtBytes: ByteArray? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        val app = application as LocalReelApp
        val initialExo = resolveActiveExo(app) ?: ExoPlayer.Builder(this).build().also { idlePlayer = it }
        lastBoundExo = initialExo

        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).putExtra(EXTRA_OPEN_PLAYER, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val callback = object : MediaSession.Callback {
            override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                val cmds = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                    .add(CMD_TOGGLE_LOOP)
                    .add(CMD_STOP)
                    .build()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(cmds)
                    .build()
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle
            ): ListenableFuture<SessionResult> {
                when (customCommand.customAction) {
                    ACTION_TOGGLE_LOOP -> { app.toggleLoopMode(); syncSession() }
                    ACTION_STOP -> { app.stopBackgroundPlayback(); stopSelf() }
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
        }

        mediaSession = MediaSession.Builder(this, QueueForwardingPlayer(app, initialExo))
            .setId("LocalReelMedia3Session")
            .setSessionActivity(openIntent)
            .setCallback(callback)
            .setCustomLayout(buildCustomButtons(app.prefs.loopVideo.value))
            .build()

        syncSession()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val app = application as LocalReelApp
        if (app.currentPlayingVideo.value == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        syncSession()
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val app = application as LocalReelApp
        if (!app.isActivePlaying.value || app.currentPlayingVideo.value == null) {
            app.stopBackgroundPlayback()
            stopSelf()
        }
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        artJob?.cancel(); serviceScope.cancel()
        mediaSession?.release(); mediaSession = null
        idlePlayer?.release(); idlePlayer = null
        lastBoundExo = null
        super.onDestroy()
    }

    fun syncSession() {
        val session = mediaSession ?: return
        val app = application as LocalReelApp
        val activeExo = resolveActiveExo(app)
        if (activeExo != null && activeExo !== lastBoundExo) {
            lastBoundExo = activeExo
            session.player = QueueForwardingPlayer(app, activeExo)
        }
        val video = app.currentPlayingVideo.value
        if (video != null && video.path != cachedArtPath) {
            cachedArtPath = video.path
            cachedArtBytes = null
            loadArtworkAsync(video.path, video.thumbKey)
        }
        session.setCustomLayout(buildCustomButtons(app.prefs.loopVideo.value))
    }

    private fun resolveActiveExo(app: LocalReelApp): ExoPlayer? =
        app.currentPlayingVideo.value?.path?.let { app.playerPool.getBoundPlayer(it) }

    private fun buildCustomButtons(loopEnabled: Boolean): List<CommandButton> {
        val loopBtn = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setCustomIconResId(if (loopEnabled) R.drawable.ic_notif_repeat_one else R.drawable.ic_notif_repeat_off)
            .setDisplayName(if (loopEnabled) "Loop: On" else "Loop: Off")
            .setSessionCommand(CMD_TOGGLE_LOOP)
            .build()
        val stopBtn = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setCustomIconResId(R.drawable.ic_notif_close)
            .setDisplayName("Stop")
            .setSessionCommand(CMD_STOP)
            .build()
        return listOf(loopBtn, stopBtn)
    }

    private fun loadArtworkAsync(path: String, thumbKey: String) {
        artJob?.cancel()
        artJob = serviceScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                if (thumbKey.startsWith("https://") || thumbKey.startsWith("http://")) {
                    return@withContext runCatching {
                        val c = (URL(thumbKey).openConnection() as HttpURLConnection).apply { connectTimeout = 6_000; readTimeout = 6_000 }
                        try { c.inputStream.use { it.readBytes() } } finally { c.disconnect() }
                    }.getOrNull()
                }
                if (YouTubeStreamEngine.isYouTubePath(path)) return@withContext null
                val r = MediaMetadataRetriever()
                try {
                    if (path.startsWith("content://")) r.setDataSource(this@BackgroundPlaybackService, Uri.parse(path)) else r.setDataSource(path)
                    val embedded = r.embeddedPicture
                    if (embedded != null && embedded.isNotEmpty()) return@withContext embedded
                    if (!Formatters.isAudioOnly(path)) {
                        val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) r.getScaledFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 256, 256)
                        else r.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        bmp?.let { b ->
                            ByteArrayOutputStream().use { bos -> b.compress(Bitmap.CompressFormat.JPEG, 82, bos); bos.toByteArray() }
                        }
                    } else null
                } catch (_: Throwable) { null } finally { runCatching { r.release() } }
            }
            if (bytes != null && cachedArtPath == path) {
                cachedArtBytes = bytes
                // Trigger metadata refresh on active MediaSession
                mediaSession?.let { s ->
                    val app = application as LocalReelApp
                    resolveActiveExo(app)?.let { s.player = QueueForwardingPlayer(app, it) }
                }
            }
        }
    }

    private inner class QueueForwardingPlayer(
        private val app: LocalReelApp,
        wrapped: ExoPlayer
    ) : ForwardingPlayer(wrapped) {

        override fun getAvailableCommands(): Player.Commands =
            super.getAvailableCommands().buildUpon()
                .add(Player.COMMAND_SEEK_TO_NEXT)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                .add(Player.COMMAND_GET_CURRENT_MEDIA_ITEM)
                .add(Player.COMMAND_GET_METADATA)
                .build()

        override fun getMediaMetadata(): MediaMetadata {
            val v = app.currentPlayingVideo.value
            val builder = MediaMetadata.Builder()
                .setTitle(v?.displayName ?: "LocalReel")
                .setArtist(v?.parentName ?: "LocalReel")
            cachedArtBytes?.let { builder.setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) }
            return builder.build()
        }

        override fun play() { app.toggleActivePlayPause(true) }
        override fun pause() { app.toggleActivePlayPause(false) }
        override fun seekToNext() { app.skipActiveQueue(1) }
        override fun seekToPrevious() { app.skipActiveQueue(-1) }
        override fun seekToNextMediaItem() { app.skipActiveQueue(1) }
        override fun seekToPreviousMediaItem() { app.skipActiveQueue(-1) }
        override fun hasNextMediaItem(): Boolean = true
        override fun hasPreviousMediaItem(): Boolean = true
    }

    companion object {
        @Volatile private var activeInstance: BackgroundPlaybackService? = null
        const val EXTRA_OPEN_PLAYER = "open_player"
        private const val ACTION_TOGGLE_LOOP = "com.localreel.app.session.TOGGLE_LOOP"
        private const val ACTION_STOP = "com.localreel.app.session.STOP"
        private val CMD_TOGGLE_LOOP = SessionCommand(ACTION_TOGGLE_LOOP, Bundle.EMPTY)
        private val CMD_STOP = SessionCommand(ACTION_STOP, Bundle.EMPTY)

        fun startOrUpdate(context: Context) {
            val running = activeInstance
            if (running != null) { running.syncSession(); return }
            runCatching { ContextCompat.startForegroundService(context, Intent(context, BackgroundPlaybackService::class.java)) }
        }
        fun syncIfRunning() { activeInstance?.syncSession() }
        fun stop(context: Context) { runCatching { context.stopService(Intent(context, BackgroundPlaybackService::class.java)) } }
    }
}
