package com.localreel.app.feature.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.localreel.app.core.model.FeedLaunchRequest
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.ui.DeleteConfirmDialog
import com.localreel.app.core.ui.RenameVideoDialog
import com.localreel.app.core.ui.SortPickerSheet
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
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val loopEnabled by prefs.loopVideo.collectAsStateWithLifecycle()
    val fillScreen by prefs.fillScreen.collectAsStateWithLifecycle()

    val queue = remember(request) { request.videos.toMutableStateList() }
    var activeSort by remember(request) { mutableStateOf(request.sortOption) }
    var isPaused by remember { mutableStateOf(false) }
    var isSpeedBoosted by remember { mutableStateOf(false) }
    var uiHidden by remember { mutableStateOf(false) }
    var baseSpeedIndex by remember { mutableIntStateOf(0) }
    var showSortSheet by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<VideoItem?>(null) }
    var deleteTarget by remember { mutableStateOf<VideoItem?>(null) }
    var poolEpoch by remember { mutableIntStateOf(0) }

    val pagerState = rememberPagerState(
        initialPage = request.startIndex.coerceIn(0, (queue.size - 1).coerceAtLeast(0)),
        pageCount = { queue.size }
    )
    val playerPool = remember { ReelPlayerPool(context) }

    BackHandler(onBack = onClose)

    DisposableEffect(lifecycleOwner, playerPool) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> playerPool.pauseAll()
                Lifecycle.Event.ON_STOP -> playerPool.releaseAll()
                Lifecycle.Event.ON_START -> {
                    playerPool.reopenIfNeeded()
                    poolEpoch++
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            playerPool.releaseAll()
        }
    }

    val currentIndex = pagerState.currentPage.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
    val activeVideo = queue.getOrNull(currentIndex)
    val effectiveSpeed = if (isSpeedBoosted) 2f else SPEED_STEPS[baseSpeedIndex]

    // Reset pause/2x on page change, but keep uiHidden sticky across scrolls
    LaunchedEffect(currentIndex) {
        isPaused = false
        isSpeedBoosted = false
    }

    val windowPaths = remember(currentIndex, queue.size, activeVideo?.path, poolEpoch) {
        buildSet {
            if (currentIndex - 1 in queue.indices) add(queue[currentIndex - 1].path)
            if (currentIndex in queue.indices) add(queue[currentIndex].path)
            if (currentIndex + 1 in queue.indices) add(queue[currentIndex + 1].path)
        }
    }

    LaunchedEffect(windowPaths, activeVideo?.path, isPaused, loopEnabled, effectiveSpeed, poolEpoch) {
        playerPool.syncWindow(
            windowPaths = windowPaths,
            activePath = activeVideo?.path,
            shouldPlayActive = !isPaused && renameTarget == null && deleteTarget == null,
            loopEnabled = loopEnabled,
            playbackSpeed = effectiveSpeed
        )
    }

    var positionMs by remember(activeVideo?.path) { mutableLongStateOf(0L) }
    var durationMs by remember(activeVideo?.path) { mutableLongStateOf(activeVideo?.durationMs ?: 0L) }

    LaunchedEffect(activeVideo?.path, loopEnabled, poolEpoch) {
        val path = activeVideo?.path ?: return@LaunchedEffect
        while (isActive) {
            val player = playerPool.getBoundPlayer(path)
            if (player != null) {
                positionMs = player.currentPosition.coerceAtLeast(0L)
                val dur = player.duration
                if (dur > 0L) durationMs = dur
                if (!loopEnabled && player.playbackState == Player.STATE_ENDED && currentIndex + 1 < queue.size) {
                    pagerState.animateScrollToPage(currentIndex + 1)
                }
            }
            delay(200L)
        }
    }

    if (queue.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        VerticalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            key = { idx -> queue.getOrNull(idx)?.path ?: idx },
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val item = queue.getOrNull(page) ?: return@VerticalPager
            val boundPlayer = playerPool.getBoundPlayer(item.path)
            var longPressHeld by remember { mutableStateOf(false) }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .pointerInput(item.path) {
                        detectTapGestures(
                            onTap = { isPaused = !isPaused },
                            onDoubleTap = { offset ->
                                val player = playerPool.getBoundPlayer(item.path) ?: return@detectTapGestures
                                val delta = if (offset.x < size.width / 2f) -10_000L else 10_000L
                                val target = (player.currentPosition + delta).coerceIn(0L, player.duration.coerceAtLeast(0L))
                                player.seekTo(target)
                                positionMs = target
                            },
                            onLongPress = {
                                longPressHeld = true
                                isSpeedBoosted = true
                            },
                            onPress = {
                                tryAwaitRelease()
                                if (longPressHeld) {
                                    longPressHeld = false
                                    isSpeedBoosted = false
                                }
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        detectUiVisibilityGestures(
                            onSetHidden = { uiHidden = it },
                            onToggleHidden = { uiHidden = !uiHidden }
                        )
                    }
            ) {
                TextureVideoSurface(
                    player = boundPlayer,
                    fillScreen = fillScreen,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        AnimatedVisibility(
            visible = !uiHidden,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150))
        ) {
            activeVideo?.let { current ->
                FeedOverlayHud(
                    video = current,
                    index = currentIndex,
                    totalCount = queue.size,
                    sortOption = activeSort,
                    isPaused = isPaused,
                    isSpeedBoosted = isSpeedBoosted,
                    playbackSpeed = SPEED_STEPS[baseSpeedIndex],
                    loopEnabled = loopEnabled,
                    fillScreen = fillScreen,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    onBack = onClose,
                    onOpenSort = { showSortSheet = true },
                    onToggleFill = { prefs.setFillScreen(!fillScreen) },
                    onToggleLoop = { prefs.setLoopVideo(!loopEnabled) },
                    onCycleSpeed = { baseSpeedIndex = (baseSpeedIndex + 1) % SPEED_STEPS.size },
                    onRename = { renameTarget = current },
                    onDelete = { deleteTarget = current },
                    onSeekTo = { targetMs ->
                        playerPool.getBoundPlayer(current.path)?.seekTo(targetMs)
                        positionMs = targetMs
                    }
                )
            }
        }
    }

    if (showSortSheet) {
        SortPickerSheet(
            current = activeSort,
            onSelect = { newSort ->
                activeSort = newSort
                prefs.setSortOption(newSort)
                val reordered = repository.sortVideoItems(queue.toList(), newSort, System.currentTimeMillis())
                queue.clear()
                queue.addAll(reordered)
                scope.launch { pagerState.scrollToPage(0) }
                poolEpoch++
            },
            onDismiss = { showSortSheet = false }
        )
    }

    renameTarget?.let { target ->
        RenameVideoDialog(
            currentName = target.name,
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                renameTarget = null
                scope.launch {
                    val resumePos = playerPool.evict(target.path)
                    repository.renameVideo(target.path, newName).onSuccess { updated ->
                        val idx = queue.indexOfFirst { it.path == target.path }
                        if (idx >= 0) queue[idx] = updated
                        poolEpoch++
                        delay(80L)
                        playerPool.getBoundPlayer(updated.path)?.seekTo(resumePos)
                    }
                }
            }
        )
    }

    deleteTarget?.let { target ->
        DeleteConfirmDialog(
            count = 1,
            singleName = target.name,
            onDismiss = { deleteTarget = null },
            onConfirm = {
                deleteTarget = null
                scope.launch {
                    playerPool.evict(target.path)
                    val deleted = repository.deleteVideos(listOf(target.path))
                    if (deleted > 0) {
                        val idx = queue.indexOfFirst { it.path == target.path }
                        if (idx >= 0) queue.removeAt(idx)
                        poolEpoch++
                        if (queue.isEmpty()) onClose()
                    }
                }
            }
        )
    }
}
