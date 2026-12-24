package com.localreel.app

import android.app.Application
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
import com.localreel.app.core.util.StorageAccess
import com.localreel.app.core.util.UpdateManager
import com.localreel.app.core.util.AudioOutputMonitor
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
    val playerPool: ReelPlayerPool by lazy { ReelPlayerPool(this) }

    private val _activeSession = MutableStateFlow<FeedLaunchRequest?>(null)
    val activeSession: StateFlow<FeedLaunchRequest?> = _activeSession.asStateFlow()

    private val _currentPlayingVideo = MutableStateFlow<VideoItem?>(null)
    val currentPlayingVideo: StateFlow<VideoItem?> = _currentPlayingVideo.asStateFlow()

    private val _isActivePlaying = MutableStateFlow(false)
    val isActivePlaying: StateFlow<Boolean> = _isActivePlaying.asStateFlow()

    private val _availableUpdate = MutableStateFlow<GitHubReleaseInfo?>(null)
    val availableUpdate: StateFlow<GitHubReleaseInfo?> = _availableUpdate.asStateFlow()
    private var updateCheckedOnce = false

    fun checkForUpdateSilently() {
        if (updateCheckedOnce) return
        updateCheckedOnce = true
        appScope.launch {
            val installed = StorageAccess.getInstalledVersion(this@LocalReelApp)
            UpdateManager.fetchLatestRelease(prefs.githubRepo.value).onSuccess { rel ->
                if (UpdateManager.isNewerTag(rel.tagName, installed)) {
                    _availableUpdate.value = rel
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            audioOutputMonitor.routeState.collect { state ->
                prefs.onAudioRouteChanged(state.route)
            }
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
        player.playWhenReady = next
        _isActivePlaying.value = next
    }

    fun skipActiveQueue(delta: Int) {
        val req = _activeSession.value ?: return
        if (req.videos.isEmpty()) return
        val nextIdx = (req.startIndex + delta).coerceIn(0, req.videos.lastIndex)
        val nextVideo = req.videos[nextIdx]
        _activeSession.value = req.copy(startIndex = nextIdx)
        _currentPlayingVideo.value = nextVideo
        val window = buildSet {
            if (nextIdx - 1 in req.videos.indices) add(req.videos[nextIdx - 1].path)
            add(nextVideo.path)
            if (nextIdx + 1 in req.videos.indices) add(req.videos[nextIdx + 1].path)
        }
        playerPool.syncWindow(
            window, nextVideo.path, true, prefs.loopVideo.value, 1f, false,
            prefs.dspSettings.value, prefs.preferSoftwareDecoder.value
        )
        _isActivePlaying.value = true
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
