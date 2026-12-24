package com.localreel.app.feature.browser

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localreel.app.core.model.FeedLaunchRequest
import com.localreel.app.core.model.FolderItem
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.util.Formatters
import com.localreel.app.core.util.StorageAccess
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(viewModel: BrowserViewModel, onLaunchFeed: (FeedLaunchRequest) -> Unit) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val gridState = rememberLazyGridState()
    val snackbarHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var showSortSheet by remember { mutableStateOf(false) }
    var showManageFolders by remember { mutableStateOf(false) }
    var showFolderPicker by remember { mutableStateOf(false) }
    var showCustomOrder by remember { mutableStateOf(false) }
    var renameVideoTarget by remember { mutableStateOf<VideoItem?>(null) }
    var renameFolderTarget by remember { mutableStateOf<FolderItem?>(null) }
    var deleteVideoTargets by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var deleteFolderTarget by remember { mutableStateOf<FolderItem?>(null) }

    LaunchedEffect(Unit) { viewModel.messages.collect { snackbarHost.showSnackbar(it) } }

    val canNavigateBack = state.snapshot.currentDir != null || state.selectionMode || state.searchVisible
    BackHandler(enabled = canNavigateBack) { viewModel.navigateUp() }

    val letterIndexMap = remember(state.snapshot.folders, state.snapshot.videos) {
        val map = HashMap<Char, Int>(32)
        state.snapshot.folders.forEachIndexed { i, f -> map.putIfAbsent(Formatters.indexBucket(f.name), i) }
        val offset = state.snapshot.folders.size
        state.snapshot.videos.forEachIndexed { i, v -> map.putIfAbsent(Formatters.indexBucket(v.displayName), offset + i) }
        map
    }

    val activeChar by remember(state.snapshot.folders, state.snapshot.videos) {
        derivedStateOf {
            val first = gridState.firstVisibleItemIndex
            val fCount = state.snapshot.folders.size
            when {
                first < fCount -> Formatters.indexBucket(state.snapshot.folders[first].name)
                first - fCount in state.snapshot.videos.indices ->
                    Formatters.indexBucket(state.snapshot.videos[first - fCount].displayName)
                else -> null
            }
        }
    }

    Scaffold(
        containerColor = ReelColors.Background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHost) }
    ) { _ ->
        Box(modifier = Modifier.fillMaxSize().background(ReelColors.Background).windowInsetsPadding(WindowInsets.statusBars)) {
            Column(modifier = Modifier.fillMaxSize()) {
                BrowserTopBar(
                    title = state.snapshot.title,
                    subtitle = "${state.snapshot.totalVideoCount} videos • ${state.sortOption.label}",
                    showBack = state.snapshot.currentDir != null,
                    flatten = state.flattenFolders,
                    onBack = { viewModel.navigateUp() },
                    onToggleFlatten = viewModel::toggleFlatten,
                    onOpenSort = { showSortSheet = true },
                    onAddFolder = { showFolderPicker = true }
                )

                if (state.searchVisible) {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = viewModel::updateSearchQuery,
                        singleLine = true,
                        placeholder = { Text("Filter videos…") },
                        trailingIcon = {
                            IconButton(onClick = { viewModel.setSearchVisible(false) }) { Icon(Icons.Rounded.Close, "Close search") }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }

                if (state.rootFolders.isEmpty()) {
                    EmptyFoldersState(onPickFolder = { showFolderPicker = true })
                } else {
                    PullToRefreshBox(
                        isRefreshing = state.isScanning,
                        onRefresh = viewModel::triggerRescan,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    ) {
                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val columns = (maxWidth / 164.dp).toInt().coerceAtLeast(2)

                            LazyVerticalGrid(
                                columns = GridCells.Fixed(columns),
                                state = gridState,
                                contentPadding = PaddingValues(start = 14.dp, end = 28.dp, top = 8.dp, bottom = 108.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(state.snapshot.folders, key = { "folder:${it.path}" }, contentType = { "folder" }) { folder ->
                                    FolderGridCard(
                                        item = folder,
                                        onClick = { viewModel.openFolder(folder.path) },
                                        onRename = { renameFolderTarget = folder },
                                        onDelete = { deleteFolderTarget = folder }
                                    )
                                }

                                items(state.snapshot.videos, key = { "video:${it.path}" }, contentType = { "video" }) { video ->
                                    VideoGridCard(
                                        item = video,
                                        selected = video.path in state.selectedPaths,
                                        selectionMode = state.selectionMode,
                                        onClick = {
                                            if (state.selectionMode) viewModel.toggleSelectPath(video.path)
                                            else viewModel.buildFeedLaunch(clickedVideo = video, onReady = onLaunchFeed)
                                        },
                                        onLongClick = { viewModel.toggleSelectPath(video.path) },
                                        onShare = { StorageAccess.shareVideo(context, video.path) },
                                        onRename = { renameVideoTarget = video },
                                        onDelete = { deleteVideoTargets = listOf(video) }
                                    )
                                }
                            }

                            if (state.snapshot.folders.size + state.snapshot.videos.size > 6) {
                                AlphabetFastScroller(
                                    activeChar = activeChar,
                                    onSelectChar = { ch ->
                                        val target = letterIndexMap[ch] ?: return@AlphabetFastScroller
                                        scope.launch { gridState.scrollToItem(target) }
                                    },
                                    modifier = Modifier.align(Alignment.CenterEnd).padding(bottom = 84.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (state.rootFolders.isNotEmpty()) {
                FloatingActionPill(
                    selectionMode = state.selectionMode,
                    selectedCount = state.selectedPaths.size,
                    hasVideos = state.snapshot.totalVideoCount > 0,
                    onShufflePlay = { viewModel.buildFeedLaunch(forceShuffle = true, onReady = onLaunchFeed) },
                    onPlayFeed = { viewModel.buildFeedLaunch(onReady = onLaunchFeed) },
                    onToggleSearch = { viewModel.setSearchVisible(!state.searchVisible) },
                    onToggleSelect = viewModel::toggleSelectionMode,
                    onSelectAll = viewModel::selectAllVisible,
                    onDeleteSelected = { deleteVideoTargets = state.snapshot.videos.filter { it.path in state.selectedPaths } },
                    onOpenSort = { showSortSheet = true },
                    onOpenCustomOrder = { showCustomOrder = true },
                    onManageFolders = { showManageFolders = true },
                    onRescan = viewModel::triggerRescan,
                    modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 14.dp)
                )
            }
        }
    }

    BrowserDialogsHost(
        state, viewModel, showSortSheet, showManageFolders, showFolderPicker, showCustomOrder,
        renameVideoTarget, renameFolderTarget, deleteVideoTargets, deleteFolderTarget,
        onDismissSort = { showSortSheet = false },
        onDismissManage = { showManageFolders = false },
        onSwitchManageToPicker = { showManageFolders = false; showFolderPicker = true },
        onDismissPicker = { showFolderPicker = false },
        onDismissCustomOrder = { showCustomOrder = false },
        onDismissRenameVideo = { renameVideoTarget = null },
        onDismissRenameFolder = { renameFolderTarget = null },
        onDismissDeleteVideos = { deleteVideoTargets = emptyList() },
        onDismissDeleteFolder = { deleteFolderTarget = null }
    )
}
