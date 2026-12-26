package com.localreel.app.feature.player

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.LruCache
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.localreel.app.LocalReelApp
import com.localreel.app.MainActivity
import com.localreel.app.R
import com.localreel.app.core.util.Formatters
import com.localreel.app.core.util.StorageAccess
import com.localreel.app.core.util.VaultCrypto
import com.localreel.app.core.util.VaultMediaDataSource
import com.localreel.app.feature.media.YouTubeStreamEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList

/**
 * First-class Media3 MediaSessionService with live MediaController integration:
 * - Accurate queue-boundary COMMAND_SEEK_TO_NEXT / COMMAND_SEEK_TO_PREVIOUS reporting
 * - Zero-flicker Player.Listener metadata & command notifications
 * - Supports local, encrypted Vault (.lrv), embedded audio art, and YouTube thumbnails
 */
@OptIn(UnstableApi::class)
class BackgroundPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var idlePlayer: ExoPlayer? = null
    private var lastBoundExo: ExoPlayer? = null
    private var activeForwarder: QueueForwardingPlayer? = null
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
                val trusted = controller.packageName == packageName ||
                    controller.packageName == "com.android.systemui" ||
                    controller.uid == android.os.Process.SYSTEM_UID
                val cmdsBuilder = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                if (trusted) cmdsBuilder.add(CMD_TOGGLE_LOOP).add(CMD_STOP)
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(cmdsBuilder.build())
                    .build()
            }

            override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
                val trusted = controller.packageName == packageName ||
                    controller.packageName == "com.android.systemui" ||
                    controller.uid == android.os.Process.SYSTEM_UID
                if (!trusted) return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_PERMISSION_DENIED))
                when (customCommand.customAction) {
                    ACTION_TOGGLE_LOOP -> { app.toggleLoopMode(); syncSession() }
                    ACTION_STOP -> { app.stopBackgroundPlayback(); stopSelf() }
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
        }

        val forwarder = QueueForwardingPlayer(app, initialExo).also { activeForwarder = it }
        mediaSession = MediaSession.Builder(this, forwarder)
            .setId("LocalReelMedia3Session")
            .setSessionActivity(openIntent)
            .setCallback(callback)
            .setMediaButtonPreferences(buildCustomButtons(app.prefs.loopVideo.value))
            .build()

        syncSession()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val app = application as LocalReelApp
        if (app.currentPlayingVideo.value == null) { stopSelf(); return START_NOT_STICKY }
        syncSession()
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val app = application as LocalReelApp
        if (!app.isActivePlaying.value || app.currentPlayingVideo.value == null) {
            app.stopBackgroundPlayback(); stopSelf()
        }
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        artJob?.cancel(); serviceScope.cancel()
        mediaSession?.release(); mediaSession = null
        idlePlayer?.release(); idlePlayer = null
        activeForwarder = null; lastBoundExo = null
        super.onDestroy()
    }

    fun syncSession() {
        val session = mediaSession ?: return
        val app = application as LocalReelApp
        val activeExo = resolveActiveExo(app)
        if (activeExo != null && activeExo !== lastBoundExo) {
            lastBoundExo = activeExo
            val nextForwarder = QueueForwardingPlayer(app, activeExo)
            activeForwarder = nextForwarder
            session.player = nextForwarder
            // Release fallback idle player as soon as a real pooled player binds.
            idlePlayer?.let { idle ->
                if (idle !== activeExo) {
                    runCatching { idle.release() }
                    idlePlayer = null
                }
            }
        }
        val video = app.currentPlayingVideo.value
        val isVault = app.activeSession.value?.fromVault == true || (video != null && StorageAccess.isVaultPath(video.path))
        if (isVault) {
            artJob?.cancel()
            cachedArtPath = video?.path
            cachedArtBytes = null
            activeForwarder?.notifySessionChanged()
        } else if (video != null && video.path != cachedArtPath) {
            cachedArtPath = video.path
            val hit = artworkCache.get(video.path)
            cachedArtBytes = hit
            activeForwarder?.notifySessionChanged()
            if (hit == null) loadArtworkAsync(video.path, video.thumbKey)
        } else {
            activeForwarder?.notifySessionChanged()
        }
        session.setMediaButtonPreferences(buildCustomButtons(app.prefs.loopVideo.value))
    }

    fun detachReleasedPlayers() {
        val session = mediaSession ?: return
        val app = application as LocalReelApp
        val fallback = idlePlayer ?: ExoPlayer.Builder(this).build().also { idlePlayer = it }
        if (lastBoundExo !== fallback) {
            lastBoundExo = fallback
            val nextForwarder = QueueForwardingPlayer(app, fallback)
            activeForwarder = nextForwarder
            session.player = nextForwarder
        }
    }

    private fun resolveActiveExo(app: LocalReelApp): ExoPlayer? =
        app.currentPlayingVideo.value?.path?.let { app.playerPoolIfCreated?.getBoundPlayer(it) }

    private fun buildCustomButtons(loopEnabled: Boolean): List<CommandButton> = listOf(
        CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setCustomIconResId(if (loopEnabled) R.drawable.ic_notif_repeat_one else R.drawable.ic_notif_repeat_off)
            .setDisplayName(if (loopEnabled) "Loop: On" else "Loop: Off")
            .setSessionCommand(CMD_TOGGLE_LOOP).build(),
        CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setCustomIconResId(R.drawable.ic_notif_close)
            .setDisplayName("Stop").setSessionCommand(CMD_STOP).build()
    )

    private fun loadArtworkAsync(path: String, thumbKey: String) {
        artJob?.cancel()
        artJob = serviceScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                if (StorageAccess.isVaultPath(path)) return@withContext null
                if (thumbKey.startsWith("https://")) {
                    return@withContext runCatching {
                        val c = (URL(thumbKey).openConnection() as HttpURLConnection).apply { connectTimeout = 6_000; readTimeout = 6_000 }
                        try {
                            c.inputStream.use { input ->
                                val out = ByteArrayOutputStream()
                                val buf = ByteArray(8 * 1024)
                                var total = 0
                                while (true) {
                                    val n = input.read(buf); if (n <= 0) break
                                    total += n
                                    if (total > MAX_ARTWORK_BYTES) return@use null
                                    out.write(buf, 0, n)
                                }
                                out.toByteArray()
                            }
                        } finally { c.disconnect() }
                    }.getOrNull()
                }
                if (YouTubeStreamEngine.isYouTubePath(path) || path.startsWith("net://")) return@withContext null
                val r = MediaMetadataRetriever()
                try {
                    if (path.startsWith("content://")) r.setDataSource(this@BackgroundPlaybackService, Uri.parse(path))
                    else r.setDataSource(path)
                    val embedded = r.embeddedPicture
                    if (embedded != null && embedded.isNotEmpty()) {
                        if (embedded.size <= MAX_ARTWORK_BYTES) return@withContext embedded
                        val decoded = android.graphics.BitmapFactory.decodeByteArray(embedded, 0, embedded.size)
                        if (decoded != null) {
                            try {
                                val scaled = Bitmap.createScaledBitmap(decoded, 256, 256, true)
                                try {
                                    return@withContext ByteArrayOutputStream().use { bos -> scaled.compress(Bitmap.CompressFormat.JPEG, 80, bos); bos.toByteArray() }
                                } finally { if (scaled !== decoded) scaled.recycle() }
                            } finally { decoded.recycle() }
                        }
                    }
                    if (!Formatters.isAudioOnly(path)) {
                        val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) r.getScaledFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 256, 256)
                        else r.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        bmp?.let { b ->
                            try { ByteArrayOutputStream().use { bos -> b.compress(Bitmap.CompressFormat.JPEG, 82, bos); bos.toByteArray() } }
                            finally { b.recycle() }
                        }
                    } else null
                } catch (_: Throwable) { null } finally { runCatching { r.release() } }
            }
            if (bytes != null) {
                artworkCache.put(path, bytes)
                if (cachedArtPath == path) {
                    cachedArtBytes = bytes
                    activeForwarder?.notifySessionChanged()
                }
            }
        }
    }

    private inner class QueueForwardingPlayer(private val app: LocalReelApp, wrapped: ExoPlayer) : ForwardingPlayer(wrapped) {
        private val listeners = CopyOnWriteArrayList<Player.Listener>()

        override fun addListener(listener: Player.Listener) { listeners.addIfAbsent(listener); super.addListener(listener) }
        override fun removeListener(listener: Player.Listener) { listeners.remove(listener); super.removeListener(listener) }

        fun notifySessionChanged() {
            val meta = mediaMetadata; val cmds = availableCommands
            listeners.forEach {
                runCatching { it.onMediaMetadataChanged(meta) }
                runCatching { it.onAvailableCommandsChanged(cmds) }
            }
        }

        override fun hasNextMediaItem(): Boolean {
            val req = app.activeSession.value ?: return false
            return req.startIndex < req.videos.lastIndex
        }

        override fun hasPreviousMediaItem(): Boolean {
            val req = app.activeSession.value ?: return false
            return req.startIndex > 0
        }

        override fun getAvailableCommands(): Player.Commands =
            super.getAvailableCommands().buildUpon().apply {
                if (hasNextMediaItem()) { add(Player.COMMAND_SEEK_TO_NEXT); add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM) }
                else { remove(Player.COMMAND_SEEK_TO_NEXT); remove(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM) }
                if (hasPreviousMediaItem()) { add(Player.COMMAND_SEEK_TO_PREVIOUS); add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM) }
                else { remove(Player.COMMAND_SEEK_TO_PREVIOUS); remove(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM) }
                add(Player.COMMAND_GET_CURRENT_MEDIA_ITEM); add(Player.COMMAND_GET_METADATA)
            }.build()

        override fun getMediaMetadata(): MediaMetadata {
            val v = app.currentPlayingVideo.value
            val isVault = app.activeSession.value?.fromVault == true || (v != null && StorageAccess.isVaultPath(v.path))
            val builder = if (isVault) {
                MediaMetadata.Builder().setTitle("Private Media").setArtist("LocalReel")
            } else {
                MediaMetadata.Builder().setTitle(v?.displayName ?: "LocalReel").setArtist(v?.parentName ?: "LocalReel").also { b ->
                    cachedArtBytes?.let { b.setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) }
                }
            }
            return builder.build()
        }

        override fun play() { app.toggleActivePlayPause(true) }
        override fun pause() { app.toggleActivePlayPause(false) }
        override fun seekToNext() { if (hasNextMediaItem()) app.skipActiveQueue(1) }
        override fun seekToPrevious() { if (hasPreviousMediaItem()) app.skipActiveQueue(-1) }
        override fun seekToNextMediaItem() { seekToNext() }
        override fun seekToPreviousMediaItem() { seekToPrevious() }
    }

    companion object {
        @Volatile private var activeInstance: BackgroundPlaybackService? = null
        @Volatile private var controllerFuture: ListenableFuture<MediaController>? = null
        const val EXTRA_OPEN_PLAYER = "open_player"
        private const val ACTION_TOGGLE_LOOP = "com.localreel.app.session.TOGGLE_LOOP"
        private const val ACTION_STOP = "com.localreel.app.session.STOP"
        private const val MAX_ARTWORK_BYTES = 512 * 1024
        private val artworkCache = object : LruCache<String, ByteArray>(4 * 1024 * 1024) {
            override fun sizeOf(key: String, value: ByteArray): Int = value.size.coerceAtLeast(1)
        }
        fun clearArtworkCache() { artworkCache.evictAll() }
        private val CMD_TOGGLE_LOOP = SessionCommand(ACTION_TOGGLE_LOOP, Bundle.EMPTY)
        private val CMD_STOP = SessionCommand(ACTION_STOP, Bundle.EMPTY)

        private fun connectedController(): MediaController? {
            val f = controllerFuture ?: return null
            if (!f.isDone) return null
            if (f.isCancelled) { controllerFuture = null; return null }
            return runCatching { f.get() }.onFailure { controllerFuture = null }.getOrNull()
        }

        fun startOrUpdate(context: Context) {
            val appCtx = context.applicationContext
            val existingFuture = controllerFuture
            if (existingFuture == null || existingFuture.isCancelled) {
                val token = SessionToken(appCtx, ComponentName(appCtx, BackgroundPlaybackService::class.java))
                controllerFuture = MediaController.Builder(appCtx, token).buildAsync()
            }
            val running = activeInstance
            if (running != null) { running.syncSession(); return }
            runCatching { appCtx.startService(Intent(appCtx, BackgroundPlaybackService::class.java)) }
        }

        fun onPlayerPoolReleased() {
            activeInstance?.detachReleasedPlayers()
        }

        fun dispatchPlayPause(app: LocalReelApp) {
            val ctrl = connectedController()
            if (ctrl != null) { if (ctrl.isPlaying) ctrl.pause() else ctrl.play() } else app.toggleActivePlayPause()
        }

        fun dispatchSkip(app: LocalReelApp, delta: Int) {
            val ctrl = connectedController()
            when {
                ctrl != null && delta > 0 && ctrl.hasNextMediaItem() -> ctrl.seekToNext()
                ctrl != null && delta < 0 && ctrl.hasPreviousMediaItem() -> ctrl.seekToPrevious()
                else -> app.skipActiveQueue(delta)
            }
        }

        fun syncIfRunning() { activeInstance?.syncSession() }

        fun stop(context: Context) {
            controllerFuture?.let { MediaController.releaseFuture(it) }
            controllerFuture = null
            runCatching { context.applicationContext.stopService(Intent(context.applicationContext, BackgroundPlaybackService::class.java)) }
        }
    }
}
