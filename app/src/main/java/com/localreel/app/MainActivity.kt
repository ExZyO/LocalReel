package com.localreel.app

import android.Manifest
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Icon as AndroidIcon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import com.localreel.app.core.model.FeedLaunchRequest
import com.localreel.app.core.ui.LocalReelTheme
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.ui.UpdateAvailableDialog
import com.localreel.app.core.util.ExternalMediaResolver
import com.localreel.app.core.util.StorageAccess
import com.localreel.app.core.util.UpdateManager
import com.localreel.app.feature.browser.BrowserScreen
import com.localreel.app.feature.browser.BrowserViewModel
import com.localreel.app.feature.player.BackgroundPlaybackService
import com.localreel.app.feature.player.VerticalFeedScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var openPlayerSignal by mutableIntStateOf(0)
    private var externalMediaUri by mutableStateOf<Uri?>(null)
    private var inPipMode by mutableStateOf(false)
    private var feedOpen = false
    private var pipPlaying = false; private var pipW = 16; private var pipH = 9

    private val notifPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val app = application as LocalReelApp
            when (intent?.action) {
                PIP_ACTION_PREV -> app.skipActiveQueue(-1)
                PIP_ACTION_TOGGLE -> {
                    app.toggleActivePlayPause()
                    pipPlaying = app.isActivePlaying.value
                    if (inPipMode) updatePipParams(pipPlaying, pipW, pipH)
                }
                PIP_ACTION_NEXT -> app.skipActiveQueue(1)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val filter = IntentFilter().apply { addAction(PIP_ACTION_PREV); addAction(PIP_ACTION_TOGGLE); addAction(PIP_ACTION_NEXT) }
        ContextCompat.registerReceiver(this, pipReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        if (intent?.getBooleanExtra(BackgroundPlaybackService.EXTRA_OPEN_PLAYER, false) == true) openPlayerSignal++
        extractViewUri(intent)?.let { externalMediaUri = it }

        val app = application as LocalReelApp
        setContent {
            LocalReelTheme {
                LocalReelRoot(
                    app = app, openPlayerSignal = openPlayerSignal,
                    externalMediaUri = externalMediaUri, onConsumeExternalUri = { externalMediaUri = null },
                    isInPipMode = inPipMode, onEnterPip = { w, h -> enterPipNow(w, h, requirePlaying = false) },
                    onFeedOpenChanged = { open -> feedOpen = open; if (!open) pipPlaying = false },
                    onUpdatePipState = { playing, w, h -> pipPlaying = playing; pipW = w; pipH = h; updatePipParams(playing, w, h) }
                )
            }
        }
    }

    override fun onResume() { super.onResume(); com.localreel.app.core.util.UpdateManager.suppressPip = false }
    override fun onDestroy() { runCatching { unregisterReceiver(pipReceiver) }; super.onDestroy() }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(BackgroundPlaybackService.EXTRA_OPEN_PLAYER, false)) openPlayerSignal++
        extractViewUri(intent)?.let { externalMediaUri = it }
    }
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!inPipMode && !com.localreel.app.core.util.UpdateManager.suppressPip) {
            enterPipNow(pipW, pipH, requirePlaying = true)
        }
    }
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) { super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig); inPipMode = isInPictureInPictureMode }

    private fun extractViewUri(intent: Intent?): Uri? = if (intent?.action == Intent.ACTION_VIEW) intent.data else null

    private fun buildPipParams(playing: Boolean, w: Int, h: Int): PictureInPictureParams {
        val r = Rational(w.coerceAtLeast(1), h.coerceAtLeast(1))
        val ratio = when { r.toFloat() > 2.35f -> Rational(235, 100); r.toFloat() < 0.45f -> Rational(45, 100); else -> r }
        val actions = listOf(
            RemoteAction(AndroidIcon.createWithResource(this, android.R.drawable.ic_media_previous), "Prev", "Previous", pipPending(PIP_ACTION_PREV, 1)),
            RemoteAction(AndroidIcon.createWithResource(this, if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play), if (playing) "Pause" else "Play", "Toggle", pipPending(PIP_ACTION_TOGGLE, 2)),
            RemoteAction(AndroidIcon.createWithResource(this, android.R.drawable.ic_media_next), "Next", "Next", pipPending(PIP_ACTION_NEXT, 3))
        )
        return PictureInPictureParams.Builder().setAspectRatio(ratio).setActions(actions).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) { setAutoEnterEnabled(false); setSeamlessResizeEnabled(true) }
        }.build()
    }

    private fun updatePipParams(playing: Boolean, w: Int, h: Int) { runCatching { setPictureInPictureParams(buildPipParams(playing, w, h)) } }
    // Auto-PiP only from an open feed with a live, actually-playing video track;
    // pipPlaying alone goes stale on BrowserScreen / external pause / end / error.
    // Manual PiP (requirePlaying=false) still works while paused.
    private fun canEnterPip(requirePlaying: Boolean): Boolean {
        if (!feedOpen) return false
        val app = application as LocalReelApp
        val video = app.currentPlayingVideo.value ?: return false
        val player = app.playerPoolIfCreated?.getBoundPlayer(video.path) ?: return false
        if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED || player.playerError != null) return false
        val hasVideo = (player.videoSize.width > 0 && player.videoSize.height > 0) ||
            player.currentTracks.isTypeSelected(androidx.media3.common.C.TRACK_TYPE_VIDEO)
        if (!hasVideo) return false
        if (requirePlaying) {
            if (!app.prefs.backgroundPlay.value) return false
            if (!pipPlaying) return false
            if (!(app.isActivePlaying.value && player.playWhenReady && player.isPlaying)) return false
        }
        return true
    }
    private fun enterPipNow(w: Int, h: Int, requirePlaying: Boolean) {
        if (!canEnterPip(requirePlaying)) return
        val app = application as LocalReelApp
        val livePlaying = app.currentPlayingVideo.value
            ?.let { app.playerPoolIfCreated?.getBoundPlayer(it.path)?.isPlaying } == true
        pipPlaying = livePlaying
        runCatching { enterPictureInPictureMode(buildPipParams(livePlaying, w, h)) }
    }
    private fun pipPending(action: String, code: Int): PendingIntent = PendingIntent.getBroadcast(this, code, Intent(action).setPackage(packageName), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private companion object {
        const val PIP_ACTION_PREV = "com.localreel.app.pip.PREV"
        const val PIP_ACTION_TOGGLE = "com.localreel.app.pip.TOGGLE"
        const val PIP_ACTION_NEXT = "com.localreel.app.pip.NEXT"
    }
}

@Composable
private fun LocalReelRoot(
    app: LocalReelApp, openPlayerSignal: Int, externalMediaUri: Uri?, onConsumeExternalUri: () -> Unit,
    isInPipMode: Boolean, onEnterPip: (Int, Int) -> Unit, onFeedOpenChanged: (Boolean) -> Unit, onUpdatePipState: (Boolean, Int, Int) -> Unit
) {
    val context = LocalContext.current; val lifecycleOwner = LocalLifecycleOwner.current; val scope = rememberCoroutineScope()
    var hasAccess by remember { mutableStateOf(StorageAccess.hasAllFilesAccess(context)) }
    var activeFeed by remember { mutableStateOf<FeedLaunchRequest?>(null) }
    val playerReveal = remember { Animatable(0f) }

    val nowPlayingVideo by app.currentPlayingVideo.collectAsStateWithLifecycle(); val isPlayingNow by app.isActivePlaying.collectAsStateWithLifecycle()
    val savedSession by app.activeSession.collectAsStateWithLifecycle(); val routeState by app.routeState.collectAsStateWithLifecycle()
    val availableUpdate by app.availableUpdate.collectAsStateWithLifecycle(); var dismissedUpdateTag by remember { mutableStateOf<String?>(null) }
    val installedVersion = remember { StorageAccess.getInstalledVersion(context) }

    var interactiveOpening by remember { mutableStateOf(false) }

    fun openFeedAnimated(req: FeedLaunchRequest) {
        interactiveOpening = false
        onFeedOpenChanged(true)
        activeFeed = req
    }

    LaunchedEffect(activeFeed) {
        if (activeFeed != null && !interactiveOpening) {
            playerReveal.snapTo(0f)
            playerReveal.animateTo(1f, spring(dampingRatio = 0.85f, stiffness = 360f))
        }
    }

    fun closeFeedAnimated() {
        onFeedOpenChanged(false)
        onUpdatePipState(false, 16, 9)
        scope.launch {
            playerReveal.animateTo(0f, spring(dampingRatio = 0.90f, stiffness = Spring.StiffnessMedium))
            activeFeed = null
        }
    }

    LaunchedEffect(openPlayerSignal) {
        if (openPlayerSignal > 0) {
            savedSession?.takeIf { !it.fromVault || com.localreel.app.core.util.VaultCrypto.isVaultUnlocked }
                ?.let { openFeedAnimated(it) }
        }
    }
    LaunchedEffect(externalMediaUri, hasAccess) {
        if (!hasAccess) return@LaunchedEffect
        val uri = externalMediaUri ?: return@LaunchedEffect
        ExternalMediaResolver.buildRequestFromUri(context, uri)?.let { openFeedAnimated(it) }
        onConsumeExternalUri()
    }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, ev ->
            when (ev) {
                Lifecycle.Event.ON_RESUME -> {
                    hasAccess = StorageAccess.hasAllFilesAccess(context)
                    UpdateManager.resumePendingInstallIfReady(context)
                }
                Lifecycle.Event.ON_STOP -> {
                    if (activeFeed?.fromVault == true || app.activeSession.value?.fromVault == true) {
                        onFeedOpenChanged(false)
                        onUpdatePipState(false, 16, 9)
                        activeFeed = null
                        app.stopBackgroundPlayback()
                        app.clearActiveSession()
                        com.localreel.app.core.util.VaultCrypto.clearCachedKey()
                        com.localreel.app.feature.browser.VaultThumbCache.clear()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs); onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    if (!hasAccess) { PermissionGateScreen { StorageAccess.openManageAllFilesSettings(context) }; return }

    val browserVm: BrowserViewModel = viewModel(factory = remember(app) { BrowserViewModel.Factory(app.repository, app.trashVault, app.playbackRules, app.playlists, app.prefs, app.trackEq) { app.networkServers } })
    LaunchedEffect(Unit) { if (app.prefs.rootFolders.value.isNotEmpty()) browserVm.triggerRescan(silent = true); app.checkForUpdateSilently() }
    // Audio-route/DSP sync starts only after first frames are presented.
    LaunchedEffect(Unit) { withFrameNanos { }; withFrameNanos { }; app.ensureDeferredSyncStarted() }

    // Dual-layer Poweramp live stack: read playerReveal only in draw phase (graphicsLayer) for zero per-frame recomposition.
    Box(modifier = Modifier.fillMaxSize().background(ReelColors.Background)) {
        if (!isInPipMode) {
            Box(
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    val r = playerReveal.value.coerceIn(0f, 1f)
                    val s = 1f + r * 0.22f
                    scaleX = s; scaleY = s
                    alpha = if (r >= 0.999f) 0f else (1f - r).coerceIn(0f, 1f)
                }
            ) {
                BrowserScreen(
                    app = app, viewModel = browserVm, routeState = routeState, hasUpdateBadge = availableUpdate != null,
                    nowPlayingVideo = nowPlayingVideo, isPlayingNow = isPlayingNow,
                    onMiniPlayerClick = {
                        savedSession?.takeIf { !it.fromVault || com.localreel.app.core.util.VaultCrypto.isVaultUnlocked }
                            ?.let { openFeedAnimated(it) }
                    },
                    onInteractiveEnterProgress = { p ->
                        val s = savedSession?.takeIf { !it.fromVault || com.localreel.app.core.util.VaultCrypto.isVaultUnlocked } ?: return@BrowserScreen
                        interactiveOpening = true
                        if (activeFeed == null) { onFeedOpenChanged(true); activeFeed = s }
                        scope.launch { playerReveal.snapTo(p.coerceIn(0f, 1f)) }
                    },
                    onInteractiveEnterEnd = { commit ->
                        interactiveOpening = false
                        if (commit && activeFeed != null) scope.launch { playerReveal.animateTo(1f, spring(dampingRatio = 0.85f, stiffness = 360f)) }
                        else closeFeedAnimated()
                    },
                    onMiniPlayPause = { BackgroundPlaybackService.dispatchPlayPause(app); if (app.prefs.backgroundPlay.value) BackgroundPlaybackService.startOrUpdate(context) },
                    onMiniSkip = { delta -> BackgroundPlaybackService.dispatchSkip(app, delta); if (app.prefs.backgroundPlay.value) BackgroundPlaybackService.startOrUpdate(context) },
                    onMiniDismiss = { app.stopBackgroundPlayback(); app.clearActiveSession() },
                    onLaunchFeed = { openFeedAnimated(it) }
                )
            }
        }

        val feedRequest = activeFeed
        if (feedRequest != null) {
            Box(
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    val r = if (isInPipMode) 1f else playerReveal.value.coerceIn(0f, 1f)
                    val s = 0.72f + r * 0.28f
                    scaleX = s; scaleY = s
                    translationX = (1f - r) * 180f
                    translationY = (1f - r) * 90f
                    alpha = (0.15f + r * 0.85f).coerceIn(0f, 1f)
                    if (r < 0.999f) {
                        clip = true
                        shape = RoundedCornerShape(((1f - r) * 32f).dp)
                    } else {
                        clip = false
                    }
                }
            ) {
                VerticalFeedScreen(
                    app = app, request = feedRequest, isInPipMode = isInPipMode,
                    onEnterPip = onEnterPip, onUpdatePipState = onUpdatePipState,
                    onExitDragProgress = { exitP -> scope.launch { playerReveal.snapTo((1f - exitP).coerceIn(0f, 1f)) } },
                    onExitDragEnd = { commit ->
                        if (commit) closeFeedAnimated()
                        else scope.launch { playerReveal.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMedium)) }
                    },
                    onClose = { closeFeedAnimated() }
                )
            }
        }
    }

    val updateRel = availableUpdate
    if (updateRel != null && dismissedUpdateTag != updateRel.tagName && activeFeed == null) {
        UpdateAvailableDialog(release = updateRel, installedVersion = installedVersion, onDismiss = { dismissedUpdateTag = updateRel.tagName })
    }
}

@Composable
private fun PermissionGateScreen(onGrantClick: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(ReelColors.Background).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(Icons.Rounded.FolderOpen, null, tint = ReelColors.Accent, modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(18.dp))
        Text("All Files Access Required", color = ReelColors.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Text("Grant All Files Access so LocalReel can scan your chosen folders, manage Trash & Vault, and export clips smoothly.", color = ReelColors.TextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        Button(onClick = onGrantClick, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.Accent)) {
            Text("Grant Storage Access", color = ReelColors.Background, fontWeight = FontWeight.SemiBold)
        }
    }
}