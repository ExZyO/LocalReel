package com.localreel.app

import android.app.Application
import androidx.media3.common.Player
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.video.VideoFrameDecoder
import com.localreel.app.core.model.FeedLaunchRequest
import com.localreel.app.core.model.GitHubReleaseInfo
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.util.AudioOutputMonitor
import com.localreel.app.core.util.StorageAccess
import com.localreel.app.core.util.UpdateManager
import com.localreel.app.data.db.LocalReelDatabase
import com.localreel.app.data.prefs.AppPrefs
import com.localreel.app.data.scanner.TrashVaultRepository
import com.localreel.app.data.scanner.VideoRepository
import com.localreel.app.data.scanner.VideoScanner
import com.localreel.app.feature.player.BackgroundPlaybackService
import com.localreel.app.feature.player.ReelPlayerPool
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

class LocalReelApp : Application(), SingletonImageLoader.Factory {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val prefs: AppPrefs by lazy { AppPrefs(this) }
    val audioOutputMonitor: AudioOutputMonitor by lazy { AudioOutputMonitor(this) }
    val database: LocalReelDatabase by lazy { LocalReelDatabase.get(this) }
    val repository: VideoRepository by lazy {
        VideoRepository(this, database.videoDao(), database.bookmarkDao(), VideoScanner(database.videoDao()))
    }
    val trashVault: TrashVaultRepository by lazy {
        TrashVaultRepository(this, database.videoDao(), database.bookmarkDao(), database.trashDao(), database.vaultDao())
    }
    val playerPool: ReelPlayerPool by lazy {
        ReelPlayerPool(this).apply {
            onActivePlaybackEnded = { handleActiveTrackEnded() }
            onActiveStateEvent = { handleActivePlayerStateChanged() }
        }
    }

    private val _activeSession = MutableStateFlow<FeedLaunchRequest?>(null)
    val activeSession: StateFlow<FeedLaunchRequest?> = _activeSession.asStateFlow()

    private val _currentPlayingVideo = MutableStateFlow<VideoItem?>(null)
    val currentPlayingVideo: StateFlow<VideoItem?> = _currentPlayingVideo.asStateFlow()

    private val _isActivePlaying = MutableStateFlow(false)
    val isActivePlaying: StateFlow<Boolean> = _isActivePlaying.asStateFlow()

    private val _externalSkipToken = MutableStateFlow(0)
    val externalSkipToken: StateFlow<Int> = _externalSkipToken.asStateFlow()

    private val _externalPlayToggleToken = MutableStateFlow(0)
    val externalPlayToggleToken: StateFlow<Int> = _externalPlayToggleToken.asStateFlow()

    private val _availableUpdate = MutableStateFlow<GitHubReleaseInfo?>(null)
    val availableUpdate: StateFlow<GitHubReleaseInfo?> = _availableUpdate.asStateFlow()
    private var updateCheckedOnce = false

    @Volatile var isFeedForeground: Boolean = false
    @Volatile var activePlaybackSpeed: Float = 1f

    fun checkForUpdateSilently() {
        if (updateCheckedOnce) return
        updateCheckedOnce = true
        appScope.launch {
            val installed = StorageAccess.getInstalledVersion(this@LocalReelApp)
            UpdateManager.fetchLatestRelease(prefs.githubRepo.value).onSuccess { rel ->
                if (UpdateManager.isNewerTag(rel.tagName, installed)) _availableUpdate.value = rel
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            audioOutputMonitor.routeState.collect { state -> prefs.onAudioRouteChanged(state.route) }
        }
    }

    fun updateActiveSession(request: FeedLaunchRequest, video: VideoItem?, playing: Boolean) {
        _activeSession.value = request
        _currentPlayingVideo.value = video
        _isActivePlaying.value = playing
    }

    fun toggleActivePlayPause(forcePlay: Boolean? = null) {
        val path = _currentPlayingVideo.value?.path ?: return
        val player = playerPool.getBoundPlayer(path) ?: return
        val next = forcePlay ?: !player.playWhenReady
        if (next && player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
        player.playWhenReady = next
        _isActivePlaying.value = next
        _externalPlayToggleToken.value++
        BackgroundPlaybackService.syncIfRunning()
    }

    fun seekActiveTo(positionMs: Long) {
        val path = _currentPlayingVideo.value?.path ?: return
        playerPool.seekPrecision(path, positionMs, exactFrame = false)
        BackgroundPlaybackService.syncIfRunning()
    }

    fun toggleLoopMode() {
        val next = !prefs.loopVideo.value
        prefs.setLoopVideo(next)
        playerPool.setRepeatModeAll(next)
        BackgroundPlaybackService.syncIfRunning()
    }

    fun skipActiveQueue(delta: Int): Boolean {
        val req = _activeSession.value ?: return false
        if (req.videos.isEmpty()) return false
        val nextIdx = (req.startIndex + delta).coerceIn(0, req.videos.lastIndex)
        if (nextIdx == req.startIndex && delta != 0) return false
        val nextVideo = req.videos[nextIdx]
        _activeSession.value = req.copy(startIndex = nextIdx)
        _currentPlayingVideo.value = nextVideo
        _externalSkipToken.value++
        val window = buildSet {
            if (nextIdx - 1 in req.videos.indices) add(req.videos[nextIdx - 1].path)
            add(nextVideo.path)
            if (nextIdx + 1 in req.videos.indices) add(req.videos[nextIdx + 1].path)
        }
        playerPool.syncWindow(
            window, nextVideo.path, true, prefs.loopVideo.value, activePlaybackSpeed, false,
            prefs.dspSettings.value, prefs.preferSoftwareDecoder.value
        )
        _isActivePlaying.value = true
        BackgroundPlaybackService.syncIfRunning()
        return true
    }

    private fun handleActiveTrackEnded() {
        if (prefs.loopVideo.value) return
        // When in background, screen off, PiP, or on BrowserScreen, advance queue directly
        if (!isFeedForeground) {
            val advanced = skipActiveQueue(1)
            if (!advanced) {
                _isActivePlaying.value = false
                BackgroundPlaybackService.syncIfRunning()
            }
        }
    }

    private fun handleActivePlayerStateChanged() {
        val path = _currentPlayingVideo.value?.path ?: return
        val player = playerPool.getBoundPlayer(path) ?: return
        val activeNow = player.playWhenReady && player.playbackState != Player.STATE_ENDED
        _isActivePlaying.value = activeNow
        BackgroundPlaybackService.syncIfRunning()
    }

    fun clearActiveSession() {
        _activeSession.value = null
        _currentPlayingVideo.value = null
        _isActivePlaying.value = false
    }

    fun stopBackgroundPlayback() {
        prefs.setBackgroundPlay(false)
        playerPool.pauseAll()
        _isActivePlaying.value = false
        BackgroundPlaybackService.stop(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components { add(VideoFrameDecoder.Factory()) }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.18).build() }
        .diskCache { DiskCache.Builder().directory(File(context.cacheDir, "video_thumbs")).maxSizeBytes(150L * 1024L * 1024L).build() }
        .build()
}
