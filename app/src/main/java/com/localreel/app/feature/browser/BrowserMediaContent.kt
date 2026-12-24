package com.localreel.app.feature.browser

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.localreel.app.core.model.FolderItem
import com.localreel.app.core.model.LayoutMode
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.util.Formatters
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserMediaContent(
    state: BrowserUiState,
    nowPlayingPath: String?,
    gridState: LazyGridState,
    listState: LazyListState,
    bottomDockHeight: Dp,
    canSwipeBack: Boolean,
    canSwipeEnterPlayer: Boolean,
    onRefresh: () -> Unit,
    onPinchZoomStep: (Boolean) -> Unit,
    onSwipeBackProgress: (Float) -> Unit,
    onSwipeBackEnd: (Boolean) -> Unit,
    onSwipeEnterPlayerProgress: (Float) -> Unit,
    onSwipeEnterPlayerEnd: (Boolean) -> Unit,
    onOpenFolder: (String) -> Unit,
    onRuleFolder: (FolderItem) -> Unit,
    onRenameFolder: (FolderItem) -> Unit,
    onDeleteFolder: (FolderItem) -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onVideoLongClick: (VideoItem) -> Unit,
    onRuleVideo: (VideoItem) -> Unit,
    onAddVideoToPlaylist: (VideoItem) -> Unit,
    onRemoveVideoFromPlaylist: ((VideoItem) -> Unit)?,
    onShareVideo: (VideoItem) -> Unit,
    onLockVaultVideo: (VideoItem) -> Unit,
    onRenameVideo: (VideoItem) -> Unit,
    onDeleteVideo: (VideoItem) -> Unit,
    onFastScrollChar: (Char) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val latestPinch by rememberUpdatedState(onPinchZoomStep)
    val latestCanBack by rememberUpdatedState(canSwipeBack)
    val latestCanEnter by rememberUpdatedState(canSwipeEnterPlayer)
    val latestBackProg by rememberUpdatedState(onSwipeBackProgress)
    val latestBackEnd by rememberUpdatedState(onSwipeBackEnd)
    val latestEnterProg by rememberUpdatedState(onSwipeEnterPlayerProgress)
    val latestEnterEnd by rememberUpdatedState(onSwipeEnterPlayerEnd)
    val latestMode by rememberUpdatedState(state.layoutMode)

    var livePinchScale by remember { mutableFloatStateOf(1f) }
    val animatedScale by animateFloatAsState(livePinchScale, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium), label = "pinchScale")

    val activeChar by remember(state.snapshot.folders, state.snapshot.videos, state.layoutMode) {
        derivedStateOf {
            val first = if (state.layoutMode == LayoutMode.GRID) gridState.firstVisibleItemIndex else listState.firstVisibleItemIndex
            val fCount = state.snapshot.folders.size
            when {
                first < fCount -> Formatters.indexBucket(state.snapshot.folders[first].name)
                first - fCount in state.snapshot.videos.indices -> Formatters.indexBucket(state.snapshot.videos[first - fCount].displayName)
                else -> null
            }
        }
    }

    val contentBlock: @Composable () -> Unit = {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val startX = down.position.x; val startY = down.position.y
                    val atTopOnDown = if (latestMode == LayoutMode.GRID) {
                        gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset == 0
                    } else {
                        listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
                    }
                    var zoom = 1f; var pinchFired = false
                    // 0=undecided, 1=list scroll, 2=swipe-right exit, 3=swipe-left enter player, 4=pull-down-at-top exit
                    var mode = 0
                    var prog = 0f; var lastVel = 0f

                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val pressed = ev.changes.count { it.pressed }
                        if (pressed == 0) {
                            if (mode in 2..4 || pinchFired) ev.changes.forEach { it.consume() }
                            break
                        }
                        if (pressed >= 2 && mode !in 2..4) {
                            zoom *= ev.calculateZoom()
                            livePinchScale = zoom.coerceIn(0.88f, 1.12f)
                            if (!pinchFired && zoom > 1.20f) { latestPinch(true); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); pinchFired = true }
                            else if (!pinchFired && zoom < 0.82f) { latestPinch(false); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); pinchFired = true }
                            ev.changes.forEach { it.consume() }
                            continue
                        }
                        if (pinchFired) { ev.changes.forEach { it.consume() }; continue }

                        val ch = ev.changes.first()
                        val dx = ch.position.x - startX; val dy = ch.position.y - startY
                        val delta = ch.positionChange()

                        if (mode == 0) {
                            if (dy > slop * 1.05f && dy > abs(dx) * 1.35f && atTopOnDown && latestCanBack) {
                                // Exact Poweramp Pull-Down-At-Top gesture to step UP one hierarchy level!
                                mode = 4
                            } else if (abs(dy) > slop && abs(dy) >= abs(dx) * 0.9f) {
                                mode = 1
                            } else if (abs(dx) > slop * 1.05f && abs(dx) > abs(dy) * 1.45f) {
                                mode = if (dx > 0f && latestCanBack) 2 else if (dx < 0f && latestCanEnter) 3 else if (dx > 0f && latestCanEnter) 3 else 1
                            }
                        }
                        when (mode) {
                            2 -> { ch.consume(); lastVel = delta.x; prog = (dx / (size.width * 0.46f).coerceAtLeast(180f)).coerceIn(0f, 1f); latestBackProg(prog) }
                            3 -> { ch.consume(); lastVel = -delta.x; prog = (-dx / (size.width * 0.46f).coerceAtLeast(180f)).coerceIn(0f, 1f); latestEnterProg(prog) }
                            4 -> { ch.consume(); lastVel = delta.y; prog = (dy / (size.height * 0.28f).coerceAtLeast(180f)).coerceIn(0f, 1f); latestBackProg(prog) }
                        }
                    }

                    livePinchScale = 1f
                    if (mode == 2 || mode == 4) latestBackEnd(prog > 0.25f || lastVel > 15f)
                    if (mode == 3) latestEnterEnd(prog > 0.24f || lastVel > 15f)
                }
            }
    ) {
        val bottomPad = bottomDockHeight + 82.dp
        AnimatedContent(
            targetState = state.layoutMode to state.gridColumns,
            transitionSpec = { (fadeIn(tween(180)) + scaleIn(tween(200), initialScale = 0.94f)) togetherWith (fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 1.04f)) },
            label = "layoutMorph",
            modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = animatedScale; scaleY = animatedScale }
        ) { (mode, cols) ->
            if (mode == LayoutMode.GRID) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(cols.coerceIn(2, 4)), state = gridState,
                    contentPadding = PaddingValues(start = 14.dp, end = 28.dp, top = 8.dp, bottom = bottomPad),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    gridItems(state.snapshot.folders, key = { "folder:${it.path}" }, contentType = { "folder" }) { f ->
                        FolderGridCard(f, { onOpenFolder(f.path) }, { onRuleFolder(f) }, { onRenameFolder(f) }, { onDeleteFolder(f) })
                    }
                    gridItems(state.snapshot.videos, key = { "video:${it.path}" }, contentType = { "video" }) { v ->
                        VideoGridCard(
                            v, v.path in state.selectedPaths, v.path == nowPlayingPath, state.selectionMode, state.showFileExt, state.showDurationBadge,
                            { onVideoClick(v) }, { onVideoLongClick(v) }, { onRuleVideo(v) }, { onAddVideoToPlaylist(v) },
                            onRemoveVideoFromPlaylist?.let { rem -> { rem(v) } }, { onShareVideo(v) }, { onLockVaultVideo(v) },
                            { onRenameVideo(v) }, { onDeleteVideo(v) }
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(start = 14.dp, end = 28.dp, top = 8.dp, bottom = bottomPad),
                    verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()
                ) {
                    listItems(state.snapshot.folders, key = { "folder:${it.path}" }, contentType = { "folder" }) { f ->
                        FolderListRow(f, { onOpenFolder(f.path) }, { onRuleFolder(f) }, { onRenameFolder(f) }, { onDeleteFolder(f) })
                    }
                    listItems(state.snapshot.videos, key = { "video:${it.path}" }, contentType = { "video" }) { v ->
                        VideoListRow(
                            v, v.path in state.selectedPaths, v.path == nowPlayingPath, state.selectionMode, state.showFileExt, state.showDurationBadge,
                            { onVideoClick(v) }, { onVideoLongClick(v) }, { onRuleVideo(v) }, { onAddVideoToPlaylist(v) },
                            onRemoveVideoFromPlaylist?.let { rem -> { rem(v) } }, { onShareVideo(v) }, { onLockVaultVideo(v) },
                            { onRenameVideo(v) }, { onDeleteVideo(v) }
                        )
                    }
                }
            }
        }

        if (state.snapshot.folders.size + state.snapshot.videos.size > 6) {
            AlphabetFastScroller(activeChar = activeChar, onSelectChar = onFastScrollChar, modifier = Modifier.align(Alignment.CenterEnd).padding(bottom = bottomDockHeight + 56.dp))
        }
    }
    }
    if (!canSwipeBack) PullToRefreshBox(isRefreshing = state.isScanning, onRefresh = onRefresh, modifier = modifier) { contentBlock() }
    else Box(modifier = modifier) { contentBlock() }
}
