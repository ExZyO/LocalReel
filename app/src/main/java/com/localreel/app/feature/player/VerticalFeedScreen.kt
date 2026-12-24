package com.localreel.app.feature.player

import android.content.Context
import android.content.res.Configuration
import android.media.AudioManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localreel.app.LocalReelApp
import com.localreel.app.core.model.AspectMode
import com.localreel.app.core.model.ChapterItem
import com.localreel.app.core.model.FeedLaunchRequest
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.ui.formatRuleSummary
import com.localreel.app.core.util.StorageAccess
import com.localreel.app.data.db.PlaybackRuleEntity
import com.localreel.app.feature.export.MediaExportEngine
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

@Composable
fun VerticalFeedScreen(
    app: LocalReelApp,
    request: FeedLaunchRequest,
    isInPipMode: Boolean,
    onEnterPip: (Int, Int) -> Unit,
    onUpdatePipState: (Boolean, Int, Int) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current; val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope(); val snackbarHost = remember { SnackbarHostState() }
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val isLandscapeNow = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    val prefs = app.prefs; val repository = app.repository; val playerPool = app.playerPool
    val loopEnabled by prefs.loopVideo.collectAsStateWithLifecycle(); val globalStartBegin by prefs.startFromBeginning.collectAsStateWithLifecycle(); val aspectMode by prefs.aspectMode.collectAsStateWithLifecycle()
    val rulesMap by app.playbackRules.rules.collectAsStateWithLifecycle()
    val edgeGestures by prefs.edgeGestures.collectAsStateWithLifecycle(); val edgeLandscapeOnly by prefs.edgeLandscapeOnly.collectAsStateWithLifecycle(); val backgroundPlay by prefs.backgroundPlay.collectAsStateWithLifecycle()
    val preferSw by prefs.preferSoftwareDecoder.collectAsStateWithLifecycle(); val dspSettings by prefs.dspSettings.collectAsStateWithLifecycle()
    val routeState by app.audioOutputMonitor.routeState.collectAsStateWithLifecycle()
    val externalSkipToken by app.externalSkipToken.collectAsStateWithLifecycle(); val externalPlayToken by app.externalPlayToggleToken.collectAsStateWithLifecycle()

    val queue = remember(request) { request.videos.toMutableStateList() }
    var activeSort by remember(request) { mutableStateOf(request.sortOption) }; var sortDesc by remember(request) { mutableStateOf(request.sortDescending) }
    var isPaused by remember { mutableStateOf(false) }; var pauseBurstVisible by remember { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }; var uiHidden by remember { mutableStateOf(false) }
    var isTouchLocked by remember { mutableStateOf(false) }; var mirrored by remember { mutableStateOf(false) }
    var playbackSpeed by remember { mutableFloatStateOf(1f) }; var holdSpeed by remember { mutableStateOf<Float?>(null) }
    var isSkippingSilence by remember { mutableStateOf(false) }; var orientationMode by remember { mutableStateOf(OrientationMode.AUTO) }
    var videoW by remember { mutableIntStateOf(16) }; var videoH by remember { mutableIntStateOf(9) }

    var exitProgress by remember { mutableFloatStateOf(0f) }; val animExit by animateFloatAsState(exitProgress, spring(stiffness = Spring.StiffnessMediumLow), label = "exitZoom")

    var abPointA by remember { mutableStateOf<Long?>(null) }; var abPointB by remember { mutableStateOf<Long?>(null) }; var sleepEndAtMs by remember { mutableStateOf<Long?>(null) }
    var resumeBannerMs by remember { mutableStateOf<Long?>(null) }; var seekFeedbackSec by remember { mutableStateOf<Int?>(null) }; var seekFeedbackToken by remember { mutableIntStateOf(0) }
    var edgeHudKind by remember { mutableStateOf<EdgeAdjustKind?>(null) }; var edgeHudValue by remember { mutableFloatStateOf(0.5f) }
    var subtitleText by remember { mutableStateOf("") }; var scrubbingPosMs by remember { mutableStateOf<Long?>(null) }
    var scrubFineMode by remember { mutableStateOf(false) }; var chapters by remember { mutableStateOf<List<ChapterItem>>(emptyList()) }
    var waveformBars by remember { mutableStateOf<FloatArray?>(null) }; var previewBitmap by remember { mutableStateOf<ImageBitmap?>(null) }

    var activeModal by remember { mutableStateOf(FeedModal.NONE) }; var poolEpoch by remember { mutableIntStateOf(0) }
    var renameTarget by remember { mutableStateOf<VideoItem?>(null) }; var deleteTarget by remember { mutableStateOf<VideoItem?>(null) }
    var handledSkipToken by remember { mutableIntStateOf(externalSkipToken) }; var handledPlayToken by remember { mutableIntStateOf(externalPlayToken) }
    val keyAliases = remember(request) { mutableMapOf<String, String>() }; var justRenamedPath by remember { mutableStateOf<String?>(null) }

    val pagerState = rememberPagerState(initialPage = request.startIndex.coerceIn(0, (queue.size - 1).coerceAtLeast(0)), pageCount = { queue.size })
    val currentIndex = pagerState.currentPage.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
    val activeVideo = queue.getOrNull(currentIndex); val activePlayer = activeVideo?.let { playerPool.getBoundPlayer(it.path) }
    val videoBookmarks by remember(activeVideo?.path) { activeVideo?.path?.let { repository.observeBookmarksForVideo(it) } ?: flowOf(emptyList()) }.collectAsStateWithLifecycle(emptyList())

    val activeStableKey = activeVideo?.path?.let { keyAliases[it] ?: it }
    val activeRule = remember(activeVideo?.path, request.sourceCategory, globalStartBegin, rulesMap) { activeVideo?.let { app.playbackRules.resolveEffective(it.path, request.sourceCategory, globalStartBegin) } }
    var positionMs by remember(activeStableKey) { mutableLongStateOf(0L) }; var durationMs by remember(activeStableKey) { mutableLongStateOf(activeVideo?.durationMs ?: 0L) }
    val effectiveSpeed = holdSpeed ?: playbackSpeed

    fun closeFeedCleanly() { if (!backgroundPlay) playerPool.pauseAll(); onClose() }
    fun togglePlayPauseWithPop() {
        isPaused = !isPaused; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (!isPaused) { pauseBurstVisible = true; scope.launch { delay(280L); pauseBurstVisible = false } }
    }

    BackHandler { if (isTouchLocked) isTouchLocked = false else closeFeedCleanly() }
    FeedSystemEffects(uiHidden || isInPipMode, isPaused, if (isInPipMode) OrientationMode.AUTO else orientationMode)
    FeedLifecycleSync(app, activeVideo, backgroundPlay, isInPipMode) { poolEpoch++ }
    FeedMediaMetadataEffects(
        app, request, currentIndex, activeVideo, scrubbingPosMs,
        consumeRenamedPath = { p -> (justRenamedPath == p).also { if (it) justRenamedPath = null } },
        onResetClipUi = { isPaused = false; holdSpeed = null; subtitleText = ""; scrubbingPosMs = null; scrubFineMode = false; abPointA = null; abPointB = null; isSkippingSilence = false },
        onChaptersLoaded = { chapters = it }, onWaveformLoaded = { waveformBars = it },
        onResumeBanner = { resumeBannerMs = it }, onPreviewBitmap = { previewBitmap = it }
    )
    FeedProgressLoop(
        app, activeVideo?.path, playbackSpeed, holdSpeed != null, dspSettings.skipSilence, scrubbingPosMs != null,
        loopEnabled, abPointA, abPointB, activeRule?.clipStartMs, activeRule?.clipEndMs, sleepEndAtMs, poolEpoch,
        onPosition = { positionMs = it }, onDuration = { durationMs = it }, onSkippingSilence = { isSkippingSilence = it },
        onExternalPlayStateChange = { playing -> if (isInPipMode && playing == isPaused) isPaused = !playing },
        onSleepTriggered = { isPaused = true; sleepEndAtMs = null },
        onAutoNext = { if (currentIndex + 1 < queue.size) scope.launch { pagerState.animateScrollToPage(currentIndex + 1) } }
    )

    val waitingExternalSkip = externalSkipToken != handledSkipToken
    LaunchedEffect(externalSkipToken) {
        if (externalSkipToken != handledSkipToken) { app.activeSession.value?.startIndex?.takeIf { it in queue.indices && it != pagerState.currentPage }?.let { pagerState.scrollToPage(it) }; handledSkipToken = externalSkipToken }
    }
    LaunchedEffect(externalPlayToken) { if (externalPlayToken != handledPlayToken) { handledPlayToken = externalPlayToken; isPaused = !app.isActivePlaying.value } }
    LaunchedEffect(activeVideo, currentIndex, isPaused, backgroundPlay, loopEnabled, effectiveSpeed, videoW, videoH, waitingExternalSkip) {
        if (waitingExternalSkip) return@LaunchedEffect
        app.activePlaybackSpeed = effectiveSpeed
        app.updateActiveSession(request.copy(videos = queue.toList().toImmutableList(), startIndex = currentIndex), activeVideo, !isPaused)
        onUpdatePipState(!isPaused && activeVideo != null, videoW, videoH)
        if (backgroundPlay) BackgroundPlaybackService.startOrUpdate(context) else BackgroundPlaybackService.stop(context)
    }
    LaunchedEffect(seekFeedbackToken) { if (seekFeedbackToken > 0) { delay(650L); seekFeedbackSec = null } }

    val windowPaths = remember(currentIndex, queue.size, activeVideo?.path, poolEpoch) { buildWindowPaths(queue, currentIndex) }
    val modalPaused = deleteTarget != null
    LaunchedEffect(windowPaths, activeVideo?.path, isPaused, modalPaused, loopEnabled, effectiveSpeed, isMuted, dspSettings, preferSw, poolEpoch, waitingExternalSkip) {
        if (!waitingExternalSkip) playerPool.syncWindow(windowPaths, activeVideo?.path, !isPaused && !modalPaused, loopEnabled, effectiveSpeed, isMuted, dspSettings, preferSw)
    }

    if (queue.isEmpty()) { LaunchedEffect(Unit) { onClose() }; return }
    val abLabel = when { abPointA != null && abPointB != null -> "A-B ON"; abPointA != null -> "Set B"; else -> null }; val sleepMinutesLeft = sleepEndAtMs?.let { ((it - System.currentTimeMillis()) / 60_000L).toInt().coerceAtLeast(1) }
    val chapterFractions = remember(chapters, durationMs) { if (durationMs > 0L) chapters.map { (it.startMs.toFloat() / durationMs).coerceIn(0f, 1f) } else emptyList() }
    val currentChapterTitle = remember(chapters, positionMs) { chapters.lastOrNull { it.startMs <= positionMs + 500L }?.title }; val scrubChapterTitle = remember(chapters, scrubbingPosMs) { scrubbingPosMs?.let { t -> chapters.lastOrNull { it.startMs <= t + 500L }?.title } }

    Box(
        modifier = Modifier.fillMaxSize().graphicsLayer {
            val s = (1f - animExit * 0.22f).coerceIn(0.75f, 1f)
            scaleX = s; scaleY = s; translationY = animExit * 180f; alpha = (1f - animExit * 0.35f).coerceIn(0.5f, 1f)
        }.clip(RoundedCornerShape((animExit * 22f).dp)).background(Color.Black)
    ) {
        VerticalPager(
            state = pagerState, userScrollEnabled = !isTouchLocked && !isInPipMode,
            beyondViewportPageCount = 1, key = { idx -> queue.getOrNull(idx)?.path?.let { keyAliases[it] ?: it } ?: idx }, modifier = Modifier.fillMaxSize()
        ) { page ->
            val item = queue.getOrNull(page) ?: return@VerticalPager
            FeedPageContent(
                item, playerPool.getBoundPlayer(item.path), if (isInPipMode) AspectMode.FIT else aspectMode, mirrored, edgeGestures && (!edgeLandscapeOnly || isLandscapeNow), isTouchLocked || isInPipMode, uiHidden,
                isPagerScrolling = { pagerState.isScrollInProgress || kotlin.math.abs(pagerState.currentPageOffsetFraction) > 0.005f },
                onSingleTapToggleUi = { uiHidden = !uiHidden },
                onDoubleTapCenterPlayPause = { togglePlayPauseWithPop() },
                onDoubleTapSeek = { sec ->
                    val p = playerPool.getBoundPlayer(item.path) ?: return@FeedPageContent
                    val t = (p.currentPosition + sec * 1000L).coerceIn(0L, p.duration.coerceAtLeast(0L))
                    playerPool.seekPrecision(item.path, t, false); positionMs = t; seekFeedbackSec = sec; seekFeedbackToken++; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                },
                onPinchExitProgress = { exitProgress = it },
                onPinchExitCommit = { commit -> if (commit) closeFeedCleanly() else exitProgress = 0f },
                onHoldSpeedStart = { sp -> holdSpeed = sp; playerPool.setSpeedImmediate(item.path, sp); haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                onHoldSpeedChange = { sp -> holdSpeed = sp; playerPool.setSpeedImmediate(item.path, sp); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                onHoldSpeedEnd = { holdSpeed = null; playerPool.setSpeedImmediate(item.path, playbackSpeed) },
                onEdgeStart = { k -> edgeHudKind = k; edgeHudValue = readEdgeInitialLevel(context, audioManager, k) },
                onEdgeDelta = { k, d ->
                    val (nb, nbBoost) = applyEdgeLevelWithBoost(context, audioManager, k, edgeHudValue, dspSettings.volumeBoost, d); edgeHudValue = nb
                    if (k == EdgeAdjustKind.VOLUME && nbBoost != dspSettings.volumeBoost) prefs.updateDsp { it.copy(volumeBoost = nbBoost) }
                },
                onEdgeEnd = { edgeHudKind = null },
                onSubtitleCue = { cue -> if (page == currentIndex) subtitleText = cue },
                onVideoDimensions = { w, h -> if (page == currentIndex) { videoW = w; videoH = h } }
            )
        }

        if (!isInPipMode) {
            if (isTouchLocked) TouchUnlockBadge({ isTouchLocked = false }, Modifier.align(Alignment.TopStart))
            else AnimatedVisibility(visible = !uiHidden, enter = fadeIn(tween(150)), exit = fadeOut(tween(150))) {
                activeVideo?.let { current ->
                    FeedOverlayHud(
                        current, currentIndex, queue.size, activeSort, isPaused, effectiveSpeed, isMuted, loopEnabled,
                        aspectMode, backgroundPlay, mirrored, dspSettings.nightMode, dspSettings.skipSilence, preferSw,
                        orientationMode == OrientationMode.LOCKED, request.fromVault, abLabel, formatRuleSummary(activeRule?.clipStartMs, activeRule?.clipEndMs), sleepMinutesLeft,
                        currentChapterTitle, chapters.size, chapterFractions, waveformBars,
                        scrubbingPosMs ?: positionMs, durationMs, scrubbingPosMs != null,
                        onBack = { closeFeedCleanly() },
                        onHeaderDragExitProgress = { exitProgress = it },
                        onHeaderDragExitEnd = { commit -> if (commit) closeFeedCleanly() else exitProgress = 0f },
                        onOpenSort = { activeModal = FeedModal.SORT }, onEnterPip = { onEnterPip(videoW, videoH) },
                        onToggleBackgroundPlay = { prefs.setBackgroundPlay(!backgroundPlay) },
                        onOpenSpeed = { activeModal = FeedModal.SPEED }, onOpenEq = { activeModal = FeedModal.EQ },
                        onToggleLoop = { prefs.setLoopVideo(!loopEnabled) }, onToggleMute = { isMuted = !isMuted },
                        onToggleNightMode = { prefs.updateDsp { it.copy(nightMode = !it.nightMode) } },
                        onToggleSkipSilence = { val ns = !dspSettings.skipSilence; prefs.updateDsp { it.copy(skipSilence = ns) }; if (!ns) { isSkippingSilence = false; playerPool.setSpeedImmediate(current.path, effectiveSpeed) } },
                        onToggleMirror = { mirrored = !mirrored },
                        onCycleAbRepeat = { val a = abPointA; if (a == null) abPointA = positionMs else if (abPointB == null) { if (positionMs > a + 300L) abPointB = positionMs else abPointA = null } else { abPointA = null; abPointB = null } },
                        onOpenSleepTimer = { activeModal = FeedModal.SLEEP }, onOpenBookmarks = { activeModal = FeedModal.BOOKMARKS },
                        onOpenChapters = { activeModal = FeedModal.CHAPTERS }, onOpenTrimExport = { activeModal = FeedModal.TRIM },
                        onScreenshot = {
                            scope.launch { MediaExportEngine.captureFramePng(context, current.path, positionMs).onSuccess { snackbarHost.showSnackbar("Saved PNG: ${it.name}") }.onFailure { snackbarHost.showSnackbar(it.message ?: "Capture failed") } }
                        },
                        onToggleDecoder = { prefs.setPreferSoftwareDecoder(!preferSw) },
                        onHideUi = { uiHidden = true }, onLockTouch = { isTouchLocked = true },
                        onRotateScreen = { orientationMode = if (isLandscapeNow) OrientationMode.PORTRAIT else OrientationMode.LANDSCAPE },
                        onToggleLockRotation = { orientationMode = if (orientationMode == OrientationMode.LOCKED) OrientationMode.AUTO else OrientationMode.LOCKED },
                        onCycleAspect = { prefs.setAspectMode(AspectMode.entries[(aspectMode.ordinal + 1) % AspectMode.entries.size]) },
                        onTogglePlayPause = { togglePlayPauseWithPop() },
                        onStepFrame = { d -> positionMs = playerPool.stepFrames(current.path, d); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                        onPrevNext = { d -> val t = (currentIndex + d).coerceIn(0, queue.lastIndex); if (t != currentIndex) scope.launch { pagerState.animateScrollToPage(t) } },
                        onLockInVault = {
                            scope.launch { playerPool.evict(current.path); if (app.trashVault.lockInVault(listOf(current.path)) > 0) { queue.removeAt(currentIndex); poolEpoch++; if (queue.isEmpty()) onClose() else snackbarHost.showSnackbar("Locked in Private Vault") } }
                        },
                        onRename = { renameTarget = current }, onDelete = { deleteTarget = current }, onOpenRule = { activeModal = FeedModal.RULE },
                        onOpenTracks = { activeModal = FeedModal.TRACKS },
                        onRateVideo = { stars ->
                            queue.indexOfFirst { it.path == current.path }.takeIf { it >= 0 }?.let { queue[it] = current.copy(rating = stars) }
                            scope.launch { repository.setRating(current.path, stars) }; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        },
                        onOpenInfo = { activeModal = FeedModal.INFO }, onShare = { StorageAccess.shareFile(context, current.path) },
                        onScrubStart = { f -> scrubbingPosMs = (f * durationMs.coerceAtLeast(1L)).toLong() },
                        onScrubMove = { f -> val p = (f * durationMs.coerceAtLeast(1L)).toLong(); scrubbingPosMs = p; playerPool.seekPrecision(current.path, p, exactFrame = scrubFineMode) },
                        onScrubFineModeChanged = { fine -> scrubFineMode = fine; if (fine) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                        onScrubEnd = { scrubbingPosMs?.let { t -> playerPool.seekPrecision(current.path, t, true); positionMs = t }; scrubbingPosMs = null; scrubFineMode = false }
                    )
                }
            }

            ResumePlaybackBanner(resumeBannerMs, !isTouchLocked, { val s = activeRule?.clipStartMs ?: 0L; activeVideo?.let { playerPool.seekPrecision(it.path, s, false) }; positionMs = s; resumeBannerMs = null }, Modifier.align(Alignment.BottomCenter))
            GestureFeedbackLayer(
                isPaused, pauseBurstVisible, holdSpeed, isSkippingSilence, seekFeedbackSec,
                scrubbingPosMs, scrubFineMode, previewBitmap, scrubChapterTitle,
                edgeHudKind, edgeHudValue, dspSettings.volumeBoost, durationMs, subtitleText, uiHidden
            )
            SnackbarHost(snackbarHost, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 110.dp))
        }
    }

    FeedModalsHost(
        prefs, routeState, playerPool, activeVideo, activePlayer, activeSort, sortDesc, playbackSpeed, sleepMinutesLeft, positionMs, durationMs, videoBookmarks, chapters,
        activeModal == FeedModal.SORT, activeModal == FeedModal.TRACKS, activeModal == FeedModal.SPEED, activeModal == FeedModal.EQ,
        activeModal == FeedModal.SLEEP, activeModal == FeedModal.BOOKMARKS, activeModal == FeedModal.CHAPTERS, activeModal == FeedModal.TRIM, activeModal == FeedModal.INFO, activeModal == FeedModal.RULE,
        renameTarget, deleteTarget,
        onSelectSort = { ns, nd ->
            activeSort = ns; sortDesc = nd; prefs.setSortOption(ns); prefs.setSortDescending(nd)
            val reordered = repository.sortVideoItems(queue.toList(), ns, nd, System.currentTimeMillis())
            queue.clear(); queue.addAll(reordered); scope.launch { pagerState.scrollToPage(0) }; poolEpoch++
        },
        onSelectSpeed = { playbackSpeed = it },
        onSelectSleep = { mins -> sleepEndAtMs = mins?.let { System.currentTimeMillis() + it * 60_000L } },
        onAddBookmark = { activeVideo?.let { v -> scope.launch { repository.addBookmark(v.path, v.name, positionMs) } } },
        onJumpTime = { ms -> activeVideo?.let { v -> playerPool.seekPrecision(v.path, ms, true); positionMs = ms } },
        onDeleteBookmark = { id -> scope.launch { repository.deleteBookmark(id) } },
        onSaveRule = { mode, s, e ->
            activeVideo?.let { v -> scope.launch { app.playbackRules.saveRule(PlaybackRuleEntity.videoKey(v.path), PlaybackRuleEntity.TYPE_VIDEO, mode, s, e); if (s != null && positionMs < s) { playerPool.seekPrecision(v.path, s, false); positionMs = s }; snackbarHost.showSnackbar("Saved playback rule") } }
        },
        onConfirmRename = { t, n ->
            renameTarget = null
            scope.launch { renameClipInQueue(app, queue, t, n, snackbarHost, { o, p -> keyAliases[p] = keyAliases[o] ?: o; justRenamedPath = p }) { poolEpoch++ } }
        },
        onConfirmDelete = { t -> deleteTarget = null; scope.launch { trashClipInQueue(app, queue, t, snackbarHost, { poolEpoch++ }, onClose) } },
        onDismissAll = { activeModal = FeedModal.NONE; renameTarget = null; deleteTarget = null }
    )
}
