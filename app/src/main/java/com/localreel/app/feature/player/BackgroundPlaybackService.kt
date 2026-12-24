package com.localreel.app.feature.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.MediaMetadataRetriever
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import com.localreel.app.LocalReelApp
import com.localreel.app.MainActivity
import com.localreel.app.R
import com.localreel.app.core.util.Formatters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class BackgroundPlaybackService : Service() {

    private var mediaSession: MediaSession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var artJob: Job? = null
    private var cachedArtPath: String? = null
    private var cachedArtBitmap: Bitmap? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        ensureChannel()
        val app = application as LocalReelApp
        mediaSession = MediaSession(this, "LocalReelSession").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { app.toggleActivePlayPause(true); updateNotification() }
                override fun onPause() { app.toggleActivePlayPause(false); updateNotification() }
                override fun onSkipToNext() { app.skipActiveQueue(1); updateNotification() }
                override fun onSkipToPrevious() { app.skipActiveQueue(-1); updateNotification() }
                override fun onSeekTo(pos: Long) { app.seekActiveTo(pos); updateNotification() }
                override fun onCustomAction(action: String, extras: Bundle?) {
                    when (action) {
                        CUSTOM_ACTION_TOGGLE_LOOP -> { app.toggleLoopMode(); updateNotification() }
                        CUSTOM_ACTION_STOP -> stopPlaybackAndSelf(app)
                    }
                }
                override fun onStop() { stopPlaybackAndSelf(app) }
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as LocalReelApp
        if (app.currentPlayingVideo.value == null && intent?.action != ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> { app.toggleActivePlayPause(); updateNotification() }
            ACTION_NEXT -> { app.skipActiveQueue(1); updateNotification() }
            ACTION_PREV -> { app.skipActiveQueue(-1); updateNotification() }
            ACTION_TOGGLE_LOOP -> { app.toggleLoopMode(); updateNotification() }
            ACTION_STOP -> { stopPlaybackAndSelf(app); return START_NOT_STICKY }
            else -> updateNotification()
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val app = application as LocalReelApp
        if (!app.isActivePlaying.value || app.currentPlayingVideo.value == null) {
            stopPlaybackAndSelf(app)
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        artJob?.cancel()
        serviceScope.cancel()
        cachedArtBitmap = null
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun stopPlaybackAndSelf(app: LocalReelApp) {
        app.stopBackgroundPlayback()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    fun updateNotification() {
        val app = application as LocalReelApp
        val video = app.currentPlayingVideo.value
        val path = video?.path
        val player = path?.let { app.playerPool.getBoundPlayer(it) }
        val playing = if (player != null) {
            player.playWhenReady && player.playbackState != Player.STATE_ENDED
        } else {
            app.isActivePlaying.value
        }
        val loopEnabled = app.prefs.loopVideo.value
        val title = video?.displayName ?: "LocalReel"
        val subtitle = video?.parentName ?: "Background playback"

        val liveDur = player?.duration?.takeIf { it > 0L } ?: video?.durationMs?.takeIf { it > 0L } ?: -1L
        val rawPos = player?.currentPosition?.coerceAtLeast(0L) ?: 0L
        val pos = if (liveDur > 0L) rawPos.coerceAtMost(liveDur) else rawPos
        val buffered = player?.bufferedPosition?.coerceAtLeast(pos) ?: pos
        val speed = if (playing) (player?.playbackParameters?.speed ?: 1f) else 0f

        if (path != null && path != cachedArtPath) {
            cachedArtPath = path
            cachedArtBitmap = null
            loadArtworkAsync(path)
        }

        val metaBuilder = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, subtitle)
        if (liveDur > 0L) metaBuilder.putLong(MediaMetadata.METADATA_KEY_DURATION, liveDur)
        cachedArtBitmap?.let { metaBuilder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) }
        mediaSession?.setMetadata(metaBuilder.build())

        val loopIconRes = if (loopEnabled) R.drawable.ic_notif_repeat_one else R.drawable.ic_notif_repeat_off
        val loopLabel = if (loopEnabled) "Loop: On" else "Loop: Off"
        val pbState = when {
            playing && player?.playbackState == Player.STATE_BUFFERING -> PlaybackState.STATE_BUFFERING
            playing -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }

        val actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SEEK_TO or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_STOP

        mediaSession?.setPlaybackState(
            PlaybackState.Builder()
                .setActions(actions)
                .setState(pbState, pos, speed)
                .setBufferedPosition(buffered)
                .addCustomAction(
                    PlaybackState.CustomAction.Builder(CUSTOM_ACTION_TOGGLE_LOOP, loopLabel, loopIconRes).build()
                )
                .addCustomAction(
                    PlaybackState.CustomAction.Builder(CUSTOM_ACTION_STOP, "Stop", R.drawable.ic_notif_close).build()
                )
                .build()
        )

        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).putExtra(EXTRA_OPEN_PLAYER, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_play)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(openIntent)
            .setOngoing(playing)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_notif_prev), "Prev", serviceActionIntent(ACTION_PREV, 1)).build())
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, if (playing) R.drawable.ic_notif_pause else R.drawable.ic_notif_play), if (playing) "Pause" else "Play", serviceActionIntent(ACTION_PLAY_PAUSE, 2)).build())
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_notif_next), "Next", serviceActionIntent(ACTION_NEXT, 3)).build())
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, loopIconRes), loopLabel, serviceActionIntent(ACTION_TOGGLE_LOOP, 4)).build())
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_notif_close), "Stop", serviceActionIntent(ACTION_STOP, 5)).build())
            .setStyle(Notification.MediaStyle().setMediaSession(mediaSession?.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun loadArtworkAsync(path: String) {
        artJob?.cancel()
        artJob = serviceScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                val r = MediaMetadataRetriever()
                try {
                    if (path.startsWith("content://")) r.setDataSource(this@BackgroundPlaybackService, Uri.parse(path))
                    else r.setDataSource(path)
                    val embedded = r.embeddedPicture
                    if (embedded != null && embedded.isNotEmpty()) {
                        decodeScaledArt(embedded, 256)
                    } else if (!Formatters.isAudioOnly(path)) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                            r.getScaledFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 256, 256)
                        } else {
                            r.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { raw ->
                                Bitmap.createScaledBitmap(raw, 256, 256, true).also { if (it !== raw) raw.recycle() }
                            }
                        }
                    } else null
                } catch (_: Throwable) { null } finally { runCatching { r.release() } }
            }
            if (bmp != null && cachedArtPath == path) {
                cachedArtBitmap = bmp
                updateNotification()
            }
        }
    }

    private fun decodeScaledArt(bytes: ByteArray, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > maxDim * 2 || bounds.outHeight / sample > maxDim * 2) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun serviceActionIntent(action: String, code: Int): PendingIntent = PendingIntent.getService(
        this, code, Intent(this, BackgroundPlaybackService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun ensureChannel() {
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Background Playback", NotificationManager.IMPORTANCE_LOW).apply {
                    setShowBadge(false)
                }
            )
        }
    }

    companion object {
        @Volatile private var activeInstance: BackgroundPlaybackService? = null

        const val CHANNEL_ID = "localreel_bg_playback"
        const val NOTIFICATION_ID = 7001
        const val EXTRA_OPEN_PLAYER = "open_player"
        const val ACTION_UPDATE = "com.localreel.app.action.UPDATE"
        const val ACTION_PLAY_PAUSE = "com.localreel.app.action.PLAY_PAUSE"
        const val ACTION_NEXT = "com.localreel.app.action.NEXT"
        const val ACTION_PREV = "com.localreel.app.action.PREV"
        const val ACTION_TOGGLE_LOOP = "com.localreel.app.action.TOGGLE_LOOP"
        const val ACTION_STOP = "com.localreel.app.action.STOP"
        const val CUSTOM_ACTION_TOGGLE_LOOP = "com.localreel.app.custom.TOGGLE_LOOP"
        const val CUSTOM_ACTION_STOP = "com.localreel.app.custom.STOP"

        fun startOrUpdate(context: Context) {
            val running = activeInstance
            if (running != null) { running.updateNotification(); return }
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, BackgroundPlaybackService::class.java).setAction(ACTION_UPDATE))
            }
        }

        fun syncIfRunning() { activeInstance?.updateNotification() }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, BackgroundPlaybackService::class.java)) }
        }
    }
}
