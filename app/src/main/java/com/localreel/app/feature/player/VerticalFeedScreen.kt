package com.localreel.app.feature.player

import android.content.Context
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.localreel.app.core.model.FeedLaunchRequest
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.util.StorageAccess
import com.localreel.app.data.prefs.AppPrefs
import com.localreel.app.data.scanner.VideoRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private val SPEED_STEPS = floatArrayOf(1f, 1.25f, 1.5f, 2f)

@Composable
fun VerticalFeedScreen(
    request: FeedLaunchRequest,
    repository: VideoRepository,
    prefs: AppPrefs,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    val loopEnabled by prefs.loopVideo.collectAsStateWithLifecycle()
    val fillScreen by prefs.fillScreen.collectAsStateWithLifecycle()
    val edgeGestures by prefs.edgeGestures.collectAsStateWithLifecycle()
    val volumeBoost by prefs.volumeBoost.collectAsStateWithLifecycle()
    val autoLevel by prefs.autoLevel.collectAsStateWithLifecycle()
    val nightMode by prefs.nightMode.collectAsStateWithLifecycle()

    val queue = remember(request) { request.videos.toMutableStateList() }
    var activeSort by remember(request) { mutableStateOf(request.sortOption) }
    var isPaused by remember { mutableStateOf(false) }
    var pauseBurstVisible by remember { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }
    var isSpeedBoosted by remember { mutableStateOf(false) }
    var uiHidden by remember { mutableStateOf(false) }
    var baseSpeedIndex by remember { mutableIntStateOf(0) }
    var seekFeedbackSec by remember { mutableStateOf<Int?>(null) }
    var seekFeedbackToken by remember { mutableIntStateOf(0) }
    var edgeHudKind by remember { mutableStateOf<EdgeAdjustKind?>(null) }
    var edgeHudValue by remember { mutableFloatStateOf(0.5f) }
    var subtitleText by remember { mutableStateOf("") }
    var scrubbingPosMs by remember { mutableStateOf<Long?>(null) }

    var showSortSheet by remember { mutableStateOf(false) }
    var showTracksSheet by remember { mutableStateOf(false) }
    var showBoostSheet by remember { mutableStateOf(false) }
    var showInfoSheet by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<VideoItem?>(null) }
    var deleteTarget by remember { mutableStateOf<VideoItem?>(null) }
    var poolEpoch by remember { mutableIntStateOf(0) }

    val pagerState = rememberPagerState(
        initialPage = request.startIndex.coerceIn(0, (queue.size - 1).coerceAtLeast(0)),
        pageCount = { queue.size }
    )
    val playerPool = remember { ReelPlayerPool(context) }

    BackHandler(onBack = onClose)
    FeedSystemEffects(uiHidden = uiHidden, isPaused = isPaused)

    DisposableEffect(lifecycleOwner, playerPool) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> playerPool.pauseAll()
                Lifecycle.Event.ON_STOP -> playerPool.releaseAll()
                Lifecycle.Event.ON_START -> { playerPool.reopenIfNeeded(); poolEpoch++ }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer); playerPool.releaseAll() }
    }

    val currentIndex = pagerState.currentPage.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
    val activeVideo = queue.getOrNull(currentIndex)
    val activePlayer = activeVideo?.let { playerPool.getBoundPlayer(it.path) }
    val effectiveSpeed = if (isSpeedBoosted) 2f else SPEED_STEPS[baseSpeedIndex]

    LaunchedEffect(currentIndex) {
        isPaused = false; isSpeedBoosted = false; subtitleText = ""; scrubbingPosMs = null
    }
    LaunchedEffect(seekFeedbackToken) {
        if (seekFeedbackToken > 0) { delay(650L); seekFeedbackSec = null }
    }

    val windowPaths = remember(currentIndex, queue.size, activeVideo?.path, poolEpoch) {
        buildSet {
            if (currentIndex - 1 in queue.indices) add(queue[currentIndex - 1].path)
            if (currentIndex in queue.indices) add(queue[currentIndex].path)
            if (currentIndex + 1 in queue.indices) add(queue[currentIndex + 1].path)
        }
    }

    val modalPaused = renameTarget != null || deleteTarget != null
    LaunchedEffect(
        windowPaths, activeVideo?.path, isPaused, modalPaused, loopEnabled,
        effectiveSpeed, isMuted, volumeBoost, autoLevel, nightMode, poolEpoch
    ) {
        playerPool.syncWindow(
            windowPaths, activeVideo?.path, !isPaused && !modalPaused,
            loopEnabled, effectiveSpeed, isMuted, volumeBoost, autoLevel, nightMode
        )
    }

    var positionMs by remember(activeVideo?.path) { mutableLongStateOf(0L) }
    var durationMs by remember(activeVideo?.path) { mutableLongStateOf(activeVideo?.durationMs ?: 0L) }

    LaunchedEffect(activeVideo?.path, loopEnabled, poolEpoch) {
        val path = activeVideo?.path ?: return@LaunchedEffect
        while (isActive) {
            val player = playerPool.getBoundPlayer(path)
            if (player != null) {
                if (scrubbingPosMs == null) positionMs = player.currentPosition.coerceAtLeast(0L)
                val dur = player.duration
                if (dur > 0L) durationMs = dur
                if (!loopEnabled && player.playbackState == Player.STATE_ENDED && currentIndex + 1 < queue.size) {
                    pagerState.animateScrollToPage(currentIndex + 1)
                }
            }
            delay(200L)
        }
    }

    if (queue.isEmpty()) { LaunchedEffect(Unit) { onClose() }; return }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        VerticalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            key = { idx -> queue.getOrNull(idx)?.path ?: idx },
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val item = queue.getOrNull(page) ?: return@VerticalPager
            val boundPlayer = playerPool.getBoundPlayer(item.path)

            FeedPageContent(
                item = item,
                player = boundPlayer,
                fillScreen = fillScreen,
                edgeGesturesEnabled = edgeGestures,
                onTapTogglePlay = {
                    isPaused = !isPaused
                    if (!isPaused) {
                        pauseBurstVisible = true
                        scope.launch { delay(280L); pauseBurstVisible = false }
                    }
                },
                onDoubleTapSeek = { sec ->
                    val player = playerPool.getBoundPlayer(item.path) ?: return@FeedPageContent
                    val target = (player.currentPosition + sec * 1000L).coerceIn(0L, player.duration.coerceAtLeast(0L))
                    player.seekTo(target)
                    positionMs = target
                    seekFeedbackSec = sec
                    seekFeedbackToken++
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                },
                onSpeedBoostChange = { boosted ->
                    isSpeedBoosted = boosted
                    if (boosted) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                },
                onSetUiHidden = { hidden ->
                    if (uiHidden != hidden) {
                        uiHidden = hidden
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                },
                onToggleUiHidden = {
                    uiHidden = !uiHidden
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                },
                onEdgeStart = { kind ->
                    edgeHudKind = kind
                    edgeHudValue = readEdgeInitialLevel(context, audioManager, kind)
                },
                onEdgeDelta = { kind, delta ->
                    edgeHudValue = applyEdgeLevel(context, audioManager, kind, edgeHudValue + delta)
                },
                onEdgeEnd = { edgeHudKind = null },
                onSubtitleCue = { cue -> if (page == currentIndex) subtitleText = cue }
            )
        }

        AnimatedVisibility(visible = !uiHidden, enter = fadeIn(tween(150)), exit = fadeOut(tween(150))) {
            activeVideo?.let { current ->
                FeedOverlayHud(
                    current, currentIndex, queue.size, activeSort, SPEED_STEPS[baseSpeedIndex],
                    isMuted, loopEnabled, fillScreen, scrubbingPosMs ?: positionMs, durationMs, scrubbingPosMs != null,
                    onBack = onClose,
                    onOpenSort = { showSortSheet = true },
                    onToggleFill = { prefs.setFillScreen(!fillScreen) },
                    onToggleMute = { isMuted = !isMuted },
                    onToggleLoop = { prefs.setLoopVideo(!loopEnabled) },
                    onCycleSpeed = { baseSpeedIndex = (baseSpeedIndex + 1) % SPEED_STEPS.size },
                    onRename = { renameTarget = current },
                    onDelete = { deleteTarget = current },
                    onOpenTracks = { showTracksSheet = true },
                    onOpenAudioBoost = { showBoostSheet = true },
                    onOpenInfo = { showInfoSheet = true },
                    onShare = { StorageAccess.shareVideo(context, current.path) },
                    onScrubStart = { f -> scrubbingPosMs = (f * durationMs.coerceAtLeast(1L)).toLong() },
                    onScrubMove = { f -> scrubbingPosMs = (f * durationMs.coerceAtLeast(1L)).toLong() },
                    onScrubEnd = {
                        scrubbingPosMs?.let { t -> activePlayer?.seekTo(t); positionMs = t }
                        scrubbingPosMs = null
                    }
                )
            }
        }

        GestureFeedbackLayer(
            isPaused, pauseBurstVisible, isSpeedBoosted, seekFeedbackSec,
            edgeHudKind, edgeHudValue, scrubbingPosMs, durationMs, subtitleText, uiHidden
        )
    }

    FeedDialogsHost(
        activeVideo, activePlayer, playerPool, activeSort, volumeBoost, autoLevel, nightMode, edgeGestures,
        showSortSheet, showTracksSheet, showBoostSheet, showInfoSheet, renameTarget, deleteTarget,
        onSelectSort = { newSort ->
            activeSort = newSort; prefs.setSortOption(newSort)
            val reordered = repository.sortVideoItems(queue.toList(), newSort, System.currentTimeMillis())
            queue.clear(); queue.addAll(reordered)
            scope.launch { pagerState.scrollToPage(0) }
            poolEpoch++
        },
        onVolumeBoostChange = prefs::setVolumeBoost,
        onAutoLevelChange = prefs::setAutoLevel,
        onNightModeChange = prefs::setNightMode,
        onEdgeGesturesChange = prefs::setEdgeGestures,
        onConfirmRename = { target, newName ->
            renameTarget = null
            scope.launch {
                val resumePos = playerPool.evict(target.path)
                repository.renameVideo(target.path, newName).onSuccess { updated ->
                    val idx = queue.indexOfFirst { it.path == target.path }
                    if (idx >= 0) queue[idx] = updated
                    poolEpoch++; delay(80L)
                    playerPool.getBoundPlayer(updated.path)?.seekTo(resumePos)
                }
            }
        },
        onConfirmDelete = { target ->
            deleteTarget = null
            scope.launch {
                playerPool.evict(target.path)
                if (repository.deleteVideos(listOf(target.path)) > 0) {
                    val idx = queue.indexOfFirst { it.path == target.path }
                    if (idx >= 0) queue.removeAt(idx)
                    poolEpoch++
                    if (queue.isEmpty()) onClose()
                }
            }
        },
        onDismissSort = { showSortSheet = false },
        onDismissTracks = { showTracksSheet = false },
        onDismissBoost = { showBoostSheet = false },
        onDismissInfo = { showInfoSheet = false },
        onDismissRename = { renameTarget = null },
        onDismissDelete = { deleteTarget = null }
    )
}
