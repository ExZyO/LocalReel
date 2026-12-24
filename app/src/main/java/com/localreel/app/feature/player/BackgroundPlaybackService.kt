package com.localreel.app.feature.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.localreel.app.LocalReelApp
import com.localreel.app.MainActivity

class BackgroundPlaybackService : Service() {

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        val app = application as LocalReelApp
        mediaSession = MediaSession(this, "LocalReelSession").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { app.toggleActivePlayPause(true); updateNotification() }
                override fun onPause() { app.toggleActivePlayPause(false); updateNotification() }
                override fun onSkipToNext() { app.skipActiveQueue(1); updateNotification() }
                override fun onSkipToPrevious() { app.skipActiveQueue(-1); updateNotification() }
                override fun onStop() { app.stopBackgroundPlayback(); stopSelf() }
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as LocalReelApp
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> {
                app.toggleActivePlayPause()
                updateNotification()
            }
            ACTION_NEXT -> {
                app.skipActiveQueue(1)
                updateNotification()
            }
            ACTION_PREV -> {
                app.skipActiveQueue(-1)
                updateNotification()
            }
            ACTION_STOP -> {
                app.stopBackgroundPlayback()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> updateNotification()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun updateNotification() {
        val app = application as LocalReelApp
        val video = app.currentPlayingVideo.value
        val playing = app.isActivePlaying.value
        val title = video?.displayName ?: "LocalReel"
        val subtitle = video?.parentName ?: "Background playback"

        mediaSession?.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, subtitle)
                .build()
        )
        mediaSession?.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or
                        PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP
                )
                .setState(
                    if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                    1f
                )
                .build()
        )

        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).putExtra(EXTRA_OPEN_PLAYER, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val prevAction = Notification.Action.Builder(
            android.R.drawable.ic_media_previous, "Previous", serviceActionIntent(ACTION_PREV, 1)
        ).build()
        val playPauseAction = Notification.Action.Builder(
            if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
            if (playing) "Pause" else "Play",
            serviceActionIntent(ACTION_PLAY_PAUSE, 2)
        ).build()
        val nextAction = Notification.Action.Builder(
            android.R.drawable.ic_media_next, "Next", serviceActionIntent(ACTION_NEXT, 3)
        ).build()
        val stopAction = Notification.Action.Builder(
            android.R.drawable.ic_menu_close_clear_cancel, "Stop", serviceActionIntent(ACTION_STOP, 4)
        ).build()

        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(openIntent)
            .setOngoing(playing)
            .addAction(prevAction)
            .addAction(playPauseAction)
            .addAction(nextAction)
            .addAction(stopAction)
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(mediaSession?.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun serviceActionIntent(action: String, code: Int): PendingIntent =
        PendingIntent.getService(
            this, code,
            Intent(this, BackgroundPlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun ensureChannel() {
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Background Playback", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Controls for LocalReel background media playback"
                    setShowBadge(false)
                }
            )
        }
    }

    companion object {
        const val CHANNEL_ID = "localreel_bg_playback"
        const val NOTIFICATION_ID = 7001
        const val EXTRA_OPEN_PLAYER = "open_player"
        const val ACTION_UPDATE = "com.localreel.app.action.UPDATE"
        const val ACTION_PLAY_PAUSE = "com.localreel.app.action.PLAY_PAUSE"
        const val ACTION_NEXT = "com.localreel.app.action.NEXT"
        const val ACTION_PREV = "com.localreel.app.action.PREV"
        const val ACTION_STOP = "com.localreel.app.action.STOP"

        fun startOrUpdate(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, BackgroundPlaybackService::class.java).setAction(ACTION_UPDATE)
                )
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, BackgroundPlaybackService::class.java)) }
        }
    }
}
