package com.localreel.app.feature.browser

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localreel.app.LocalReelApp
import com.localreel.app.core.model.AudioRouteState
import com.localreel.app.core.model.FeedLaunchRequest
import com.localreel.app.core.model.FolderItem
import com.localreel.app.core.model.LayoutMode
import com.localreel.app.core.model.LibraryCategory
import com.localreel.app.core.model.MainTab
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.util.Formatters
import com.localreel.app.core.util.PowerampImporter
import com.localreel.app.core.util.StorageAccess
import com.localreel.app.core.util.VaultAuthHelper
import com.localreel.app.feature.dsp.EqualizerScreen
import com.localreel.app.feature.settings.SettingsUpdateScreen
import kotlinx.coroutines.launch

@Composable
fun BrowserScreen(
    app: LocalReelApp,
    viewModel: BrowserViewModel,
    routeState: AudioRouteState,
    hasUpdateBadge: Boolean = false,
    nowPlayingVideo: VideoItem?,
    isPlayingNow: Boolean,
    onMiniPlayerClick: () -> Unit,
    onMiniPlayPause: () -> Unit,
    onMiniSkip: (Int) -> Unit,
    onMiniDismiss: () -> Unit,
    onLaunchFeed: (FeedLaunchRequest) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val gridState = rememberLazyGridState()
    val listState = rememberLazyListState()
    val snackbarHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var activeTab by remember { mutableStateOf(MainTab.LIBRARY) }; var vaultUnlocked by remember { mutableStateOf(false) }
    var showViewOptions by remember { mutableStateOf(false) }; var showManageFolders by remember { mutableStateOf(false) }
    var showFolderPicker by remember { mutableStateOf(false) }; var showCustomOrder by remember { mutableStateOf(false) }
    var renameVideoTarget by remember { mutableStateOf<VideoItem?>(null) }; var renameFolderTarget by remember { mutableStateOf<FolderItem?>(null) }
    var deleteVideoTargets by remember { mutableStateOf<List<VideoItem>>(emptyList()) }; var deleteFolderTarget by remember { mutableStateOf<FolderItem?>(null) }

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            PowerampImporter.importFromUri(context, uri, viewModel.prefs, app.database.videoDao(), app.database.bookmarkDao())
                .onSuccess(viewModel::emitToast).onFailure { viewModel.emitToast("Import failed: ${it.message}") }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, ev -> if (ev == Lifecycle.Event.ON_STOP) vaultUnlocked = false }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    LaunchedEffect(Unit) {
        viewModel.toasts.collect { toast ->
            val hasUndo = toast.undoTrashPaths.isNotEmpty()
            val res = snackbarHost.showSnackbar(toast.message, if (hasUndo) "UNDO" else null, duration = if (hasUndo) SnackbarDuration.Long else SnackbarDuration.Short)
            if (res == SnackbarResult.ActionPerformed && hasUndo) viewModel.undoTrash(toast.undoTrashPaths)
        }
    }

    BackHandler(enabled = activeTab != MainTab.LIBRARY || !state.showLibraryHome || state.selectionMode || state.searchQuery.isNotEmpty()) {
        if (activeTab != MainTab.LIBRARY) { if (activeTab == MainTab.SEARCH) viewModel.updateSearchQuery(""); activeTab = MainTab.LIBRARY } else viewModel.navigateUp()
    }

    val letterIndexMap = remember(state.snapshot.folders, state.snapshot.videos) {
        val map = HashMap<Char, Int>(32)
        state.snapshot.folders.forEachIndexed { i, f -> map.putIfAbsent(Formatters.indexBucket(f.name), i) }
        val offset = state.snapshot.folders.size
        state.snapshot.videos.forEachIndexed { i, v -> map.putIfAbsent(Formatters.indexBucket(v.displayName), offset + i) }
        map
    }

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

    val bottomDockHeight = if (nowPlayingVideo != null) 124.dp else 64.dp
    val isSpecialCat = state.snapshot.category == LibraryCategory.TRASH_BIN || state.snapshot.category == LibraryCategory.PRIVATE_VAULT

    Scaffold(
        containerColor = ReelColors.Background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHost, modifier = Modifier.padding(bottom = bottomDockHeight + 62.dp)) }
    ) { _ ->
        Box(modifier = Modifier.fillMaxSize().background(ReelColors.Background).windowInsetsPadding(WindowInsets.statusBars)) {
            AnimatedContent(
                targetState = activeTab,
                transitionSpec = {
                    (fadeIn(tween(180)) + scaleIn(tween(200), initialScale = 0.96f)) togetherWith
                        (fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 1.03f))
                },
                label = "powerampTabMorph"
            ) { tab ->
                when (tab) {
                    MainTab.EQUALIZER -> EqualizerScreen(
                        prefs = viewModel.prefs, routeState = routeState,
                        onRequestImportFile = { importPicker.launch(arrayOf("*/*")) },
                        onNotify = viewModel::emitToast
                    )
                    MainTab.SETTINGS -> SettingsUpdateScreen(
                        prefs = viewModel.prefs,
                        onManageFolders = { showManageFolders = true },
                        onRescan = viewModel::triggerRescan,
                        onImportPoweramp = { importPicker.launch(arrayOf("*/*")) },
                        onNotify = viewModel::emitToast
                    )
                    MainTab.LIBRARY, MainTab.SEARCH -> {
                        Box(modifier = Modifier.fillMaxSize()) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                BrowserTopBar(
                                    title = if (tab == MainTab.SEARCH) "Search" else if (state.showLibraryHome) "Library" else state.snapshot.title,
                                    breadcrumb = if (tab == MainTab.SEARCH) "${state.snapshot.videos.size} results" else "${state.snapshot.breadcrumb} • ${state.snapshot.totalVideoCount} files",
                                    showBack = tab == MainTab.SEARCH || !state.showLibraryHome,
                                    onBack = {
                                        if (tab == MainTab.SEARCH) { viewModel.updateSearchQuery(""); activeTab = MainTab.LIBRARY }
                                        else viewModel.navigateUp()
                                    },
                                    onOpenLibraryHome = viewModel::openLibraryHome,
                                    onOpenViewOptions = { showViewOptions = true },
                                    onAddFolder = { showFolderPicker = true }
                                )

                                if (tab == MainTab.SEARCH) {
                                    OutlinedTextField(
                                        value = state.searchQuery, onValueChange = viewModel::updateSearchQuery, singleLine = true,
                                        placeholder = { Text("Search all videos & audio…") },
                                        trailingIcon = { if (state.searchQuery.isNotEmpty()) IconButton(onClick = { viewModel.updateSearchQuery("") }) { Icon(Icons.Rounded.Close, "Clear") } },
                                        shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                                    )
                                }

                                val navKey = Triple(state.showLibraryHome && tab == MainTab.LIBRARY, state.snapshot.category, state.snapshot.currentDir)
                                AnimatedContent(
                                    targetState = navKey,
                                    transitionSpec = {
                                        (fadeIn(tween(180)) + scaleIn(tween(200), initialScale = 0.94f)) togetherWith
                                            (fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 1.05f))
                                    },
                                    label = "folderZoomMorph",
                                    modifier = Modifier.weight(1f).fillMaxWidth()
                                ) { (showHome, cat, _) ->
                                    if (state.rootFolders.isEmpty() && !isSpecialCat) {
                                        EmptyFoldersState(onPickFolder = { showFolderPicker = true })
                                    } else if (showHome) {
                                        LibraryHomeView(
                                            state.totalLibraryVideos, state.rootFolders.size, state.topRatedCount, state.lowRatedCount,
                                            state.recentCount, state.longCount, state.vaultItems.size, state.trashItems.size, state.bookmarks,
                                            onSelectCategory = { c ->
                                                if (c == LibraryCategory.PRIVATE_VAULT && !vaultUnlocked) {
                                                    viewModel.selectCategory(c)
                                                    VaultAuthHelper.authenticate(context, onSuccess = { vaultUnlocked = true }, onError = {})
                                                } else viewModel.selectCategory(c)
                                            },
                                            onOpenBookmark = { bm -> viewModel.launchBookmark(bm, onLaunchFeed) },
                                            onDeleteBookmark = { id -> scope.launch { viewModel.repository.deleteBookmark(id) } }
                                        )
                                    } else if (cat == LibraryCategory.TRASH_BIN) {
                                        TrashBinView(
                                            state.trashItems, { viewModel.undoTrash(listOf(it.trashPath)) },
                                            { item -> scope.launch { viewModel.trashVault.deleteFromTrashForever(listOf(item.trashPath)) } },
                                            { scope.launch { viewModel.trashVault.emptyTrash() } }
                                        )
                                    } else if (cat == LibraryCategory.PRIVATE_VAULT) {
                                        PrivateVaultView(
                                            vaultUnlocked, state.vaultItems,
                                            { VaultAuthHelper.authenticate(context, onSuccess = { vaultUnlocked = true }, onError = {}) },
                                            { vaultUnlocked = false },
                                            { item -> viewModel.launchVaultItem(item, state.vaultItems, onLaunchFeed) },
                                            { item -> scope.launch { viewModel.trashVault.unhideFromVault(item.vaultPath) } },
                                            { item -> scope.launch { viewModel.trashVault.deleteFromVaultForever(item.vaultPath) } }
                                        )
                                    } else {
                                        BrowserMediaContent(
                                            state, gridState, listState, activeChar, bottomDockHeight,
                                            onRefresh = viewModel::triggerRescan, onPinchZoomStep = viewModel::pinchZoomStep,
                                            onOpenFolder = viewModel::openFolder, onRenameFolder = { renameFolderTarget = it }, onDeleteFolder = { deleteFolderTarget = it },
                                            onVideoClick = { v -> if (state.selectionMode) viewModel.toggleSelectPath(v.path) else viewModel.buildFeedLaunch(clickedVideo = v, onReady = onLaunchFeed) },
                                            onVideoLongClick = { v -> viewModel.toggleSelectPath(v.path) },
                                            onShareVideo = { v -> StorageAccess.shareFile(context, v.path) },
                                            onLockVaultVideo = { v -> viewModel.lockInVault(listOf(v.path)) },
                                            onRenameVideo = { renameVideoTarget = it }, onDeleteVideo = { deleteVideoTargets = listOf(it) },
                                            onFastScrollChar = { ch ->
                                                val target = letterIndexMap[ch] ?: return@BrowserMediaContent
                                                scope.launch { if (state.layoutMode == LayoutMode.GRID) gridState.scrollToItem(target) else listState.scrollToItem(target) }
                                            }
                                        )
                                    }
                                }
                            }

                            if (state.rootFolders.isNotEmpty() && !state.showLibraryHome && !isSpecialCat) {
                                FloatingActionPill(
                                    state.selectionMode, state.selectedPaths.size, state.snapshot.totalVideoCount > 0,
                                    onShufflePlay = { viewModel.buildFeedLaunch(forceShuffle = true, onReady = onLaunchFeed) },
                                    onPlayFeed = { viewModel.buildFeedLaunch(onReady = onLaunchFeed) },
                                    onOpenSearch = { activeTab = MainTab.SEARCH },
                                    onToggleSelect = viewModel::toggleSelectionMode, onSelectAll = viewModel::selectAllVisible,
                                    onVaultSelected = { viewModel.lockInVault(state.selectedPaths) },
                                    onDeleteSelected = { deleteVideoTargets = state.snapshot.videos.filter { it.path in state.selectedPaths } },
                                    onOpenViewOptions = { showViewOptions = true }, onOpenCustomOrder = { showCustomOrder = true },
                                    onManageFolders = { showManageFolders = true }, onRescan = viewModel::triggerRescan,
                                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bottomDockHeight + 10.dp)
                                )
                            }
                        }
                    }
                }
            }

            PowerampBottomDock(
                activeTab, nowPlayingVideo, isPlayingNow, hasUpdateBadge,
                onSelectTab = { tab ->
                    if (tab == MainTab.LIBRARY && activeTab == MainTab.LIBRARY) {
                        if (state.showLibraryHome) viewModel.selectCategory(LibraryCategory.FOLDERS) else viewModel.openLibraryHome()
                    } else activeTab = tab
                },
                onMiniPlayerClick = onMiniPlayerClick, onMiniPlayPause = onMiniPlayPause,
                onMiniSkip = onMiniSkip, onMiniDismiss = onMiniDismiss,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }

    BrowserDialogsHost(
        state, viewModel, viewModel.prefs, showViewOptions, showManageFolders, showFolderPicker, showCustomOrder,
        renameVideoTarget, renameFolderTarget, deleteVideoTargets, deleteFolderTarget,
        onDismissViewOptions = { showViewOptions = false }, onDismissManage = { showManageFolders = false },
        onSwitchManageToPicker = { showManageFolders = false; showFolderPicker = true },
        onDismissPicker = { showFolderPicker = false }, onDismissCustomOrder = { showCustomOrder = false },
        onDismissRenameVideo = { renameVideoTarget = null }, onDismissRenameFolder = { renameFolderTarget = null },
        onDismissDeleteVideos = { deleteVideoTargets = emptyList() }, onDismissDeleteFolder = { deleteFolderTarget = null }
    )
}
