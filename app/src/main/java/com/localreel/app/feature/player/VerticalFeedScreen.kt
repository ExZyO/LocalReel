package com.localreel.app.feature.player

import com.localreel.app.core.ui.reelPagerTransform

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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import com.localreel.app.core.util.VaultCrypto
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
    LaunchedEffect(request) { app.ensureDeferredSyncStarted(); vm.bindSession(request) }
    val ui by vm.state.collectAsStateWithLifecycle()
    val queue = if (vm.isBoundTo(request)) vm.queue else remember(request) { request.videos.toMutableList() }

    val prefs = app.prefs; val customPrefs = app.playerCustomPrefs; val repository = app.repository; val playerPool = app.playerPool
    val layoutConfig by customPrefs.layoutConfig.collectAsStateWithLifecycle(); val controlStyle by customPrefs.controlStyle.collectAsStateWithLifecycle(); val behavior by customPrefs.behavior.collectAsStateWithLifecycle()
    val loopEnabled by prefs.loopVideo.collectAsStateWithLifecycle(); val globalStartBegin by prefs.startFromBeginning.collectAsStateWithLifecycle()
    val aspectMode by prefs.aspectMode.collectAsStateWithLifecycle(); val rulesMap by app.playbackRules.rules.collectAsStateWithLifecycle()
    val edgeGestures by prefs.edgeGestures.collectAsStateWithLifecycle(); val edgeLandscapeOnly by prefs.edgeLandscapeOnly.collectAsStateWithLifecycle()
    val backgroundPlay by prefs.backgroundPlay.collectAsStateWithLifecycle(); val preferSw by prefs.preferSoftwareDecoder.collectAsStateWithLifecycle()
    val sponsorBlockEnabled by prefs.sponsorBlockEnabled.collectAsStateWithLifecycle()
    val libassEnabled by prefs.libassSubtitles.collectAsStateWithLifecycle()
    val trackEqAssignments by app.trackEq.assignments.collectAsStateWithLifecycle()
    val castState by app.castController.state.collectAsStateWithLifecycle()
    val dspSettings by prefs.dspSettings.collectAsStateWithLifecycle(); val routeState by app.routeState.collectAsStateWithLifecycle()
    val subSize by prefs.subtitleSizeSp.collectAsStateWithLifecycle(); val subBox by prefs.subtitleBox.collectAsStateWithLifecycle()
    val externalSkipToken by app.externalSkipToken.collectAsStateWithLifecycle(); val externalPlayToken by app.externalPlayToggleToken.collectAsStateWithLifecycle()

    var handledSkipToken by remember { mutableIntStateOf(externalSkipToken) }; var handledPlayToken by remember { mutableIntStateOf(externalPlayToken) }
    val pagerState = rememberPagerState(initialPage = request.startIndex.coerceIn(0, (queue.size - 1).coerceAtLeast(0)), pageCount = { queue.size })
    val currentIndex = pagerState.currentPage.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
    val activeVideo = queue.getOrNull(currentIndex); val activePlayer = activeVideo?.let { playerPool.getBoundPlayer(it.path) }
    val videoBookmarks by remember(activeVideo?.path) { activeVideo?.path?.let { repository.observeBookmarksForVideo(it) } ?: flowOf(emptyList()) }.collectAsStateWithLifecycle(emptyList())

    var embeddedLyrics by remember(activeVideo?.path) { androidx.compose.runtime.mutableStateOf<com.localreel.app.feature.media.LyricsDocument?>(null) }
    DisposableEffect(playerPool) { playerPool.onActiveEmbeddedLyrics = { embeddedLyrics = it }; onDispose { playerPool.onActiveEmbeddedLyrics = null } }
    var capturingShot by remember { androidx.compose.runtime.mutableStateOf(false) }
    var pendingStepPosMs by remember(activeVideo?.path) { androidx.compose.runtime.mutableStateOf<Long?>(null) }
    val effectiveDsp = remember(dspSettings, activeVideo?.path, trackEqAssignments) { app.resolveDspForPath(activeVideo?.path) }
    val activeStableKey = activeVideo?.path?.let { vm.stableKeyFor(it) }
    val activeRule = remember(activeVideo?.path, request.sourceCategory, request.sourcePlaylistId, globalStartBegin, rulesMap) {
        activeVideo?.let { app.playbackRules.resolveEffective(it.path, request.sourceCategory, globalStartBegin, request.sourcePlaylistId) }
    }
    val positionState = remember(activeStableKey) { mutableLongStateOf(0L) }; var positionMs by positionState; var durationMs by remember(activeStableKey) { mutableLongStateOf(activeVideo?.durationMs ?: 0L) }
    var lastFineSeekUptimeMs by remember { mutableLongStateOf(0L) }; var horizScrubStartMs by remember { mutableLongStateOf(0L) }; var horizScrubAccumMs by remember { androidx.compose.runtime.mutableDoubleStateOf(0.0) }; var hudTouchEpoch by remember { mutableIntStateOf(0) }
    DisposableEffect(app.castController, activeVideo?.path) {
        if (!request.fromVault) {
            app.castController.ensureInitialized()
            app.castController.onCastConnected = { playerPool.pauseAll(); activeVideo?.let { v -> app.castController.castVideo(v, positionState.longValue) } }
            app.castController.onCastStopped = { lastPos -> activeVideo?.let { v -> playerPool.seekPrecision(v.path, lastPos, exactFrame = false); positionMs = lastPos }; vm.update { it.copy(isPaused = false) } }
            app.castController.onCastTrackEnded = { if (currentIndex + 1 in queue.indices) scope.launch { pagerState.animateScrollToPage(currentIndex + 1) } }
        }
        onDispose { app.castController.onCastConnected = null; app.castController.onCastStopped = null; app.castController.onCastTrackEnded = null }
    }
    LaunchedEffect(activeVideo?.path, castState.isCastingActive) {
        if (castState.isCastingActive && !request.fromVault) activeVideo?.let { v -> if (castState.castingPath != v.path) app.castController.castVideo(v, 0L) }
    }
    val subtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val path = activeVideo?.path
        if (uri != null && path != null) { val label = uri.lastPathSegment?.substringAfterLast('/') ?: "External Subtitles"; playerPool.attachExternalSubtitle(path, uri, label); scope.launch { snackbarHost.showSnackbar("Loaded subtitles: $label") } }
    }
    fun stepActiveFrame(deltaFrames: Int) {
        val v = activeVideo ?: return; val player = playerPool.getBoundPlayer(v.path) ?: return
        player.playWhenReady = false; vm.update { it.copy(isPaused = true) }
        val target = FrameStepCalculator.computeTargetMs(pendingStepPosMs ?: player.currentPosition.coerceAtLeast(0L), durationMs, player.videoFormat?.frameRate ?: -1f, deltaFrames)
        pendingStepPosMs = target; positionMs = target; playerPool.seekPrecision(v.path, target, exactFrame = true)
    }
    fun captureActiveScreenshot() {
        val v = activeVideo ?: return; if (capturingShot) return
        scope.launch {
            capturingShot = true
            FrameScreenshotEngine.captureAndSave(context, v.path, v.displayName, positionMs, ui.videoWidth, ui.videoHeight)
                .onSuccess { shot -> snackbarHost.showSnackbar("Saved PNG (${shot.width}×${shot.height}) to Pictures/LocalReel") }
                .onFailure { err -> snackbarHost.showSnackbar(err.message ?: "Screenshot failed") }
            capturingShot = false
        }
    }
    fun closeFeedCleanly() {
        activeVideo?.let { v ->
            if (!request.fromVault && !v.path.startsWith("content://") && !com.localreel.app.feature.network.NetworkServerStore.isNetworkPath(v.path)) {
                val pos = playerPool.getBoundPlayer(v.path)?.currentPosition?.coerceAtLeast(0L) ?: positionMs
                if (pos > 0L) app.saveProgressAsync(v.path, pos)
            }
        }
        playerPool.trimToActive(); onClose()
    }

    DisposableEffect(request.fromVault) {
        onDispose { if (request.fromVault && !backgroundPlay && !(activeVideo?.let { playerPool.getBoundPlayer(it.path)?.playWhenReady } == true)) VaultCrypto.clearCachedKey() }
    }

    // Never leak pipPlaying to BrowserScreen when the feed leaves composition.
    DisposableEffect(Unit) { onDispose { onUpdatePipState(false, 16, 9) } }
    BackHandler { when { ui.editingLayout -> vm.update { it.copy(editingLayout = false) }; ui.isTouchLocked -> vm.update { it.copy(isTouchLocked = false) }; else -> closeFeedCleanly() } }
    LaunchedEffect(behavior.autoHideControlsSec, ui.uiHidden, ui.isPaused, ui.editingLayout, ui.activeModal, ui.scrubbingPosMs, ui.holdSpeed, hudTouchEpoch) {
        val sec = behavior.autoHideControlsSec
        if (sec > 0 && !ui.uiHidden && !ui.isPaused && !ui.editingLayout && ui.activeModal == FeedModal.NONE && ui.scrubbingPosMs == null && ui.holdSpeed == null) {
            kotlinx.coroutines.delay(sec * 1000L); vm.update { it.copy(uiHidden = true) }
        }
    }
    // null = follow ui.isPaused; true = playing trim preview; false = paused after trim preview stopped.
    var trimPlaybackOverride by remember(activeVideo?.path) { androidx.compose.runtime.mutableStateOf<Boolean?>(null) }
    val trimPreviewActive = trimPlaybackOverride == true
    LaunchedEffect(ui.activeModal, castState.isCastingActive) {
        if (ui.activeModal != FeedModal.TRIM || castState.isCastingActive) trimPlaybackOverride = null
    }
    FeedSystemEffects(ui.uiHidden || isInPipMode, ui.isPaused && !trimPreviewActive, if (isInPipMode) OrientationMode.AUTO else ui.orientationMode)
    FeedLifecycleSync(app, activeVideo, backgroundPlay, isInPipMode) { vm.bumpPool() }
    FeedMediaMetadataEffects(
        app, request, currentIndex, activeVideo, ui.scrubbingPosMs,
        consumeRenamedPath = vm::consumeRenamedPath, onResetClipUi = vm::resetForNewClip,
        onChaptersLoaded = { ch -> vm.update { it.copy(chapters = ch) } },
        onWaveformLoaded = { wf -> vm.update { it.copy(waveformBars = wf) } },
        onResumeBanner = { ms -> vm.update { it.copy(resumeBannerMs = ms) } },
        onPreviewBitmap = { bmp -> vm.update { it.copy(previewBitmap = bmp) } },
        sponsorBlockEnabled = sponsorBlockEnabled,
        onSponsorSegmentsLoaded = { segs -> vm.update { it.copy(sponsorSegments = segs) } },
        onSeekApplied = { pos -> positionMs = pos }
    )
    FeedProgressLoop(
        app, activeVideo?.path, ui.playbackSpeed, ui.holdSpeed != null, dspSettings.skipSilence, ui.scrubbingPosMs != null,
        loopEnabled, ui.abPointA, ui.abPointB, activeRule?.clipStartMs, activeRule?.clipEndMs, ui.sleepEndAtMs, ui.poolEpoch,
        onPosition = { positionMs = it }, onDuration = { durationMs = it },
        onSkippingSilence = { sk -> vm.update { it.copy(isSkippingSilence = sk) } },
        onExternalPlayStateChange = { playing -> if (isInPipMode && playing == ui.isPaused) vm.update { it.copy(isPaused = !playing) } },
        onSleepTriggered = { vm.update { it.copy(isPaused = true, sleepEndAtMs = null) } },
        onAutoNext = { if (currentIndex + 1 < queue.size) scope.launch { pagerState.animateScrollToPage(currentIndex + 1) } },
        trimPreviewActive = trimPreviewActive,
        trimSheetOpen = ui.activeModal == FeedModal.TRIM,
        sponsorSegments = ui.sponsorSegments,
        onSponsorSkipped = { seg ->
            scope.launch {
                val res = snackbarHost.showSnackbar("Skipped ${seg.label}", actionLabel = "UNDO", duration = androidx.compose.material3.SnackbarDuration.Short)
                if (res == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                    activeVideo?.let { playerPool.seekPrecision(it.path, seg.startMs, false) }
                    positionMs = seg.startMs
                }
            }
        }
    )

    val waitingExternalSkip = externalSkipToken != handledSkipToken
    LaunchedEffect(app) { app.streamErrors.collect { snackbarHost.showSnackbar(it) } }
    LaunchedEffect(externalSkipToken, externalPlayToken) {
        if (externalSkipToken != handledSkipToken) { app.activeSession.value?.startIndex?.takeIf { it in queue.indices && it != pagerState.currentPage }?.let { pagerState.scrollToPage(it) }; handledSkipToken = externalSkipToken }
        if (externalPlayToken != handledPlayToken) { handledPlayToken = externalPlayToken; vm.update { it.copy(isPaused = !app.isActivePlaying.value) } }
    }

    // Defer neighbor preloading 350ms on initial feed open so opening creates 1 player instead of 3.
    var preloadNeighbors by remember { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(350L); preloadNeighbors = true }
    val windowPaths = remember(currentIndex, queue.size, activeVideo?.path, ui.poolEpoch, preloadNeighbors) { if (preloadNeighbors) buildWindowPaths(queue, currentIndex) else setOfNotNull(activeVideo?.path) }
    val modalPaused = ui.deleteTarget != null || ui.editingLayout
    val shouldPlayPhone = when {
        castState.isCastingActive || modalPaused -> false
        trimPlaybackOverride != null -> trimPlaybackOverride == true
        else -> !ui.isPaused
    }
    // A muted player previews with sound; the mute itself is left untouched.
    val effectiveMuted = ui.isMuted && !trimPreviewActive
    LaunchedEffect(backgroundPlay, activeVideo?.path) {
        if (backgroundPlay) BackgroundPlaybackService.startOrUpdate(context) else BackgroundPlaybackService.stop(context)
    }
    LaunchedEffect(shouldPlayPhone, activeVideo?.path, ui.videoWidth, ui.videoHeight) {
        onUpdatePipState(shouldPlayPhone && activeVideo != null, ui.videoWidth, ui.videoHeight)
    }
    val initialTargetSeekMs = remember(activeVideo?.path, activeRule, currentIndex) {
        activeVideo?.let { resolveInitialSeek(it, activeRule, currentIndex == request.startIndex, request.startPositionMs).first } ?: 0L
    }
    LaunchedEffect(windowPaths, activeVideo?.path, currentIndex, shouldPlayPhone, loopEnabled, ui.effectiveSpeed, effectiveMuted, preferSw, libassEnabled, ui.poolEpoch, waitingExternalSkip) {
        if (waitingExternalSkip) return@LaunchedEffect
        app.activePlaybackSpeed = ui.effectiveSpeed
        app.updateActiveSession(request.copy(videos = queue.toList().toImmutableList(), startIndex = currentIndex), activeVideo, shouldPlayPhone)
        if (shouldPlayPhone) pendingStepPosMs = null
        playerPool.syncWindow(windowPaths, activeVideo?.path, shouldPlayPhone, loopEnabled, ui.effectiveSpeed, effectiveMuted, effectiveDsp, preferSw, useLibass = libassEnabled, initialSeekMs = initialTargetSeekMs)
    }
    LaunchedEffect(effectiveDsp) {
        playerPool.applyActiveDsp(effectiveDsp)
    }

    if (queue.isEmpty()) { LaunchedEffect(Unit) { onClose() }; return }
    val chapterFractions = remember(ui.chapters, durationMs) { if (durationMs > 0L) ui.chapters.map { (it.startMs.toFloat() / durationMs).coerceIn(0f, 1f) } else emptyList() }
    val currentChapterTitle = remember(ui.chapters, positionMs) { ui.chapters.lastOrNull { it.startMs <= positionMs + 500L }?.title }
    val scrubChapterTitle = remember(ui.chapters, ui.scrubbingPosMs) { ui.scrubbingPosMs?.let { t -> ui.chapters.lastOrNull { it.startMs <= t + 500L }?.title } }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        VerticalPager(
            state = pagerState, userScrollEnabled = !ui.isTouchLocked && !isInPipMode,
            beyondViewportPageCount = 1,
            key = { idx ->
                val p = queue.getOrNull(idx)?.path
                if (p == null) idx
                else {
                    var occ = 0
                    for (i in 0 until idx) if (queue[i].path == p) occ++
                    val baseKey = vm.stableKeyFor(p)
                    if (occ == 0) baseKey else "$baseKey#$occ"
                }
            },
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val item = queue.getOrNull(page) ?: return@VerticalPager
            Box(modifier = Modifier.fillMaxSize().reelPagerTransform { (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction }) {
            FeedPageContent(
                item, playerPool.getBoundPlayer(item.path), if (isInPipMode) AspectMode.FIT else aspectMode, ui.mirrored,
                edgeGestures && (!edgeLandscapeOnly || isLandscapeNow), ui.isTouchLocked || isInPipMode || ui.editingLayout, ui.uiHidden, behavior,
                isPagerScrolling = { pagerState.isScrollInProgress || kotlin.math.abs(pagerState.currentPageOffsetFraction) > 0.005f },
                onSingleTapToggleUi = { hudTouchEpoch++; vm.update { it.copy(uiHidden = !it.uiHidden) } },
                onDoubleTapCenterPlayPause = { vm.togglePlayPause(); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                onDoubleTapSeek = { sec ->
                    val p = playerPool.getBoundPlayer(item.path) ?: return@FeedPageContent
                    val t = (p.currentPosition + sec * 1000L).coerceIn(0L, p.duration.coerceAtLeast(0L))
                    playerPool.seekPrecision(item.path, t, false); positionMs = t; vm.flashSeekDelta(sec); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                },
                onExitDragProgress = onExitDragProgress,
                onExitDragEnd = { commit -> if (commit) playerPool.trimToActive(); onExitDragEnd(commit) },
                onHorizontalScrubStart = {
                    val livePos = playerPool.getBoundPlayer(item.path)?.currentPosition?.coerceAtLeast(0L) ?: positionMs
                    horizScrubStartMs = livePos; horizScrubAccumMs = livePos.toDouble(); vm.update { it.copy(scrubbingPosMs = livePos, horizontalScrubOriginMs = livePos, scrubFineMode = false) }
                },
                onHorizontalScrubDelta = { deltaPx, widthPx, speedDpPerSec ->
                    val dur = durationMs.coerceAtLeast(1L)
                    horizScrubAccumMs = (horizScrubAccumMs + computeVelocityScrubDeltaMs(deltaPx, widthPx, speedDpPerSec, dur)).coerceIn(0.0, dur.toDouble())
                    val targetMs = horizScrubAccumMs.toLong()
                    vm.update { it.copy(scrubbingPosMs = targetMs) }
                    val now = android.os.SystemClock.uptimeMillis()
                    if (now - lastFineSeekUptimeMs >= 45L) { lastFineSeekUptimeMs = now; playerPool.seekPrecision(item.path, targetMs, exactFrame = false) }
                },
                onHorizontalScrubEnd = { commit ->
                    val target = if (commit) vm.state.value.scrubbingPosMs ?: horizScrubStartMs else horizScrubStartMs
                    playerPool.seekPrecision(item.path, target, exactFrame = commit); positionMs = target
                    vm.update { it.copy(scrubbingPosMs = null, horizontalScrubOriginMs = null, scrubFineMode = false) }
                },
                onHoldSpeedStart = { sp -> vm.update { it.copy(holdSpeed = sp) }; playerPool.setSpeedImmediate(item.path, sp); haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                onHoldSpeedChange = { sp -> vm.update { it.copy(holdSpeed = sp) }; playerPool.setSpeedImmediate(item.path, sp); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                onHoldSpeedEnd = { vm.update { it.copy(holdSpeed = null) }; playerPool.setSpeedImmediate(item.path, ui.playbackSpeed) },
                onEdgeStart = { k -> vm.update { it.copy(edgeHudKind = k, edgeHudValue = readEdgeInitialLevel(context, audioManager, k)) } },
                onEdgeDelta = { k, d ->
                    val curLevel = vm.state.value.edgeHudValue
                    val curBoost = prefs.dspSettings.value.volumeBoost
                    val (nb, nbBoost) = applyEdgeLevelWithBoost(context, audioManager, k, curLevel, curBoost, d)
                    vm.update { it.copy(edgeHudValue = nb) }
                    if (k == EdgeAdjustKind.VOLUME && nbBoost != curBoost) prefs.updateDsp { it.copy(volumeBoost = nbBoost) }
                },
                onEdgeEnd = { vm.update { it.copy(edgeHudKind = null) } },
                onSubtitleCue = { cue -> if (page == currentIndex) vm.update { it.copy(subtitleText = cue) } },
                onVideoDimensions = { w, h -> if (page == currentIndex) vm.update { it.copy(videoWidth = w, videoHeight = h) } },
                assHandler = playerPool.getAssHandler(item.path), videoWidth = ui.videoWidth, videoHeight = ui.videoHeight,
                isActivePage = (page == currentIndex)
            )
            }
        }

        if (!isInPipMode) {
            if (ui.editingLayout) {
                PlayerLayoutEditor(
                    layoutConfig, controlStyle, isLandscapeNow, customPrefs::setLayoutConfig, customPrefs::setControlStyle,
                    onResetAll = { customPrefs.resetLayoutConfig(); customPrefs.resetControlStyle() },
                    onNotify = { msg -> scope.launch { snackbarHost.showSnackbar(msg) } },
                    onDone = { hudTouchEpoch++; vm.update { it.copy(editingLayout = false) } }
                )
            } else if (ui.isTouchLocked) TouchUnlockBadge({ vm.update { it.copy(isTouchLocked = false) } }, Modifier.align(Alignment.TopStart))
            else AnimatedVisibility(visible = !ui.uiHidden, enter = fadeIn(tween(150)), exit = fadeOut(tween(150))) {
                activeVideo?.let { current ->
                    FeedOverlayHud(
                        current, currentIndex, queue.size, ui.activeSort, ui.isPaused, ui.effectiveSpeed, ui.isMuted, loopEnabled,
                        aspectMode, backgroundPlay, ui.mirrored, dspSettings.nightMode, dspSettings.skipSilence, preferSw,
                        ui.orientationMode == OrientationMode.LOCKED, request.fromVault, ui.abLabel, formatRuleSummary(activeRule?.clipStartMs, activeRule?.clipEndMs), ui.sleepMinutesLeft,
                        currentChapterTitle, ui.chapters.size, chapterFractions, ui.waveformBars,
                        ui.scrubbingPosMs ?: positionMs, durationMs, ui.scrubbingPosMs != null,
                        layoutConfig, controlStyle, onOpenLayoutEditor = { vm.update { it.copy(editingLayout = true) } }, onUserInteraction = { hudTouchEpoch++ },
                        onBack = { closeFeedCleanly() }, onHeaderDragExitProgress = onExitDragProgress,
                        onHeaderDragExitEnd = { commit -> if (commit) playerPool.trimToActive(); onExitDragEnd(commit) },
                        onOpenSort = { vm.update { it.copy(activeModal = FeedModal.SORT) } }, onEnterPip = { onEnterPip(ui.videoWidth, ui.videoHeight) },
                        onToggleBackgroundPlay = { prefs.setBackgroundPlay(!backgroundPlay) },
                        onOpenSpeed = { vm.update { it.copy(activeModal = FeedModal.SPEED) } }, onOpenEq = { vm.update { it.copy(activeModal = FeedModal.EQ) } },
                        onToggleLoop = { prefs.setLoopVideo(!loopEnabled) }, onToggleMute = { vm.update { it.copy(isMuted = !it.isMuted) } },
                        onToggleNightMode = { prefs.updateDsp { it.copy(nightMode = !it.nightMode) } },
                        onToggleSkipSilence = { val ns = !dspSettings.skipSilence; prefs.updateDsp { it.copy(skipSilence = ns) }; if (!ns) { vm.update { it.copy(isSkippingSilence = false) }; playerPool.setSpeedImmediate(current.path, ui.effectiveSpeed) } },
                        onToggleMirror = { vm.update { it.copy(mirrored = !it.mirrored) } }, onCycleAbRepeat = { vm.cycleAbRepeat(positionMs) },
                        onOpenSleepTimer = { vm.update { it.copy(activeModal = FeedModal.SLEEP) } }, onOpenBookmarks = { vm.update { it.copy(activeModal = FeedModal.BOOKMARKS) } },
                        onOpenChapters = { vm.update { it.copy(activeModal = FeedModal.CHAPTERS) } }, onOpenTrimExport = { vm.update { it.copy(activeModal = FeedModal.TRIM) } },
                        onScreenshot = { captureActiveScreenshot() },
                        onToggleDecoder = { prefs.setPreferSoftwareDecoder(!preferSw) },
                        onHideUi = { vm.update { it.copy(uiHidden = true) } }, onLockTouch = { vm.update { it.copy(isTouchLocked = true) } },
                        onRotateScreen = { vm.update { it.copy(orientationMode = if (isLandscapeNow) OrientationMode.PORTRAIT else OrientationMode.LANDSCAPE) } },
                        onToggleLockRotation = { vm.update { it.copy(orientationMode = if (it.orientationMode == OrientationMode.LOCKED) OrientationMode.AUTO else OrientationMode.LOCKED) } },
                        onCycleAspect = { prefs.setAspectMode(AspectMode.entries[(aspectMode.ordinal + 1) % AspectMode.entries.size]) },
                        onTogglePlayPause = { vm.togglePlayPause(); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                        onStepFrame = { d -> stepActiveFrame(d); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                        onPrevNext = { d -> val t = (currentIndex + d).coerceIn(0, queue.lastIndex); if (t != currentIndex) scope.launch { pagerState.animateScrollToPage(t) } },
                        onLockInVault = { scope.launch { playerPool.evict(current.path); if (app.trashVault.lockInVault(listOf(current.path)) > 0) { queue.removeAt(currentIndex); vm.bumpPool(); if (queue.isEmpty()) onClose() else snackbarHost.showSnackbar("Encrypted in Private Vault") } } },
                        onRename = { vm.update { it.copy(renameTarget = current) } }, onDelete = { vm.update { it.copy(deleteTarget = current) } },
                        onOpenRule = { vm.update { it.copy(activeModal = FeedModal.RULE) } }, onAddToPlaylist = { vm.update { it.copy(activeModal = FeedModal.PLAYLIST) } },
                        onOpenTracks = { vm.update { it.copy(activeModal = FeedModal.TRACKS) } },
                        onRateVideo = { stars -> vm.updateRatingInQueue(current.path, stars); scope.launch { repository.setRating(current.path, stars) }; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                        onOpenInfo = { vm.update { it.copy(activeModal = FeedModal.INFO) } }, onShare = { if (!request.fromVault) StorageAccess.shareFile(context, current.path) },
                        onOpenLyrics = { vm.update { it.copy(activeModal = FeedModal.LYRICS) } }, onToggleStatsHud = { vm.update { it.copy(showStatsHud = !it.showStatsHud) } }, onToggleFrameTools = { vm.update { it.copy(showFrameTools = !it.showFrameTools) } }, onCaptureScreenshot = { captureActiveScreenshot() },
                        onScrubStart = { f -> vm.update { it.copy(scrubbingPosMs = (f * durationMs.coerceAtLeast(1L)).toLong()) } },
                        onScrubMove = { f ->
                            val p = (f * durationMs.coerceAtLeast(1L)).toLong()
                            vm.update { it.copy(scrubbingPosMs = p) }
                            val fine = vm.state.value.scrubFineMode
                            val now = android.os.SystemClock.uptimeMillis()
                            if (!fine || now - lastFineSeekUptimeMs >= 75L) {
                                lastFineSeekUptimeMs = now
                                playerPool.seekPrecision(current.path, p, exactFrame = fine)
                            }
                        },
                        onScrubFineModeChanged = { fine -> vm.update { it.copy(scrubFineMode = fine) }; if (fine) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                        onScrubEnd = { vm.state.value.scrubbingPosMs?.let { t -> playerPool.seekPrecision(current.path, t, true); positionMs = t }; vm.update { it.copy(scrubbingPosMs = null, scrubFineMode = false) } },
                        castButton = {
                            // Hard-unmount AndroidView (MediaRouteButton) on Hide UI / Lock; its fixed-size
                            // container in PlayerHudActionRenderer keeps neighboring icons and title completely still.
                            if (!ui.uiHidden && !ui.isTouchLocked && !request.fromVault) {
                                com.localreel.app.feature.cast.CastRouteActionButton()
                            }
                        },
                        showStatsHud = ui.showStatsHud,
                        showFrameTools = ui.showFrameTools
                    )
                }
            }

            ResumePlaybackBanner(ui.resumeBannerMs, !ui.isTouchLocked && !ui.uiHidden && !ui.editingLayout, { val s = activeRule?.clipStartMs ?: 0L; activeVideo?.let { playerPool.seekPrecision(it.path, s, false) }; positionMs = s; vm.update { it.copy(resumeBannerMs = null) } }, Modifier.align(Alignment.BottomCenter))
            if (!ui.editingLayout) PlayerStatusHud(behavior, ui.uiHidden)
            if (!ui.editingLayout) GestureFeedbackLayer(ui.isPaused, ui.pauseBurstVisible, ui.holdSpeed, ui.isSkippingSilence, ui.seekFeedbackSec, ui.scrubbingPosMs, ui.horizontalScrubOriginMs, ui.scrubFineMode, ui.previewBitmap, scrubChapterTitle, ui.edgeHudKind, ui.edgeHudValue, dspSettings.volumeBoost, durationMs, ui.subtitleText, subSize, subBox, ui.uiHidden)
            if (castState.isCastingActive && !ui.uiHidden && !ui.isTouchLocked) com.localreel.app.feature.cast.CastActiveOverlay(state = castState, canPrev = currentIndex > 0, canNext = currentIndex + 1 in queue.indices, onTogglePlayPause = { app.castController.togglePlayPause() }, onSeekTo = { app.castController.seekTo(it) }, onSeekBy = { app.castController.seekBy(it) }, onPrev = { scope.launch { if (currentIndex > 0) pagerState.animateScrollToPage(currentIndex - 1) } }, onNext = { scope.launch { if (currentIndex + 1 in queue.indices) pagerState.animateScrollToPage(currentIndex + 1) } }, onStopCasting = { app.castController.stopCasting() }, modifier = Modifier.align(Alignment.Center))
            PlaybackStatsHud(visible = ui.showStatsHud && !ui.uiHidden && !ui.isTouchLocked, activePath = activeVideo?.path, playerPool = playerPool, preferSwDecoder = preferSw, routeState = routeState, dsp = effectiveDsp, libassEnabled = libassEnabled, poolEpoch = ui.poolEpoch, onDismiss = { vm.update { it.copy(showStatsHud = false) } }, modifier = Modifier.align(Alignment.TopStart))
            FrameStepControlsBar(visible = ui.showFrameTools && !ui.uiHidden && !ui.isTouchLocked, positionMs = positionMs, frameRate = activePlayer?.videoFormat?.frameRate ?: -1f, capturingScreenshot = capturingShot, onStepBack = { stepActiveFrame(-1) }, onStepForward = { stepActiveFrame(1) }, onCaptureScreenshot = { captureActiveScreenshot() }, onClose = { vm.update { it.copy(showFrameTools = false) } }, modifier = Modifier.align(Alignment.BottomCenter))
            SnackbarHost(snackbarHost, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 110.dp))
        }
    }

    if (ui.activeModal == FeedModal.LYRICS && activeVideo != null) {
        LyricsSheet(mediaPath = activeVideo.path, trackTitle = activeVideo.displayName, durationMs = durationMs, positionMs = positionMs, embeddedLyrics = embeddedLyrics, onSeekTo = { playerPool.seekPrecision(activeVideo.path, it, false); positionMs = it }, onDismiss = { vm.dismissModals() })
    }
    FeedModalsHost(
        prefs, routeState, playerPool, activeVideo, activePlayer, ui.activeSort, ui.sortDesc, ui.playbackSpeed, ui.sleepMinutesLeft, positionMs, durationMs, videoBookmarks, ui.chapters, ui.activeModal, ui.renameTarget, ui.deleteTarget,
        onSelectSort = { ns, nd -> prefs.setSortOption(ns); prefs.setSortDescending(nd); vm.replaceQueue(repository.sortVideoItems(queue.toList(), ns, nd, System.currentTimeMillis()), ns, nd); scope.launch { pagerState.scrollToPage(0) } },
        onSelectSpeed = { sp -> vm.update { it.copy(playbackSpeed = sp) }; activeVideo?.let { playerPool.setSpeedImmediate(it.path, sp) } },
        onSelectSleep = { mins -> vm.update { it.copy(sleepEndAtMs = mins?.let { System.currentTimeMillis() + it * 60_000L }) } },
        onAddBookmark = { activeVideo?.let { v -> scope.launch { repository.addBookmark(v.path, v.name, positionMs) } } },
        onJumpTime = { ms -> activeVideo?.let { v -> playerPool.seekPrecision(v.path, ms, true); positionMs = ms } },
        onDeleteBookmark = { id -> scope.launch { repository.deleteBookmark(id) } },
        onPickExternalSubtitle = { subtitlePicker.launch(arrayOf("*/*")) },
        onSaveRule = { mode, s, e -> activeVideo?.let { v -> scope.launch { app.playbackRules.saveRule(PlaybackRuleEntity.videoKey(v.path), PlaybackRuleEntity.TYPE_VIDEO, mode, s, e); if (s != null && positionMs < s) { playerPool.seekPrecision(v.path, s, false); positionMs = s }; snackbarHost.showSnackbar("Saved playback rule") } } },
        onNotify = { msg -> scope.launch { snackbarHost.showSnackbar(msg) } },
        onConfirmRename = { t, n -> vm.update { it.copy(renameTarget = null) }; scope.launch { renameClipInQueue(app, vm.queue, t, n, snackbarHost, vm::registerInPlaceRename) { vm.bumpPool() } } },
        onConfirmDelete = { t -> vm.update { it.copy(deleteTarget = null) }; scope.launch { trashClipInQueue(app, vm.queue, t, snackbarHost, { vm.bumpPool() }, onClose) } },
        onPreviewFrom = { ms ->
            if (!castState.isCastingActive) activeVideo?.let { v ->
                playerPool.seekPrecision(v.path, ms, true); positionMs = ms
                trimPlaybackOverride = true
                playerPool.getBoundPlayer(v.path)?.playWhenReady = true
            }
        },
        onPausePreview = { restorePlayback ->
            trimPlaybackOverride = if (restorePlayback) null else false
            activeVideo?.let { v ->
                val player = playerPool.getBoundPlayer(v.path)
                if (player != null) {
                    player.playWhenReady = restorePlayback && !ui.isPaused && !modalPaused &&
                        !castState.isCastingActive && player.playbackState != androidx.media3.common.Player.STATE_ENDED
                }
            }
        },
        canPreview = !castState.isCastingActive,
        isMuted = ui.isMuted,
        onDismissAll = {
            trimPlaybackOverride = null
            vm.dismissModals()
        }
    )
}
