package com.localreel.app

import android.app.Application
import androidx.media3.common.Player
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.allowHardware
import coil3.request.maxBitmapSize
import coil3.size.Size
import coil3.video.VideoFrameDecoder
import com.localreel.app.core.model.FeedLaunchRequest
import com.localreel.app.core.model.GitHubReleaseInfo
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.util.AudioOutputMonitor
import com.localreel.app.core.util.StorageAccess
import com.localreel.app.core.util.UpdateManager
import com.localreel.app.data.db.LocalReelDatabase
import com.localreel.app.data.prefs.AppPrefs
import com.localreel.app.data.scanner.PlaybackRuleStore
import com.localreel.app.data.scanner.PlaylistRepository
import com.localreel.app.data.scanner.TrashVaultRepository
import com.localreel.app.data.scanner.VideoRepository
import com.localreel.app.data.scanner.VideoScanner
import com.localreel.app.feature.player.BackgroundPlaybackService
import com.localreel.app.feature.player.ReelPlayerPool
import com.localreel.app.feature.network.NetworkServerStore
import com.localreel.app.core.model.AudioRouteState
import com.localreel.app.core.model.DspSettings
import com.localreel.app.feature.dsp.PerTrackEqStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

class LocalReelApp : Application(), SingletonImageLoader.Factory {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var bgMonitorJob: Job? = null

    val prefs: AppPrefs by lazy { AppPrefs(this) }
    val playerCustomPrefs: com.localreel.app.data.prefs.PlayerCustomPrefs by lazy { com.localreel.app.data.prefs.PlayerCustomPrefs(this) }
    val audioOutputMonitor: AudioOutputMonitor by lazy { AudioOutputMonitor(this) }
    val database: LocalReelDatabase by lazy { LocalReelDatabase.get(this) }
    val playbackRules: PlaybackRuleStore by lazy { PlaybackRuleStore(database.playbackRuleDao(), appScope) }
    val playlists: PlaylistRepository by lazy { PlaylistRepository(database.playlistDao()) }
    val repository: VideoRepository by lazy {
        VideoRepository(this, database.videoDao(), database.bookmarkDao(), VideoScanner(database.videoDao(), this))
    }
    val trashVault: TrashVaultRepository by lazy {
        TrashVaultRepository(this, database.videoDao(), database.bookmarkDao(), database.trashDao(), database.vaultDao())
    }
    val networkServers: NetworkServerStore by lazy { NetworkServerStore(this) }
    val trackEq: PerTrackEqStore by lazy { PerTrackEqStore(this) }
    // Provider lambda: pool/cast construction must not decrypt the network
    // store (Keystore) until a net:// path is actually played/cast.
    val castController: com.localreel.app.feature.cast.CastController by lazy { com.localreel.app.feature.cast.CastController(this, appScope) { networkServers } }
    fun resolveDspForPath(path: String?): DspSettings = trackEq.resolveEffectiveDsp(path, prefs.dspSettings.value, prefs.userPresets.value)
    private val playerPoolLazy = lazy {
        ReelPlayerPool(this) { networkServers }.apply {
            onActivePlaybackEnded = { handleActiveTrackEnded() }
            onActiveStateEvent = { handleActivePlayerStateChanged() }
            onStreamError = { msg -> _streamErrors.tryEmit(msg) }
        }
    }
    val playerPool: ReelPlayerPool by playerPoolLazy
    /** Null until first playback; pause/seek/DSP must not build pool to no-op. */
    val playerPoolIfCreated: ReelPlayerPool? get() = if (playerPoolLazy.isInitialized()) playerPoolLazy.value else null

    private val deferredSync = AppDeferredSync(appScope, { audioOutputMonitor }, { prefs }, { trackEq },
        { playerPoolIfCreated }, { _currentPlayingVideo.value?.path }, { resolveDspForPath(it) })
    val routeState: StateFlow<AudioRouteState> get() = deferredSync.routeState
    fun ensureDeferredSyncStarted() = deferredSync.ensureStarted()

    private val _activeSession = MutableStateFlow<FeedLaunchRequest?>(null)
    val activeSession: StateFlow<FeedLaunchRequest?> = _activeSession.asStateFlow()
    private val _currentPlayingVideo = MutableStateFlow<VideoItem?>(null)
    val currentPlayingVideo: StateFlow<VideoItem?> = _currentPlayingVideo.asStateFlow()
    private val _isActivePlaying = MutableStateFlow(false)
    val isActivePlaying: StateFlow<Boolean> = _isActivePlaying.asStateFlow()
    private val _externalSkipToken = MutableStateFlow(0)
    val externalSkipToken: StateFlow<Int> = _externalSkipToken.asStateFlow()
    private val _streamErrors = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val streamErrors: SharedFlow<String> = _streamErrors.asSharedFlow()
    private val _externalPlayToggleToken = MutableStateFlow(0)
    val externalPlayToggleToken: StateFlow<Int> = _externalPlayToggleToken.asStateFlow()
    private val _availableUpdate = MutableStateFlow<GitHubReleaseInfo?>(null)
    val availableUpdate: StateFlow<GitHubReleaseInfo?> = _availableUpdate.asStateFlow()
    private var updateCheckedOnce = false

    @Volatile var isFeedForeground: Boolean = false
    @Volatile var activePlaybackSpeed: Float = 1f

    fun checkForUpdateSilently() {
        if (updateCheckedOnce) return
        if (!prefs.checkUpdatesOnStartup.value) return
        updateCheckedOnce = true
        appScope.launch {
            val installed = StorageAccess.getInstalledVersion(this@LocalReelApp)
            UpdateManager.fetchLatestRelease(prefs.githubRepo.value).onSuccess { rel ->
                if (!rel.apkUrl.isNullOrBlank() && UpdateManager.isNewerTag(rel.tagName, installed)) _availableUpdate.value = rel
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        com.localreel.app.core.util.DebugHealthWatchdog.installIfDebuggable(this)
        // Empty beyond super + debug-only watchdog: Cast init -> CastController (feed open),
        // audio/DSP -> ensureDeferredSyncStarted() (post-first-frame).
    }

    fun saveProgressAsync(path: String, positionMs: Long) {
        appScope.launch { repository.saveProgress(path, positionMs) }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            runCatching { prefs.flushPendingDspWrite() }
        }
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            com.localreel.app.feature.media.SponsorBlockClient.clearCache()
            com.localreel.app.feature.media.LyricsEngine.clearAllCache()
            com.localreel.app.feature.media.YouTubeStreamEngine.clearCache()
            com.localreel.app.feature.media.WaveformExtractor.clearRamCache()
            com.localreel.app.data.scanner.VideoQueryHelper.clearModelCache()
            com.localreel.app.feature.network.NetworkMediaClient.clearDirCache()
            com.localreel.app.feature.network.NetworkCatalogIndexer.closeAllOpenStores()
            BackgroundPlaybackService.clearArtworkCache()
            runCatching { SingletonImageLoader.get(this).memoryCache?.clear() }
            if (!com.localreel.app.core.util.VaultCrypto.isVaultUnlocked) {
                com.localreel.app.feature.browser.VaultThumbCache.clear()
            }
            if (!isFeedForeground && !_isActivePlaying.value) {
                playerPoolIfCreated?.trimToActive()
            }
        }
    }

    fun updateActiveSession(request: FeedLaunchRequest, video: VideoItem?, playing: Boolean) {
        _activeSession.value = request
        _currentPlayingVideo.value = video
        _isActivePlaying.value = playing
        syncBackgroundRuleMonitor()
    }

    fun toggleActivePlayPause(forcePlay: Boolean? = null) {
        val path = _currentPlayingVideo.value?.path ?: return
        var player = playerPool.getBoundPlayer(path)
        val next = forcePlay ?: !(player?.playWhenReady ?: _isActivePlaying.value)
        if (player == null) {
            if (!next) { _isActivePlaying.value = false; return }
            // Feed closed with background play off releases the pool; rebuild
            // the active player so mini-player play actually plays audio.
            val req = _activeSession.value ?: return
            playerPool.reopenIfNeeded()
            val idx = req.startIndex.coerceIn(0, (req.videos.size - 1).coerceAtLeast(0))
            val window = req.videos.subList((idx - 1).coerceAtLeast(0), (idx + 2).coerceAtMost(req.videos.size)).map { it.path }.toSet()
            playerPool.syncWindow(window, path, true, prefs.loopVideo.value, activePlaybackSpeed, false, resolveDspForPath(path), prefs.preferSoftwareDecoder.value, useLibass = prefs.libassSubtitles.value)
            player = playerPool.getBoundPlayer(path) ?: return
        }
        if (next && player.playbackState == Player.STATE_ENDED) {
            val rule = playbackRules.resolveEffective(path, _activeSession.value?.sourceCategory, prefs.startFromBeginning.value, _activeSession.value?.sourcePlaylistId)
            player.seekTo(rule.clipStartMs ?: 0L)
        }
        player.playWhenReady = next
        _isActivePlaying.value = next
        _externalPlayToggleToken.value++
        syncBackgroundRuleMonitor()
        BackgroundPlaybackService.syncIfRunning()
    }

    fun seekActiveTo(positionMs: Long) {
        val path = _currentPlayingVideo.value?.path ?: return
        playerPoolIfCreated?.seekPrecision(path, positionMs, exactFrame = false)
        BackgroundPlaybackService.syncIfRunning()
    }

    fun toggleLoopMode() {
        val next = !prefs.loopVideo.value
        prefs.setLoopVideo(next)
        playerPoolIfCreated?.setRepeatModeAll(next)
        BackgroundPlaybackService.syncIfRunning()
    }

    fun skipActiveQueue(delta: Int, finishedPrevious: Boolean = false): Boolean {
        val req = _activeSession.value ?: return false
        if (req.videos.isEmpty()) return false
        val prevVideo = _currentPlayingVideo.value
        val nextIdx = (req.startIndex + delta).coerceIn(0, req.videos.lastIndex)
        if (nextIdx == req.startIndex && delta != 0) return false

        // Save outgoing progress before switching (reset to 0 if track finished)
        if (prevVideo != null && !req.fromVault && !prevVideo.path.startsWith("content://") && !isYouTubePath(prevVideo.path) && !isNetworkPath(prevVideo.path)) {
            val savePos = if (finishedPrevious) 0L else (playerPool.getBoundPlayer(prevVideo.path)?.currentPosition ?: 0L)
            appScope.launch { repository.saveProgress(prevVideo.path, savePos) }
        }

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
            resolveDspForPath(nextVideo.path), prefs.preferSoftwareDecoder.value, useLibass = prefs.libassSubtitles.value
        )

        val rule = playbackRules.resolveEffective(nextVideo.path, req.sourceCategory, prefs.startFromBeginning.value, req.sourcePlaylistId)
        val startMs = rule.clipStartMs ?: 0L
        if (startMs > 0L) playerPool.seekPrecision(nextVideo.path, startMs, exactFrame = false)

        if (!req.fromVault && !nextVideo.path.startsWith("content://") && !isYouTubePath(nextVideo.path) && !isNetworkPath(nextVideo.path)) {
            appScope.launch { repository.recordPlayStart(nextVideo.path) }
        }

        _isActivePlaying.value = true
        syncBackgroundRuleMonitor()
        BackgroundPlaybackService.syncIfRunning()
        return true
    }

    private fun handleActiveTrackEnded() {
        val video = _currentPlayingVideo.value ?: return
        val req = _activeSession.value
        if (prefs.loopVideo.value) {
            val rule = playbackRules.resolveEffective(video.path, req?.sourceCategory, prefs.startFromBeginning.value, req?.sourcePlaylistId)
            if (rule.clipStartMs != null && rule.clipStartMs > 0L) {
                playerPool.seekPrecision(video.path, rule.clipStartMs, exactFrame = false)
            }
            return
        }
        if (!isFeedForeground) {
            val advanced = skipActiveQueue(1, finishedPrevious = true)
            if (!advanced) {
                if (req != null && !req.fromVault && !video.path.startsWith("content://") && !isYouTubePath(video.path) && !isNetworkPath(video.path)) {
                    appScope.launch { repository.saveProgress(video.path, 0L) }
                }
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
        syncBackgroundRuleMonitor()
        BackgroundPlaybackService.syncIfRunning()
    }

    /** Enforces custom Start X / End Y rules even when playing in the background / screen off. */
    fun syncBackgroundRuleMonitor() {
        bgMonitorJob?.cancel()
        if (isFeedForeground || !_isActivePlaying.value) return
        val video = _currentPlayingVideo.value ?: return
        val req = _activeSession.value ?: return
        val rule = playbackRules.resolveEffective(video.path, req.sourceCategory, prefs.startFromBeginning.value, req.sourcePlaylistId)
        if (!rule.hasCustomWindow) return

        bgMonitorJob = appScope.launch {
            while (isActive && !isFeedForeground && _isActivePlaying.value) {
                val p = playerPool.getBoundPlayer(video.path) ?: break
                val pos = p.currentPosition.coerceAtLeast(0L)
                val startMs = rule.clipStartMs ?: 0L
                val endMs = rule.clipEndMs
                if (startMs > 0L && pos < startMs - 500L) {
                    p.seekTo(startMs)
                } else if (endMs != null && pos >= endMs) {
                    if (prefs.loopVideo.value) p.seekTo(startMs)
                    else {
                        val advanced = skipActiveQueue(1, finishedPrevious = true)
                        if (!advanced) { p.playWhenReady = false; _isActivePlaying.value = false; BackgroundPlaybackService.syncIfRunning() }
                        break
                    }
                }
                delay(250L)
            }
        }
    }

    fun clearActiveSession() {
        bgMonitorJob?.cancel()
        _activeSession.value = null
        _currentPlayingVideo.value = null
        _isActivePlaying.value = false
    }

    fun stopBackgroundPlayback() {
        bgMonitorJob?.cancel()
        prefs.setBackgroundPlay(false)
        playerPoolIfCreated?.pauseAll()
        _isActivePlaying.value = false
        BackgroundPlaybackService.stop(this)
    }

    // Prefix guards duplicated so checks never load NewPipe/encrypted store.
    private fun isYouTubePath(path: String): Boolean = path.startsWith("yt://") || path.startsWith("yta://")
    private fun isNetworkPath(path: String): Boolean = path.startsWith("net://")

    // Shared cache-free OkHttp client so Coil's own diskCache is the single disk cache (no double-caching or per-request client churn).
    private val coilOkHttpClient: okhttp3.OkHttpClient by lazy {
        okhttp3.OkHttpClient.Builder().cache(null).build()
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(OkHttpNetworkFetcherFactory(callFactory = { coilOkHttpClient }))
            add(VideoFrameDecoder.Factory())
        }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.20).build() }
        .diskCache { DiskCache.Builder().directory(File(context.cacheDir, "video_thumbs")).maxSizeBytes(250L * 1024L * 1024L).build() }
        .allowHardware(true)
        .maxBitmapSize(Size(1024, 1024))
        .fetcherCoroutineContext(Dispatchers.IO.limitedParallelism(8))
        .decoderCoroutineContext(Dispatchers.IO.limitedParallelism(3))
        .build()
}
