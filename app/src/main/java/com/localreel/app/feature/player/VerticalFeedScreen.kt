package com.localreel.app.feature.player

import android.content.Context
import android.content.res.Configuration
import android.media.AudioManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.localreel.app.LocalReelApp
import com.localreel.app.core.model.AspectMode
import com.localreel.app.core.model.FeedLaunchRequest
import com.localreel.app.core.ui.formatRuleSummary
import com.localreel.app.core.util.StorageAccess
import com.localreel.app.data.db.PlaybackRuleEntity
import com.localreel.app.feature.export.MediaExportEngine
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

@Composable
fun VerticalFeedScreen(
    app: LocalReelApp,
    request: FeedLaunchRequest,
    isInPipMode: Boolean,
    onEnterPip: (Int, Int) -> Unit,
    onUpdatePipState: (Boolean, Int, Int) -> Unit,
    onExitDragProgress: (Float) -> Unit,
    onExitDragEnd: (Boolean) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current; val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope(); val snackbarHost = remember { SnackbarHostState() }
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val isLandscapeNow = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    val vm: PlayerViewModel = viewModel()
    LaunchedEffect(request) { vm.bindSession(request) }
    LaunchedEffect(app) { app.streamErrors.collect { snackbarHost.showSnackbar(it) } }
    val ui by vm.state.collectAsStateWithLifecycle()

    val prefs = app.prefs; val repository = app.repository; val playerPool = app.playerPool
    val loopEnabled by prefs.loopVideo.collectAsStateWithLifecycle(); val globalStartBegin by prefs.startFromBeginning.collectAsStateWithLifecycle()
    val aspectMode by prefs.aspectMode.collectAsStateWithLifecycle(); val rulesMap by app.playbackRules.rules.collectAsStateWithLifecycle()
    val edgeGestures by prefs.edgeGestures.collectAsStateWithLifecycle(); val edgeLandscapeOnly by prefs.edgeLandscapeOnly.collectAsStateWithLifecycle()
    val backgroundPlay by prefs.backgroundPlay.collectAsStateWithLifecycle(); val preferSw by prefs.preferSoftwareDecoder.collectAsStateWithLifecycle()
    val dspSettings by prefs.dspSettings.collectAsStateWithLifecycle(); val routeState by app.audioOutputMonitor.routeState.collectAsStateWithLifecycle()
    val subSize by prefs.subtitleSizeSp.collectAsStateWithLifecycle(); val subBox by prefs.subtitleBox.collectAsStateWithLifecycle()
    val externalSkipToken by app.externalSkipToken.collectAsStateWithLifecycle(); val externalPlayToken by app.externalPlayToggleToken.collectAsStateWithLifecycle()

    val queue = remember(request) { request.videos.toMutableStateList() }
    var handledSkipToken by remember { mutableIntStateOf(externalSkipToken) }; var handledPlayToken by remember { mutableIntStateOf(externalPlayToken) }
    val keyAliases = remember(request) { mutableMapOf<String, String>() }; var justRenamedPath by remember { mutableStateOf<String?>(null) }

    val pagerState = rememberPagerState(initialPage = request.startIndex.coerceIn(0, (queue.size - 1).coerceAtLeast(0)), pageCount = { queue.size })
    val currentIndex = pagerState.currentPage.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
    val activeVideo = queue.getOrNull(currentIndex); val activePlayer = activeVideo?.let { playerPool.getBoundPlayer(it.path) }
    val videoBookmarks by remember(activeVideo?.path) { activeVideo?.path?.let { repository.observeBookmarksForVideo(it) } ?: flowOf(emptyList()) }.collectAsStateWithLifecycle(emptyList())

    val activeStableKey = activeVideo?.path?.let { keyAliases[it] ?: it }
    val activeRule = remember(activeVideo?.path, request.sourceCategory, request.sourcePlaylistId, globalStartBegin, rulesMap) {
        activeVideo?.let { app.playbackRules.resolveEffective(it.path, request.sourceCategory, globalStartBegin, request.sourcePlaylistId) }
    }
    var positionMs by remember(activeStableKey) { mutableLongStateOf(0L) }; var durationMs by remember(activeStableKey) { mutableLongStateOf(activeVideo?.durationMs ?: 0L) }

    val subtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val path = activeVideo?.path
        if (uri != null && path != null) {
            val label = uri.lastPathSegment?.substringAfterLast('/') ?: "External Subtitles"
            playerPool.attachExternalSubtitle(path, uri, label)
            scope.launch { snackbarHost.showSnackbar("Loaded subtitles: $label") }
        }
    }

    fun closeFeedCleanly() { if (!backgroundPlay) playerPool.pauseAll(); onClose() }

    BackHandler { if (ui.isTouchLocked) vm.update { it.copy(isTouchLocked = false) } else closeFeedCleanly() }
    FeedSystemEffects(ui.uiHidden || isInPipMode, ui.isPaused, if (isInPipMode) OrientationMode.AUTO else ui.orientationMode)
    FeedLifecycleSync(app, activeVideo, backgroundPlay, isInPipMode) { vm.bumpPool() }
    FeedMediaMetadataEffects(
        app, request, currentIndex, activeVideo, ui.scrubbingPosMs,
        consumeRenamedPath = { p -> (justRenamedPath == p).also { if (it) justRenamedPath = null } },
        onResetClipUi = { vm.resetForNewClip() },
        onChaptersLoaded = { ch -> vm.update { it.copy(chapters = ch) } },
        onWaveformLoaded = { wf -> vm.update { it.copy(waveformBars = wf) } },
        onResumeBanner = { ms -> vm.update { it.copy(resumeBannerMs = ms) } },
        onPreviewBitmap = { bmp -> vm.update { it.copy(previewBitmap = bmp) } }
    )
    FeedProgressLoop(
        app, activeVideo?.path, ui.playbackSpeed, ui.holdSpeed != null, dspSettings.skipSilence, ui.scrubbingPosMs != null,
        loopEnabled, ui.abPointA, ui.abPointB, activeRule?.clipStartMs, activeRule?.clipEndMs, ui.sleepEndAtMs, ui.poolEpoch,
        onPosition = { positionMs = it }, onDuration = { durationMs = it },
        onSkippingSilence = { sk -> vm.update { it.copy(isSkippingSilence = sk) } },
        onExternalPlayStateChange = { playing -> if (isInPipMode && playing == ui.isPaused) vm.update { it.copy(isPaused = !playing) } },
        onSleepTriggered = { vm.update { it.copy(isPaused = true, sleepEndAtMs = null) } },
        onAutoNext = { if (currentIndex + 1 < queue.size) scope.launch { pagerState.animateScrollToPage(currentIndex + 1) } }
    )

    val waitingExternalSkip = externalSkipToken != handledSkipToken
    LaunchedEffect(externalSkipToken) {
        if (externalSkipToken != handledSkipToken) { app.activeSession.value?.startIndex?.takeIf { it in queue.indices && it != pagerState.currentPage }?.let { pagerState.scrollToPage(it) }; handledSkipToken = externalSkipToken }
    }
    LaunchedEffect(externalPlayToken) { if (externalPlayToken != handledPlayToken) { handledPlayToken = externalPlayToken; vm.update { it.copy(isPaused = !app.isActivePlaying.value) } } }
    LaunchedEffect(activeVideo, currentIndex, ui.isPaused, backgroundPlay, loopEnabled, ui.effectiveSpeed, ui.videoWidth, ui.videoHeight, waitingExternalSkip) {
        if (waitingExternalSkip) return@LaunchedEffect
        app.activePlaybackSpeed = ui.effectiveSpeed
        app.updateActiveSession(request.copy(videos = queue.toList().toImmutableList(), startIndex = currentIndex), activeVideo, !ui.isPaused)
        onUpdatePipState(!ui.isPaused && activeVideo != null, ui.videoWidth, ui.videoHeight)
        if (backgroundPlay) BackgroundPlaybackService.startOrUpdate(context) else BackgroundPlaybackService.stop(context)
    }

    val windowPaths = remember(currentIndex, queue.size, activeVideo?.path, ui.poolEpoch) { buildWindowPaths(queue, currentIndex) }
    val modalPaused = ui.deleteTarget != null
    LaunchedEffect(windowPaths, activeVideo?.path, ui.isPaused, modalPaused, loopEnabled, ui.effectiveSpeed, ui.isMuted, dspSettings, preferSw, ui.poolEpoch, waitingExternalSkip) {
        if (!waitingExternalSkip) playerPool.syncWindow(windowPaths, activeVideo?.path, !ui.isPaused && !modalPaused, loopEnabled, ui.effectiveSpeed, ui.isMuted, dspSettings, preferSw)
    }

    if (queue.isEmpty()) { LaunchedEffect(Unit) { onClose() }; return }
    val chapterFractions = remember(ui.chapters, durationMs) { if (durationMs > 0L) ui.chapters.map { (it.startMs.toFloat() / durationMs).coerceIn(0f, 1f) } else emptyList() }
    val currentChapterTitle = remember(ui.chapters, positionMs) { ui.chapters.lastOrNull { it.startMs <= positionMs + 500L }?.title }
    val scrubChapterTitle = remember(ui.chapters, ui.scrubbingPosMs) { ui.scrubbingPosMs?.let { t -> ui.chapters.lastOrNull { it.startMs <= t + 500L }?.title } }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        VerticalPager(
            state = pagerState, userScrollEnabled = !ui.isTouchLocked && !isInPipMode,
            beyondViewportPageCount = 1, key = { idx -> queue.getOrNull(idx)?.path?.let { keyAliases[it] ?: it } ?: idx }, modifier = Modifier.fillMaxSize()
        ) { page ->
            val item = queue.getOrNull(page) ?: return@VerticalPager
            FeedPageContent(
                item, playerPool.getBoundPlayer(item.path), if (isInPipMode) AspectMode.FIT else aspectMode, ui.mirrored,
                edgeGestures && (!edgeLandscapeOnly || isLandscapeNow), ui.isTouchLocked || isInPipMode, ui.uiHidden,
                isPagerScrolling = { pagerState.isScrollInProgress || kotlin.math.abs(pagerState.currentPageOffsetFraction) > 0.005f },
                onSingleTapToggleUi = { vm.update { it.copy(uiHidden = !it.uiHidden) } },
                onDoubleTapCenterPlayPause = { vm.togglePlayPause(); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                onDoubleTapSeek = { sec ->
                    val p = playerPool.getBoundPlayer(item.path) ?: return@FeedPageContent
                    val t = (p.currentPosition + sec * 1000L).coerceIn(0L, p.duration.coerceAtLeast(0L))
                    playerPool.seekPrecision(item.path, t, false); positionMs = t; vm.flashSeekDelta(sec); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                },
                onExitDragProgress = onExitDragProgress,
                onExitDragEnd = { commit -> if (commit && !backgroundPlay) playerPool.pauseAll(); onExitDragEnd(commit) },
                onHoldSpeedStart = { sp -> vm.update { it.copy(holdSpeed = sp) }; playerPool.setSpeedImmediate(item.path, sp); haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                onHoldSpeedChange = { sp -> vm.update { it.copy(holdSpeed = sp) }; playerPool.setSpeedImmediate(item.path, sp); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                onHoldSpeedEnd = { vm.update { it.copy(holdSpeed = null) }; playerPool.setSpeedImmediate(item.path, ui.playbackSpeed) },
                onEdgeStart = { k -> vm.update { it.copy(edgeHudKind = k, edgeHudValue = readEdgeInitialLevel(context, audioManager, k)) } },
                onEdgeDelta = { k, d ->
                    val (nb, nbBoost) = applyEdgeLevelWithBoost(context, audioManager, k, ui.edgeHudValue, dspSettings.volumeBoost, d)
                    vm.update { it.copy(edgeHudValue = nb) }
                    if (k == EdgeAdjustKind.VOLUME && nbBoost != dspSettings.volumeBoost) prefs.updateDsp { it.copy(volumeBoost = nbBoost) }
                },
                onEdgeEnd = { vm.update { it.copy(edgeHudKind = null) } },
                onSubtitleCue = { cue -> if (page == currentIndex) vm.update { it.copy(subtitleText = cue) } },
                onVideoDimensions = { w, h -> if (page == currentIndex) vm.update { it.copy(videoWidth = w, videoHeight = h) } }
            )
        }

        if (!isInPipMode) {
            if (ui.isTouchLocked) TouchUnlockBadge({ vm.update { it.copy(isTouchLocked = false) } }, Modifier.align(Alignment.TopStart))
            else AnimatedVisibility(visible = !ui.uiHidden, enter = fadeIn(tween(150)), exit = fadeOut(tween(150))) {
                activeVideo?.let { current ->
                    FeedOverlayHud(
                        current, currentIndex, queue.size, ui.activeSort, ui.isPaused, ui.effectiveSpeed, ui.isMuted, loopEnabled,
                        aspectMode, backgroundPlay, ui.mirrored, dspSettings.nightMode, dspSettings.skipSilence, preferSw,
                        ui.orientationMode == OrientationMode.LOCKED, request.fromVault, ui.abLabel, formatRuleSummary(activeRule?.clipStartMs, activeRule?.clipEndMs), ui.sleepMinutesLeft,
                        currentChapterTitle, ui.chapters.size, chapterFractions, ui.waveformBars,
                        ui.scrubbingPosMs ?: positionMs, durationMs, ui.scrubbingPosMs != null,
                        onBack = { closeFeedCleanly() },
                        onHeaderDragExitProgress = onExitDragProgress,
                        onHeaderDragExitEnd = { commit -> if (commit && !backgroundPlay) playerPool.pauseAll(); onExitDragEnd(commit) },
                        onOpenSort = { vm.update { it.copy(activeModal = FeedModal.SORT) } }, onEnterPip = { onEnterPip(ui.videoWidth, ui.videoHeight) },
                        onToggleBackgroundPlay = { prefs.setBackgroundPlay(!backgroundPlay) },
                        onOpenSpeed = { vm.update { it.copy(activeModal = FeedModal.SPEED) } }, onOpenEq = { vm.update { it.copy(activeModal = FeedModal.EQ) } },
                        onToggleLoop = { prefs.setLoopVideo(!loopEnabled) }, onToggleMute = { vm.update { it.copy(isMuted = !it.isMuted) } },
                        onToggleNightMode = { prefs.updateDsp { it.copy(nightMode = !it.nightMode) } },
                        onToggleSkipSilence = { val ns = !dspSettings.skipSilence; prefs.updateDsp { it.copy(skipSilence = ns) }; if (!ns) { vm.update { it.copy(isSkippingSilence = false) }; playerPool.setSpeedImmediate(current.path, ui.effectiveSpeed) } },
                        onToggleMirror = { vm.update { it.copy(mirrored = !it.mirrored) } },
                        onCycleAbRepeat = { vm.cycleAbRepeat(positionMs) },
                        onOpenSleepTimer = { vm.update { it.copy(activeModal = FeedModal.SLEEP) } }, onOpenBookmarks = { vm.update { it.copy(activeModal = FeedModal.BOOKMARKS) } },
                        onOpenChapters = { vm.update { it.copy(activeModal = FeedModal.CHAPTERS) } }, onOpenTrimExport = { vm.update { it.copy(activeModal = FeedModal.TRIM) } },
                        onScreenshot = { scope.launch { MediaExportEngine.captureFramePng(context, current.path, positionMs).onSuccess { snackbarHost.showSnackbar("Saved PNG: ${it.name}") }.onFailure { snackbarHost.showSnackbar(it.message ?: "Capture failed") } } },
                        onToggleDecoder = { prefs.setPreferSoftwareDecoder(!preferSw) },
                        onHideUi = { vm.update { it.copy(uiHidden = true) } }, onLockTouch = { vm.update { it.copy(isTouchLocked = true) } },
                        onRotateScreen = { vm.update { it.copy(orientationMode = if (isLandscapeNow) OrientationMode.PORTRAIT else OrientationMode.LANDSCAPE) } },
                        onToggleLockRotation = { vm.update { it.copy(orientationMode = if (it.orientationMode == OrientationMode.LOCKED) OrientationMode.AUTO else OrientationMode.LOCKED) } },
                        onCycleAspect = { prefs.setAspectMode(AspectMode.entries[(aspectMode.ordinal + 1) % AspectMode.entries.size]) },
                        onTogglePlayPause = { vm.togglePlayPause(); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                        onStepFrame = { d -> positionMs = playerPool.stepFrames(current.path, d); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                        onPrevNext = { d -> val t = (currentIndex + d).coerceIn(0, queue.lastIndex); if (t != currentIndex) scope.launch { pagerState.animateScrollToPage(t) } },
                        onLockInVault = { scope.launch { playerPool.evict(current.path); if (app.trashVault.lockInVault(listOf(current.path)) > 0) { queue.removeAt(currentIndex); vm.bumpPool(); if (queue.isEmpty()) onClose() else snackbarHost.showSnackbar("Encrypted in Private Vault") } } },
                        onRename = { vm.update { it.copy(renameTarget = current) } }, onDelete = { vm.update { it.copy(deleteTarget = current) } },
                        onOpenRule = { vm.update { it.copy(activeModal = FeedModal.RULE) } }, onAddToPlaylist = { vm.update { it.copy(activeModal = FeedModal.PLAYLIST) } },
                        onOpenTracks = { vm.update { it.copy(activeModal = FeedModal.TRACKS) } },
                        onRateVideo = { stars -> queue.indexOfFirst { it.path == current.path }.takeIf { it >= 0 }?.let { queue[it] = current.copy(rating = stars) }; scope.launch { repository.setRating(current.path, stars) }; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                        onOpenInfo = { vm.update { it.copy(activeModal = FeedModal.INFO) } }, onShare = { StorageAccess.shareFile(context, current.path) },
                        onScrubStart = { f -> vm.update { it.copy(scrubbingPosMs = (f * durationMs.coerceAtLeast(1L)).toLong()) } },
                        onScrubMove = { f -> val p = (f * durationMs.coerceAtLeast(1L)).toLong(); vm.update { it.copy(scrubbingPosMs = p) }; playerPool.seekPrecision(current.path, p, exactFrame = ui.scrubFineMode) },
                        onScrubFineModeChanged = { fine -> vm.update { it.copy(scrubFineMode = fine) }; if (fine) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                        onScrubEnd = { ui.scrubbingPosMs?.let { t -> playerPool.seekPrecision(current.path, t, true); positionMs = t }; vm.update { it.copy(scrubbingPosMs = null, scrubFineMode = false) } }
                    )
                }
            }

            ResumePlaybackBanner(ui.resumeBannerMs, !ui.isTouchLocked, { val s = activeRule?.clipStartMs ?: 0L; activeVideo?.let { playerPool.seekPrecision(it.path, s, false) }; positionMs = s; vm.update { it.copy(resumeBannerMs = null) } }, Modifier.align(Alignment.BottomCenter))
            GestureFeedbackLayer(ui.isPaused, ui.pauseBurstVisible, ui.holdSpeed, ui.isSkippingSilence, ui.seekFeedbackSec, ui.scrubbingPosMs, ui.scrubFineMode, ui.previewBitmap, scrubChapterTitle, ui.edgeHudKind, ui.edgeHudValue, dspSettings.volumeBoost, durationMs, ui.subtitleText, subSize, subBox, ui.uiHidden)
            SnackbarHost(snackbarHost, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 110.dp))
        }
    }

    FeedModalsHost(
        prefs, routeState, playerPool, activeVideo, activePlayer, ui.activeSort, ui.sortDesc, ui.playbackSpeed, ui.sleepMinutesLeft, positionMs, durationMs, videoBookmarks, ui.chapters, ui.activeModal, ui.renameTarget, ui.deleteTarget,
        onSelectSort = { ns, nd -> vm.update { it.copy(activeSort = ns, sortDesc = nd) }; prefs.setSortOption(ns); prefs.setSortDescending(nd); val r = repository.sortVideoItems(queue.toList(), ns, nd, System.currentTimeMillis()); queue.clear(); queue.addAll(r); scope.launch { pagerState.scrollToPage(0) }; vm.bumpPool() },
        onSelectSpeed = { sp -> vm.update { it.copy(playbackSpeed = sp) } },
        onSelectSleep = { mins -> vm.update { it.copy(sleepEndAtMs = mins?.let { System.currentTimeMillis() + it * 60_000L }) } },
        onAddBookmark = { activeVideo?.let { v -> scope.launch { repository.addBookmark(v.path, v.name, positionMs) } } },
        onJumpTime = { ms -> activeVideo?.let { v -> playerPool.seekPrecision(v.path, ms, true); positionMs = ms } },
        onDeleteBookmark = { id -> scope.launch { repository.deleteBookmark(id) } },
        onPickExternalSubtitle = { subtitlePicker.launch(arrayOf("*/*")) },
        onSaveRule = { mode, s, e -> activeVideo?.let { v -> scope.launch { app.playbackRules.saveRule(PlaybackRuleEntity.videoKey(v.path), PlaybackRuleEntity.TYPE_VIDEO, mode, s, e); if (s != null && positionMs < s) { playerPool.seekPrecision(v.path, s, false); positionMs = s }; snackbarHost.showSnackbar("Saved playback rule") } } },
        onNotify = { msg -> scope.launch { snackbarHost.showSnackbar(msg) } },
        onConfirmRename = { t, n -> vm.update { it.copy(renameTarget = null) }; scope.launch { renameClipInQueue(app, queue, t, n, snackbarHost, { o, p -> keyAliases[p] = keyAliases[o] ?: o; justRenamedPath = p }) { vm.bumpPool() } } },
        onConfirmDelete = { t -> vm.update { it.copy(deleteTarget = null) }; scope.launch { trashClipInQueue(app, queue, t, snackbarHost, { vm.bumpPool() }, onClose) } },
        onDismissAll = { vm.dismissModals() }
    )
}
