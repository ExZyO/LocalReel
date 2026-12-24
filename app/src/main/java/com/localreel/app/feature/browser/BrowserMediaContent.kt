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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.localreel.app.core.util.Formatters
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.localreel.app.core.model.FolderItem
import com.localreel.app.core.model.LayoutMode
import com.localreel.app.core.model.VideoItem

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserMediaContent(
    state: BrowserUiState,
    gridState: LazyGridState,
    listState: LazyListState,
    bottomDockHeight: Dp,
    onRefresh: () -> Unit,
    onPinchZoomStep: (Boolean) -> Unit,
    onOpenFolder: (String) -> Unit,
    onRuleFolder: (FolderItem) -> Unit,
    onRenameFolder: (FolderItem) -> Unit,
    onDeleteFolder: (FolderItem) -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onVideoLongClick: (VideoItem) -> Unit,
    onRuleVideo: (VideoItem) -> Unit,
    onShareVideo: (VideoItem) -> Unit,
    onLockVaultVideo: (VideoItem) -> Unit,
    onRenameVideo: (VideoItem) -> Unit,
    onDeleteVideo: (VideoItem) -> Unit,
    onFastScrollChar: (Char) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val latestPinch by rememberUpdatedState(onPinchZoomStep)
    var livePinchScale by remember { mutableFloatStateOf(1f) }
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
    val animatedScale by animateFloatAsState(
        targetValue = livePinchScale,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "pinchScale"
    )

    PullToRefreshBox(isRefreshing = state.isScanning, onRefresh = onRefresh, modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    // Poweramp Pinch-to-Zoom Grid/List gesture on Initial pass
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        var zoom = 1f
                        var fired = false
                        do {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            if (ev.changes.count { it.pressed } >= 2) {
                                zoom *= ev.calculateZoom()
                                livePinchScale = zoom.coerceIn(0.88f, 1.12f)
                                if (!fired && zoom > 1.20f) {
                                    latestPinch(true)
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    fired = true
                                } else if (!fired && zoom < 0.82f) {
                                    latestPinch(false)
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    fired = true
                                }
                                ev.changes.forEach { it.consume() }
                            }
                        } while (ev.changes.any { it.pressed })
                        livePinchScale = 1f
                    }
                }
        ) {
            val bottomPad = bottomDockHeight + 82.dp
            AnimatedContent(
                targetState = state.layoutMode to state.gridColumns,
                transitionSpec = {
                    (fadeIn(tween(180)) + scaleIn(tween(200), initialScale = 0.94f)) togetherWith
                        (fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 1.04f))
                },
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
                                v, v.path in state.selectedPaths, state.selectionMode, state.showFileExt, state.showDurationBadge,
                                { onVideoClick(v) }, { onVideoLongClick(v) }, { onRuleVideo(v) }, { onShareVideo(v) }, { onLockVaultVideo(v) },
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
                                v, v.path in state.selectedPaths, state.selectionMode, state.showFileExt, state.showDurationBadge,
                                { onVideoClick(v) }, { onVideoLongClick(v) }, { onRuleVideo(v) }, { onShareVideo(v) }, { onLockVaultVideo(v) },
                                { onRenameVideo(v) }, { onDeleteVideo(v) }
                            )
                        }
                    }
                }
            }

            if (state.snapshot.folders.size + state.snapshot.videos.size > 6) {
                AlphabetFastScroller(
                    activeChar = activeChar, onSelectChar = onFastScrollChar,
                    modifier = Modifier.align(Alignment.CenterEnd).padding(bottom = bottomDockHeight + 56.dp)
                )
            }
        }
    }
}
