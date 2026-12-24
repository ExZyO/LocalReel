package com.localreel.app.feature.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    activeChar: Char?,
    bottomDockHeight: Dp,
    onRefresh: () -> Unit,
    onOpenFolder: (String) -> Unit,
    onRenameFolder: (FolderItem) -> Unit,
    onDeleteFolder: (FolderItem) -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onVideoLongClick: (VideoItem) -> Unit,
    onShareVideo: (VideoItem) -> Unit,
    onRenameVideo: (VideoItem) -> Unit,
    onDeleteVideo: (VideoItem) -> Unit,
    onFastScrollChar: (Char) -> Unit,
    modifier: Modifier = Modifier
) {
    PullToRefreshBox(
        isRefreshing = state.isScanning,
        onRefresh = onRefresh,
        modifier = modifier
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val columns = (maxWidth / 164.dp).toInt().coerceAtLeast(2)
            val bottomPad = bottomDockHeight + 82.dp

            if (state.layoutMode == LayoutMode.GRID) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    state = gridState,
                    contentPadding = PaddingValues(start = 14.dp, end = 28.dp, top = 8.dp, bottom = bottomPad),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(state.snapshot.folders, key = { "folder:${it.path}" }, contentType = { "folder" }) { f ->
                        FolderGridCard(f, { onOpenFolder(f.path) }, { onRenameFolder(f) }, { onDeleteFolder(f) })
                    }
                    items(state.snapshot.videos, key = { "video:${it.path}" }, contentType = { "video" }) { v ->
                        VideoGridCard(
                            v, v.path in state.selectedPaths, state.selectionMode,
                            state.showFileExt, state.showDurationBadge,
                            onClick = { onVideoClick(v) },
                            onLongClick = { onVideoLongClick(v) },
                            onShare = { onShareVideo(v) },
                            onRename = { onRenameVideo(v) },
                            onDelete = { onDeleteVideo(v) }
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(start = 14.dp, end = 28.dp, top = 8.dp, bottom = bottomPad),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(state.snapshot.folders, key = { "folder:${it.path}" }, contentType = { "folder" }) { f ->
                        FolderListRow(f, { onOpenFolder(f.path) }, { onRenameFolder(f) }, { onDeleteFolder(f) })
                    }
                    items(state.snapshot.videos, key = { "video:${it.path}" }, contentType = { "video" }) { v ->
                        VideoListRow(
                            v, v.path in state.selectedPaths, state.selectionMode,
                            state.showFileExt, state.showDurationBadge,
                            onClick = { onVideoClick(v) },
                            onLongClick = { onVideoLongClick(v) },
                            onShare = { onShareVideo(v) },
                            onRename = { onRenameVideo(v) },
                            onDelete = { onDeleteVideo(v) }
                        )
                    }
                }
            }

            if (state.snapshot.folders.size + state.snapshot.videos.size > 6) {
                AlphabetFastScroller(
                    activeChar = activeChar,
                    onSelectChar = onFastScrollChar,
                    modifier = Modifier.align(Alignment.CenterEnd).padding(bottom = bottomDockHeight + 56.dp)
                )
            }
        }
    }
}
