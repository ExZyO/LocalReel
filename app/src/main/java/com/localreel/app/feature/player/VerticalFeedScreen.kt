package com.localreel.app.feature.player

import android.content.Context
import android.content.res.Configuration
import android.media.AudioManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localreel.app.LocalReelApp
import com.localreel.app.core.model.AspectMode
import com.localreel.app.core.model.FeedLaunchRequest
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.util.StorageAccess
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

private enum class FeedModal { NONE, SORT, TRACKS, SPEED, EQ, SLEEP, BOOKMARKS, INFO }

@Composable
fun VerticalFeedScreen(app: LocalReelApp, request: FeedLaunchRequest, onClose: () -> Unit) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val isLandscapeNow = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    val prefs = app.prefs
    val repository = app.repository
    val playerPool = app.playerPool

    val loopEnabled by prefs.loopVideo.collectAsStateWithLifecycle()
    val aspectMode by prefs.aspectMode.collectAsStateWithLifecycle()
    val edgeGestures by prefs.edgeGestures.collectAsStateWithLifecycle()
    val backgroundPlay by prefs.backgroundPlay.collectAsStateWithLifecycle()
    val preferSw by prefs.preferSoftwareDecoder.collectAsStateWithLifecycle()
    val dspSettings by prefs.dspSettings.collectAsStateWithLifecycle()

    val queue = remember(request) { request.videos.toMutableStateList() }
    var activeSort by remember(request) { mutableStateOf(request.sortOption) }
    var sortDesc by remember(request) { mutableStateOf(request.sortDescending) }
    var isPaused by remember { mutableStateOf(false) }
    var pauseBurstVisible by remember { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }
    var uiHidden by remember { mutableStateOf(false) }
    var isTouchLocked by remember { mutableStateOf(false) }
    var mirrored by remember { mutableStateOf(false) }
    var playbackSpeed by remember { mutableFloatStateOf(1f) }
    var orientationMode by remember { mutableStateOf(OrientationMode.AUTO) }

    var abPointA by remember { mutableStateOf<Long?>(null) }
    var abPointB by remember { mutableStateOf<Long?>(null) }
    var sleepEndAtMs by remember { mutableStateOf<Long?>(null) }
    var resumeBannerMs by remember { mutableStateOf<Long?>(null) }

    var seekFeedbackSec by remember { mutableStateOf<Int?>(null) }
    var seekFeedbackToken by remember { mutableIntStateOf(0) }
    var gestureScrubPosMs by remember { mutableStateOf<Long?>(null) }
    var gestureScrubStartMs by remember { mutableLongStateOf(0L) }
    var gestureFineMode by remember { mutableStateOf(false) }
    var edgeHudKind by remember { mutableStateOf<EdgeAdjustKind?>(null) }
    var edgeHudValue by remember { mutableFloatStateOf(0.5f) }
    var subtitleText by remember { mutableStateOf("") }
    var scrubbingPosMs by remember { mutableStateOf<Long?>(null) }

    var activeModal by remember { mutableStateOf(FeedModal.NONE) }
    var renameTarget by remember { mutableStateOf<VideoItem?>(null) }
    var deleteTarget by remember { mutableStateOf<VideoItem?>(null) }
    var poolEpoch by remember { mutableIntStateOf(0) }

    val pagerState = rememberPagerState(initialPage = request.startIndex.coerceIn(0, (queue.size - 1).coerceAtLeast(0)), pageCount = { queue.size })
    val currentIndex = pagerState.currentPage.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
    val activeVideo = queue.getOrNull(currentIndex)
    val activePlayer = activeVideo?.let { playerPool.getBoundPlayer(it.path) }
    val videoBookmarks by remember(activeVideo?.path) {
        activeVideo?.path?.let { repository.observeBookmarksForVideo(it) } ?: flowOf(emptyList())
    }.collectAsStateWithLifecycle(emptyList())

    var positionMs by remember(activeVideo?.path) { mutableLongStateOf(0L) }
    var durationMs by remember(activeVideo?.path) { mutableLongStateOf(activeVideo?.durationMs ?: 0L) }

    BackHandler { if (isTouchLocked) isTouchLocked = false else { if (!backgroundPlay) playerPool.pauseAll(); onClose() } }
    FeedSystemEffects(uiHidden, isPaused, orientationMode)
    FeedLifecycleSync(app, activeVideo, backgroundPlay) { poolEpoch++ }
    FeedProgressLoop(
        app, activeVideo?.path, scrubbingPosMs != null || gestureScrubPosMs != null,
        loopEnabled, abPointA, abPointB, sleepEndAtMs, poolEpoch,
        onPosition = { positionMs = it }, onDuration = { durationMs = it },
        onSleepTriggered = { isPaused = true; sleepEndAtMs = null },
        onAutoNext = { if (currentIndex + 1 < queue.size) scope.launch { pagerState.animateScrollToPage(currentIndex + 1) } }
    )

    LaunchedEffect(activeVideo, currentIndex, isPaused, backgroundPlay) {
        app.updateActiveSession(request.copy(videos = queue.toList().toImmutableList(), startIndex = currentIndex), activeVideo, !isPaused)
        if (backgroundPlay) BackgroundPlaybackService.startOrUpdate(context) else BackgroundPlaybackService.stop(context)
    }

    LaunchedEffect(currentIndex, activeVideo?.path) {
        isPaused = false; subtitleText = ""; scrubbingPosMs = null; abPointA = null; abPointB = null
        val v = activeVideo ?: return@LaunchedEffect
        repository.recordPlayStart(v.path)
        val explicitPos = if (currentIndex == request.startIndex) request.startPositionMs else null
        val resumePos = explicitPos ?: v.lastPositionMs.takeIf { it > 3_000L && (v.durationMs <= 0L || it < v.durationMs - 3_000L) }
        if (resumePos != null) {
            delay(120L); playerPool.seekPrecision(v.path, resumePos, exactFrame = false)
            if (explicitPos == null) { resumeBannerMs = resumePos; delay(4_000L); resumeBannerMs = null }
        } else resumeBannerMs = null
    }
    LaunchedEffect(seekFeedbackToken) { if (seekFeedbackToken > 0) { delay(650L); seekFeedbackSec = null } }

    val windowPaths = remember(currentIndex, queue.size, activeVideo?.path, poolEpoch) {
        buildSet {
            if (currentIndex - 1 in queue.indices) add(queue[currentIndex - 1].path)
            if (currentIndex in queue.indices) add(queue[currentIndex].path)
            if (currentIndex + 1 in queue.indices) add(queue[currentIndex + 1].path)
        }
    }

    val modalPaused = renameTarget != null || deleteTarget != null
    LaunchedEffect(windowPaths, activeVideo?.path, isPaused, modalPaused, loopEnabled, playbackSpeed, isMuted, dspSettings, preferSw, poolEpoch) {
        playerPool.syncWindow(windowPaths, activeVideo?.path, !isPaused && !modalPaused, loopEnabled, playbackSpeed, isMuted, dspSettings, preferSw)
    }

    if (queue.isEmpty()) { LaunchedEffect(Unit) { onClose() }; return }
    val abLabel = when { abPointA != null && abPointB != null -> "A-B ON"; abPointA != null -> "Set B"; else -> null }
    val sleepMinutesLeft = sleepEndAtMs?.let { ((it - System.currentTimeMillis()) / 60_000L).toInt().coerceAtLeast(1) }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        VerticalPager(
            state = pagerState, userScrollEnabled = !isTouchLocked && gestureScrubPosMs == null,
            beyondViewportPageCount = 1, key = { idx -> queue.getOrNull(idx)?.path ?: idx }, modifier = Modifier.fillMaxSize()
        ) { page ->
            val item = queue.getOrNull(page) ?: return@VerticalPager
            FeedPageContent(
                item, playerPool.getBoundPlayer(item.path), aspectMode, mirrored, edgeGestures, isTouchLocked,
                onTapTogglePlay = {
                    if (isTouchLocked) return@FeedPageContent
                    isPaused = !isPaused
                    if (!isPaused) { pauseBurstVisible = true; scope.launch { delay(280L); pauseBurstVisible = false } }
                },
                onDoubleTapSeek = { sec ->
                    val player = playerPool.getBoundPlayer(item.path) ?: return@FeedPageContent
                    val target = (player.currentPosition + sec * 1000L).coerceIn(0L, player.duration.coerceAtLeast(0L))
                    playerPool.seekPrecision(item.path, target, false)
                    positionMs = target; seekFeedbackSec = sec; seekFeedbackToken++
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                },
                onSetUiHidden = { hidden -> if (uiHidden != hidden) { uiHidden = hidden; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) } },
                onScrubStart = { fine ->
                    val cur = playerPool.getBoundPlayer(item.path)?.currentPosition ?: positionMs
                    gestureScrubStartMs = cur; gestureScrubPosMs = cur; gestureFineMode = fine
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                },
                onScrubDelta = { deltaMs, fine ->
                    val next = ((gestureScrubPosMs ?: positionMs) + deltaMs).coerceIn(0L, durationMs.coerceAtLeast(1L))
                    gestureScrubPosMs = next; gestureFineMode = fine; positionMs = next
                    playerPool.seekPrecision(item.path, next, exactFrame = fine)
                },
                onScrubEnd = { gestureScrubPosMs = null; gestureFineMode = false },
                onEdgeStart = { kind -> edgeHudKind = kind; edgeHudValue = readEdgeInitialLevel(context, audioManager, kind) },
                onEdgeDelta = { kind, delta ->
                    val (nb, nBoost) = applyEdgeLevelWithBoost(context, audioManager, kind, edgeHudValue, dspSettings.volumeBoost, delta)
                    edgeHudValue = nb
                    if (kind == EdgeAdjustKind.VOLUME && nBoost != dspSettings.volumeBoost) prefs.updateDsp { it.copy(volumeBoost = nBoost) }
                },
                onEdgeEnd = { edgeHudKind = null },
                onSubtitleCue = { cue -> if (page == currentIndex) subtitleText = cue }
            )
        }

        if (isTouchLocked) {
            TouchUnlockBadge({ isTouchLocked = false }, Modifier.align(Alignment.TopStart))
        } else {
            AnimatedVisibility(visible = !uiHidden, enter = fadeIn(tween(150)), exit = fadeOut(tween(150))) {
                activeVideo?.let { current ->
                    FeedOverlayHud(
                        current, currentIndex, queue.size, activeSort, isPaused, playbackSpeed, isMuted, loopEnabled,
                        aspectMode, backgroundPlay, mirrored, dspSettings.nightMode, preferSw,
                        orientationMode == OrientationMode.LOCKED, abLabel, sleepMinutesLeft,
                        scrubbingPosMs ?: gestureScrubPosMs ?: positionMs, durationMs, scrubbingPosMs != null,
                        onBack = { if (!backgroundPlay) playerPool.pauseAll(); onClose() },
                        onOpenSort = { activeModal = FeedModal.SORT },
                        onToggleBackgroundPlay = { prefs.setBackgroundPlay(!backgroundPlay) },
                        onOpenSpeed = { activeModal = FeedModal.SPEED }, onOpenEq = { activeModal = FeedModal.EQ },
                        onToggleLoop = { prefs.setLoopVideo(!loopEnabled) }, onToggleMute = { isMuted = !isMuted },
                        onToggleNightMode = { prefs.updateDsp { it.copy(nightMode = !it.nightMode) } },
                        onToggleMirror = { mirrored = !mirrored },
                        onCycleAbRepeat = {
                            when {
                                abPointA == null -> abPointA = positionMs
                                abPointB == null -> if (positionMs > abPointA!! + 300L) abPointB = positionMs else abPointA = null
                                else -> { abPointA = null; abPointB = null }
                            }
                        },
                        onOpenSleepTimer = { activeModal = FeedModal.SLEEP }, onOpenBookmarks = { activeModal = FeedModal.BOOKMARKS },
                        onToggleDecoder = { prefs.setPreferSoftwareDecoder(!preferSw) },
                        onHideUi = { uiHidden = true }, onLockTouch = { isTouchLocked = true },
                        onRotateScreen = { orientationMode = if (isLandscapeNow) OrientationMode.PORTRAIT else OrientationMode.LANDSCAPE },
                        onToggleLockRotation = { orientationMode = if (orientationMode == OrientationMode.LOCKED) OrientationMode.AUTO else OrientationMode.LOCKED },
                        onCycleAspect = { prefs.setAspectMode(AspectMode.entries[(aspectMode.ordinal + 1) % AspectMode.entries.size]) },
                        onTogglePlayPause = { isPaused = !isPaused },
                        onStepFrame = { dir -> positionMs = playerPool.stepFrames(current.path, dir); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                        onPrevNext = { dir ->
                            val target = (currentIndex + dir).coerceIn(0, queue.lastIndex)
                            if (target != currentIndex) scope.launch { pagerState.animateScrollToPage(target) }
                        },
                        onRename = { renameTarget = current }, onDelete = { deleteTarget = current },
                        onOpenTracks = { activeModal = FeedModal.TRACKS }, onOpenInfo = { activeModal = FeedModal.INFO },
                        onShare = { StorageAccess.shareMedia(context, current.path) },
                        onScrubStart = { f -> scrubbingPosMs = (f * durationMs.coerceAtLeast(1L)).toLong() },
                        onScrubMove = { f -> val p = (f * durationMs.coerceAtLeast(1L)).toLong(); scrubbingPosMs = p; playerPool.seekPrecision(current.path, p, false) },
                        onScrubEnd = { scrubbingPosMs?.let { t -> playerPool.seekPrecision(current.path, t, true); positionMs = t }; scrubbingPosMs = null }
                    )
                }
            }
        }

        ResumePlaybackBanner(
            resumeBannerMs, !isTouchLocked,
            onStartOver = { activeVideo?.let { playerPool.seekPrecision(it.path, 0L, false) }; positionMs = 0L; resumeBannerMs = null },
            modifier = Modifier.align(Alignment.BottomCenter)
        )

        GestureFeedbackLayer(
            isPaused, pauseBurstVisible, seekFeedbackSec, gestureScrubPosMs,
            (gestureScrubPosMs ?: gestureScrubStartMs) - gestureScrubStartMs, gestureFineMode,
            edgeHudKind, edgeHudValue, dspSettings.volumeBoost, scrubbingPosMs, durationMs, subtitleText, uiHidden
        )
    }

    FeedModalsHost(
        prefs, playerPool, activeVideo, activePlayer, activeSort, sortDesc, playbackSpeed, sleepMinutesLeft, positionMs, videoBookmarks,
        activeModal == FeedModal.SORT, activeModal == FeedModal.TRACKS, activeModal == FeedModal.SPEED,
        activeModal == FeedModal.EQ, activeModal == FeedModal.SLEEP, activeModal == FeedModal.BOOKMARKS, activeModal == FeedModal.INFO,
        renameTarget, deleteTarget,
        onSelectSort = { newSort, newDesc ->
            activeSort = newSort; sortDesc = newDesc; prefs.setSortOption(newSort); prefs.setSortDescending(newDesc)
            val reordered = repository.sortVideoItems(queue.toList(), newSort, newDesc, System.currentTimeMillis())
            queue.clear(); queue.addAll(reordered); scope.launch { pagerState.scrollToPage(0) }; poolEpoch++
        },
        onSelectSpeed = { playbackSpeed = it },
        onSelectSleep = { mins -> sleepEndAtMs = mins?.let { System.currentTimeMillis() + it * 60_000L } },
        onAddBookmark = { activeVideo?.let { v -> scope.launch { repository.addBookmark(v.path, v.name, positionMs) } } },
        onJumpBookmark = { ms -> activeVideo?.let { v -> playerPool.seekPrecision(v.path, ms, true); positionMs = ms } },
        onDeleteBookmark = { id -> scope.launch { repository.deleteBookmark(id) } },
        onConfirmRename = { t, n ->
            renameTarget = null
            scope.launch {
                val rp = playerPool.evict(t.path)
                repository.renameVideo(t.path, n).onSuccess { u ->
                    val i = queue.indexOfFirst { it.path == t.path }; if (i >= 0) queue[i] = u
                    poolEpoch++; delay(80L); playerPool.getBoundPlayer(u.path)?.seekTo(rp)
                }
            }
        },
        onConfirmDelete = { t ->
            deleteTarget = null
            scope.launch {
                playerPool.evict(t.path)
                if (repository.deleteVideos(listOf(t.path)) > 0) {
                    val i = queue.indexOfFirst { it.path == t.path }; if (i >= 0) queue.removeAt(i)
                    poolEpoch++; if (queue.isEmpty()) onClose()
                }
            }
        },
        onDismissAll = { activeModal = FeedModal.NONE; renameTarget = null; deleteTarget = null }
    )
}
