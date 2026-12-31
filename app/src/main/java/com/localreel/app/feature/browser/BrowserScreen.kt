package com.localreel.app.feature.browser

import com.localreel.app.core.ui.ReelTransitions

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.IntSize
import com.localreel.app.core.util.VaultCrypto
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import com.localreel.app.core.model.SortOption
import kotlinx.collections.immutable.toImmutableList
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.TextRange
import android.os.SystemClock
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
import com.localreel.app.core.ui.PlaybackRuleTarget
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.util.PowerampImporter
import com.localreel.app.core.util.StorageAccess
import com.localreel.app.core.util.VaultAuthHelper
import com.localreel.app.data.db.PlaybackRuleEntity
import com.localreel.app.data.scanner.CustomPlaylistItem
import com.localreel.app.feature.dsp.EqualizerScreen
import com.localreel.app.feature.settings.SettingsUpdateScreen
import kotlinx.coroutines.launch

private data class FolderNavState(val showHome: Boolean, val category: LibraryCategory, val dir: String?, val playlistId: Long?, val depth: Int)

@Composable
fun BrowserScreen(
    app: LocalReelApp,
    viewModel: BrowserViewModel,
    routeState: AudioRouteState,
    hasUpdateBadge: Boolean = false,
    nowPlayingVideo: VideoItem?,
    isPlayingNow: Boolean,
    onMiniPlayerClick: () -> Unit,
    onInteractiveEnterProgress: (Float) -> Unit,
    onInteractiveEnterEnd: (Boolean) -> Unit,
    onMiniPlayPause: () -> Unit,
    onMiniSkip: (Int) -> Unit,
    onMiniDismiss: () -> Unit,
    onLaunchFeed: (FeedLaunchRequest) -> Unit
) {
    val context = LocalContext.current; val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.uiState.collectAsStateWithLifecycle(); val rulesMap by viewModel.playbackRules.rules.collectAsStateWithLifecycle()
    val snackbarHost = remember { SnackbarHostState() }; val scope = rememberCoroutineScope()

    var activeTab by remember { mutableStateOf(MainTab.LIBRARY) }; var vaultUnlocked by remember { mutableStateOf(false) }
    var eqScrolling by remember { mutableStateOf(false) }
    var mediaScrolling by remember { mutableStateOf(false) }
    var searchField by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(state.searchQuery)) }
    val searchFocus = remember { FocusRequester() }; val keyboard = LocalSoftwareKeyboardController.current; val focusManager = LocalFocusManager.current
    var lastLibraryTap by remember { mutableLongStateOf(0L) }
    var showViewOptions by remember { mutableStateOf(false) }; var showManageFolders by remember { mutableStateOf(false) }
    var showFolderPicker by remember { mutableStateOf(false) }; var showCustomOrder by remember { mutableStateOf(false) }
    var renameVideoTarget by remember { mutableStateOf<VideoItem?>(null) }; var renameFolderTarget by remember { mutableStateOf<FolderItem?>(null) }
    var deleteVideoTargets by remember { mutableStateOf<List<VideoItem>>(emptyList()) }; var deleteFolderTarget by remember { mutableStateOf<FolderItem?>(null) }
    var ruleTarget by remember { mutableStateOf<PlaybackRuleTarget?>(null) }; var playlistAddPaths by remember { mutableStateOf<List<String>>(emptyList()) }
    var showCreatePlaylist by remember { mutableStateOf(false) }; var showYouTubeDialog by remember { mutableStateOf(false) }; var showNetworkShares by remember { mutableStateOf(false) }; var renamePlaylistTarget by remember { mutableStateOf<CustomPlaylistItem?>(null) }
    val backdropLayer = rememberGraphicsLayer(); var backdropOrigin by remember { mutableStateOf(Offset.Zero) }
    var dragExitProgress by remember { mutableFloatStateOf(0f) }
    val animDragExitState = animateFloatAsState(dragExitProgress, spring(stiffness = Spring.StiffnessMediumLow), label = "folderPullExit")

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) scope.launch { PowerampImporter.importFromUri(context, uri, viewModel.prefs, app.database.videoDao(), app.database.bookmarkDao(), app.database.playbackRuleDao(), app.database.playlistDao()).onSuccess(viewModel::emitToast).onFailure { viewModel.emitToast("Import failed: ${it.message}") } } }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, ev -> if (ev == Lifecycle.Event.ON_STOP) { if (!viewModel.prefs.backgroundPlay.value) app.playerPoolIfCreated?.pauseAll(); vaultUnlocked = false; VaultThumbCache.clear(); VaultCrypto.clearCachedKey() } }
        lifecycleOwner.lifecycle.addObserver(obs); onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(Unit) { viewModel.toasts.collect { t -> val u = t.undoTrashPaths.isNotEmpty(); if (snackbarHost.showSnackbar(t.message, if (u) "UNDO" else null, duration = if (u) SnackbarDuration.Long else SnackbarDuration.Short) == SnackbarResult.ActionPerformed && u) viewModel.undoTrash(t.undoTrashPaths) } }
    LaunchedEffect(activeTab) {
        if (activeTab != MainTab.EQUALIZER) eqScrolling = false
        if (activeTab != MainTab.SEARCH) {
            keyboard?.hide()
            focusManager.clearFocus()
            if (searchField.text.isNotEmpty()) searchField = TextFieldValue("")
        }
    }
    LaunchedEffect(activeTab, mediaScrolling) {
        if (activeTab == MainTab.SEARCH && mediaScrolling) {
            keyboard?.hide()
            focusManager.clearFocus()
        }
    }

    BackHandler(enabled = activeTab != MainTab.LIBRARY || !state.showLibraryHome || state.selectionMode || state.searchQuery.isNotEmpty()) { if (activeTab != MainTab.LIBRARY) { if (activeTab == MainTab.SEARCH) viewModel.updateSearchQuery(""); activeTab = MainTab.LIBRARY } else viewModel.navigateUp() }


    val bottomDockHeight = if (nowPlayingVideo != null) 144.dp else 82.dp
    val isSpecialCat = state.snapshot.category == LibraryCategory.TRASH_BIN || state.snapshot.category == LibraryCategory.PRIVATE_VAULT || (state.snapshot.category == LibraryCategory.PLAYLISTS && state.activePlaylistId == null)
    val curDir = state.snapshot.currentDir
    val navDepth = when { state.showLibraryHome -> 0; state.activePlaylistId != null -> 2; curDir == null -> 1; else -> 2 + curDir.count { it == '/' } }

    Scaffold(
        containerColor = ReelColors.Background, contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHost, modifier = Modifier.padding(bottom = bottomDockHeight + 52.dp)) }
    ) { _ ->
        Box(modifier = Modifier.fillMaxSize().background(ReelColors.Background).windowInsetsPadding(WindowInsets.statusBars)) {
            val blurEnabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            val maxStripPx = with(LocalDensity.current) { 140.dp.toPx() }
            Box(modifier = Modifier.fillMaxSize().onGloballyPositioned { coords ->
                if (blurEnabled && coords.size.height > 0) {
                    val sh = minOf(coords.size.height.toFloat(), maxStripPx).toInt().coerceAtLeast(1)
                    backdropOrigin = Offset(coords.positionInRoot().x, coords.positionInRoot().y + (coords.size.height - sh).coerceAtLeast(0))
                }
            }.drawWithContent {
                drawContent()
                if (blurEnabled && !mediaScrolling && !eqScrolling && size.width > 0f && size.height > 0f) {
                    val sh = minOf(size.height, maxStripPx).toInt().coerceAtLeast(1); val topOff = (size.height - sh).coerceAtLeast(0f)
                    backdropLayer.record(size = IntSize(size.width.toInt().coerceAtLeast(1), sh)) { translate(top = -topOff) { this@drawWithContent.drawContent() } }
                }
            }) {
            AnimatedContent(
                targetState = activeTab, label = "powerampTabMorph",
                transitionSpec = { (fadeIn(ReelTransitions.springSpec) + scaleIn(ReelTransitions.springSpec, initialScale = 0.86f)) togetherWith (fadeOut(ReelTransitions.settleSpec) + scaleOut(ReelTransitions.settleSpec, targetScale = 1.10f)) }
            ) { tab ->
                when (tab) {
                    MainTab.EQUALIZER -> EqualizerScreen(
                        prefs = viewModel.prefs,
                        routeState = routeState,
                        onRequestImportFile = { importPicker.launch(arrayOf("*/*")) },
                        onNotify = viewModel::emitToast,
                        activeTrackPath = nowPlayingVideo?.path,
                        trackEqStore = app.trackEq,
                        bottomDockPadding = bottomDockHeight,
                        onScrollInProgressChanged = { eqScrolling = it }
                    )
                    MainTab.SETTINGS -> SettingsUpdateScreen(viewModel.prefs, viewModel.playbackRules, { showManageFolders = true }, viewModel::triggerRescan, { importPicker.launch(arrayOf("*/*")) }, viewModel::emitToast, onTrashFiles = { paths -> val m = viewModel.trashVault.moveToTrash(paths); if (m.isNotEmpty()) { viewModel.triggerRescan(silent = true); viewModel.emitTrashToast(m) }; m.size })
                    MainTab.LIBRARY, MainTab.SEARCH -> {
                        Box(modifier = Modifier.fillMaxSize()) {
                            Column(modifier = Modifier.fillMaxSize().graphicsLayer { val d = animDragExitState.value.coerceIn(0f, 1f); val s = 1f - d * 0.18f; scaleX = s; scaleY = s; translationX = d * 220f; translationY = d * 80f; alpha = (1f - d * 0.45f).coerceIn(0.55f, 1f) }) {
                                BrowserTopBar(
                                    title = if (tab == MainTab.SEARCH) "Search" else if (state.showLibraryHome) "Library" else state.snapshot.title,
                                    breadcrumb = if (tab == MainTab.SEARCH) "${state.snapshot.videos.size} results" else "${state.snapshot.breadcrumb} • ${state.snapshot.totalVideoCount} files",
                                    showBack = tab == MainTab.SEARCH || !state.showLibraryHome,
                                    onBack = { if (tab == MainTab.SEARCH) { viewModel.updateSearchQuery(""); activeTab = MainTab.LIBRARY } else viewModel.navigateUp() },
                                    onDragUpProgress = { dragExitProgress = it },
                                    onDragUpEnd = { commit -> dragExitProgress = 0f; if (commit) { if (tab == MainTab.SEARCH) { viewModel.updateSearchQuery(""); activeTab = MainTab.LIBRARY } else viewModel.navigateUp() } },
                                    onOpenLibraryHome = viewModel::openLibraryHome, onOpenViewOptions = { showViewOptions = true }, onAddFolder = { showFolderPicker = true },
                                    isScanningNewEntries = state.isScanningNewEntries,
                                    onScanNewEntries = viewModel::scanLibraryForNewEntries,
                                    onCancelScanNewEntries = viewModel::cancelScanNewEntries
                                )
                                if (state.isScanningNewEntries) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 4.dp)
                                    ) {
                                        LinearProgressIndicator(
                                            modifier = Modifier.fillMaxWidth(),
                                            color = ReelColors.Accent,
                                            trackColor = ReelColors.PlaceholderBg
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                state.newEntriesScanLabel
                                                    ?: "Scanning for new entries…",
                                                color = ReelColors.TextSecondary,
                                                fontSize = 12.sp,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                "Cancel",
                                                color = ReelColors.Accent,
                                                fontSize = 13.sp,
                                                modifier = Modifier.padding(start = 12.dp)
                                                    .clip(RoundedCornerShape(percent = 50))
                                                    .background(
                                                        ReelColors.Surface,
                                                        RoundedCornerShape(percent = 50)
                                                    )
                                                    .clickable {
                                                        viewModel.cancelScanNewEntries()
                                                    }
                                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                }
                                if (tab == MainTab.SEARCH) {
                                    LaunchedEffect(Unit) { runCatching { searchFocus.requestFocus() } }
                                    OutlinedTextField(
                                        value = searchField, onValueChange = { searchField = it; viewModel.updateSearchQuery(it.text) }, singleLine = true,
                                        placeholder = { Text("Search all videos & audio…") },
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); focusManager.clearFocus() }),
                                        trailingIcon = { if (searchField.text.isNotEmpty()) IconButton(onClick = { searchField = TextFieldValue(""); viewModel.updateSearchQuery("") }) { Icon(Icons.Rounded.Close, "Clear") } },
                                        shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).focusRequester(searchFocus)
                                    )
                                }

                                val navState = FolderNavState(state.showLibraryHome && tab == MainTab.LIBRARY, state.snapshot.category, curDir, state.activePlaylistId, navDepth)
                                AnimatedContent(
                                    targetState = navState, label = "powerampDepthZoom", modifier = Modifier.weight(1f).fillMaxWidth(),
                                    transitionSpec = {
                                        if (targetState.depth >= initialState.depth) (fadeIn(ReelTransitions.springSpec) + scaleIn(ReelTransitions.springSpec, initialScale = ReelTransitions.MIN_SCALE)) togetherWith (fadeOut(ReelTransitions.settleSpec) + scaleOut(ReelTransitions.settleSpec, targetScale = 1.22f))
                                        else (fadeIn(ReelTransitions.springSpec) + scaleIn(ReelTransitions.springSpec, initialScale = 1.22f)) togetherWith (fadeOut(ReelTransitions.settleSpec) + scaleOut(ReelTransitions.settleSpec, targetScale = ReelTransitions.MIN_SCALE))
                                    }
                                ) { target ->
                                    if (state.rootFolders.isEmpty() && !isSpecialCat) {
                                        EmptyFoldersState(onPickFolder = { showFolderPicker = true })
                                    } else if (target.showHome) {
                                        LibraryHomeView(
                                            state.totalLibraryVideos, state.rootFolders.size, state.playlists.size, state.topRatedCount, state.lowRatedCount,
                                            state.recentCount, state.longCount, state.vaultItems.size, state.trashItems.size, state.bookmarks, rulesMap.keys,
                                            canSwipeEnterPlayer = nowPlayingVideo != null, onSwipeEnterPlayerProgress = onInteractiveEnterProgress, onSwipeEnterPlayerEnd = onInteractiveEnterEnd,
                                            onSwipeRightToFolders = { viewModel.selectCategory(LibraryCategory.FOLDERS) },
                                            onOpenYouTubeStream = { showYouTubeDialog = true }, onOpenNetworkShares = { showNetworkShares = true },
                                            onSelectCategory = { c ->
                                                if (c == LibraryCategory.PRIVATE_VAULT && !vaultUnlocked) { viewModel.selectCategory(c); VaultAuthHelper.authenticate(context, onSuccess = { vaultUnlocked = true }, onError = { msg -> viewModel.emitToast(msg) }) }
                                                else viewModel.selectCategory(c)
                                            },
                                            onCategoryRule = { c -> val k = PlaybackRuleEntity.categoryKey(c.name); ruleTarget = PlaybackRuleTarget(c.label, "Playlist", k, PlaybackRuleEntity.TYPE_CATEGORY, existing = rulesMap[k]) },
                                            onOpenBookmark = { bm -> viewModel.launchBookmark(bm, onLaunchFeed) },
                                            onDeleteBookmark = { id -> scope.launch { viewModel.repository.deleteBookmark(id) } }
                                        )
                                    } else if (target.category == LibraryCategory.PLAYLISTS && target.playlistId == null) {
                                        PlaylistsListView(
                                            state.playlists, rulesMap.keys,
                                            onCreateClick = { showCreatePlaylist = true }, onImportYouTubeClick = { showYouTubeDialog = true }, onOpenPlaylist = viewModel::openCustomPlaylist,
                                            onRulePlaylist = { pl -> val k = PlaybackRuleEntity.playlistKey(pl.id); ruleTarget = PlaybackRuleTarget(pl.name, "Playlist", k, PlaybackRuleEntity.TYPE_PLAYLIST, existing = rulesMap[k]) },
                                            onRenamePlaylist = { renamePlaylistTarget = it }, onDeletePlaylist = { viewModel.deletePlaylist(it.id) }, canSwipeEnterPlayer = nowPlayingVideo != null,
                                            onSwipeBackProgress = { dragExitProgress = it }, onSwipeBackEnd = { c -> dragExitProgress = 0f; if (c) viewModel.navigateUp() }, onSwipeEnterPlayerProgress = onInteractiveEnterProgress, onSwipeEnterPlayerEnd = onInteractiveEnterEnd
                                        )
                                    } else if (target.category == LibraryCategory.TRASH_BIN) {
                                        TrashBinView(state.trashItems, { viewModel.undoTrash(listOf(it.trashPath)) }, { item -> scope.launch { viewModel.trashVault.deleteFromTrashForever(listOf(item.trashPath)) } }, { scope.launch { viewModel.trashVault.emptyTrash() } })
                                    } else if (target.category == LibraryCategory.PRIVATE_VAULT) {
                                        PrivateVaultView(vaultUnlocked, state.vaultItems, { VaultAuthHelper.authenticate(context, onSuccess = { vaultUnlocked = true }, onError = { msg -> viewModel.emitToast(msg) }) }, { vaultUnlocked = false; VaultThumbCache.clear(); VaultCrypto.clearCachedKey() }, { item -> viewModel.launchVaultItem(item, state.vaultItems, onLaunchFeed) }, { item -> scope.launch { viewModel.trashVault.unhideFromVault(item.vaultPath) } }, { item -> scope.launch { viewModel.trashVault.deleteFromVaultForever(item.vaultPath) } })
                                    } else {
                                        val targetGridState = remember(target) { LazyGridState() }
                                        val targetListState = remember(target) { LazyListState() }
                                        LaunchedEffect(targetGridState.isScrollInProgress, targetListState.isScrollInProgress) {
                                            mediaScrolling = targetGridState.isScrollInProgress || targetListState.isScrollInProgress
                                        }
                                        DisposableEffect(target) { onDispose { mediaScrolling = false } }
                                        BrowserMediaContent(
                                            state, nowPlayingVideo?.path, targetGridState, targetListState, bottomDockHeight,
                                            canSwipeBack = tab == MainTab.SEARCH || !state.showLibraryHome, canSwipeEnterPlayer = nowPlayingVideo != null,
                                            enablePullToRefresh = tab == MainTab.LIBRARY && target.dir == null && target.playlistId == null,
                                            onRefresh = viewModel::triggerRescan, onPinchZoomStep = viewModel::pinchZoomStep,
                                            onSwipeBackProgress = { dragExitProgress = it },
                                            onSwipeBackEnd = { commit -> dragExitProgress = 0f; if (commit) { if (tab == MainTab.SEARCH) { viewModel.updateSearchQuery(""); activeTab = MainTab.LIBRARY } else viewModel.navigateUp() } },
                                            onSwipeEnterPlayerProgress = onInteractiveEnterProgress, onSwipeEnterPlayerEnd = onInteractiveEnterEnd,
                                            onOpenFolder = viewModel::openFolder, onRuleFolder = { f -> val k = PlaybackRuleEntity.folderKey(f.path); ruleTarget = PlaybackRuleTarget(f.name, "Folder", k, PlaybackRuleEntity.TYPE_FOLDER, existing = rulesMap[k]) },
                                            onRenameFolder = { renameFolderTarget = it }, onDeleteFolder = { deleteFolderTarget = it },
                                            onVideoClick = { v -> if (state.selectionMode) viewModel.toggleSelectPath(v.path) else { keyboard?.hide(); focusManager.clearFocus(); viewModel.buildFeedLaunch(clickedVideo = v, onReady = onLaunchFeed) } },
                                            onVideoLongClick = { v -> viewModel.toggleSelectPath(v.path) },
                                            onRuleVideo = { v -> val k = PlaybackRuleEntity.videoKey(v.path); ruleTarget = PlaybackRuleTarget(v.displayName, "Video", k, PlaybackRuleEntity.TYPE_VIDEO, existing = rulesMap[k]) },
                                            onAddVideoToPlaylist = { v -> playlistAddPaths = listOf(v.path) },
                                            onRemoveVideoFromPlaylist = if (state.activePlaylistId != null) { v -> viewModel.removeFromActivePlaylist(v.path) } else null,
                                            onShareVideo = { v -> StorageAccess.shareFile(context, v.path) }, onLockVaultVideo = { v -> viewModel.lockInVault(listOf(v.path)) },
                                            onRenameVideo = { renameVideoTarget = it }, onDeleteVideo = { deleteVideoTargets = listOf(it) }
                                        )
                                    }
                                }
                            }

                            if (state.rootFolders.isNotEmpty() && !state.showLibraryHome && !isSpecialCat) {
                                FloatingActionPill(
                                    state.selectionMode, state.selectedPaths.size, state.snapshot.totalVideoCount > 0,
                                    onShufflePlay = { keyboard?.hide(); focusManager.clearFocus(); viewModel.buildFeedLaunch(forceShuffle = true, onReady = onLaunchFeed) }, onPlayFeed = { keyboard?.hide(); focusManager.clearFocus(); viewModel.buildFeedLaunch(onReady = onLaunchFeed) },
                                    onOpenSearch = { activeTab = MainTab.SEARCH }, onToggleSelect = viewModel::toggleSelectionMode, onSelectAll = viewModel::selectAllVisible,
                                    onRuleSelected = { ruleTarget = PlaybackRuleTarget("${state.selectedPaths.size} videos", "Selected Videos", null, PlaybackRuleEntity.TYPE_VIDEO, batchVideoPaths = state.selectedPaths.toList()) },
                                    onPlaylistSelected = { playlistAddPaths = state.selectedPaths.toList() },
                                    onVaultSelected = { viewModel.lockInVault(state.selectedPaths) }, onDeleteSelected = { deleteVideoTargets = state.snapshot.videos.filter { it.path in state.selectedPaths } },
                                    onOpenScopeRule = {
                                        val plId = state.activePlaylistId; val dir = state.snapshot.currentDir
                                        ruleTarget = when {
                                            plId != null -> { val k = PlaybackRuleEntity.playlistKey(plId); PlaybackRuleTarget(state.snapshot.title, "Playlist", k, PlaybackRuleEntity.TYPE_PLAYLIST, existing = rulesMap[k]) }
                                            dir != null -> { val k = PlaybackRuleEntity.folderKey(dir); PlaybackRuleTarget(state.snapshot.title, "Folder", k, PlaybackRuleEntity.TYPE_FOLDER, existing = rulesMap[k]) }
                                            else -> { val c = state.snapshot.category; val k = PlaybackRuleEntity.categoryKey(c.name); PlaybackRuleTarget(c.label, "Playlist", k, PlaybackRuleEntity.TYPE_CATEGORY, existing = rulesMap[k]) }
                                        }
                                    },
                                    onOpenViewOptions = { showViewOptions = true }, onOpenCustomOrder = { showCustomOrder = true },
                                    onManageFolders = { showManageFolders = true }, onRescan = viewModel::triggerRescan,
                                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bottomDockHeight + 8.dp)
                                )
                            }
                        }
                    }
                }
            }

            }
            PowerampBottomDock(
                activeTab, nowPlayingVideo, isPlayingNow, hasUpdateBadge, backdropLayer, backdropOrigin,
                onSelectTab = { tab -> val now = SystemClock.uptimeMillis(); val wasLibrary = activeTab == MainTab.LIBRARY; if (activeTab == MainTab.SEARCH && tab != MainTab.SEARCH) viewModel.updateSearchQuery(""); if (tab == MainTab.LIBRARY && wasLibrary && now - lastLibraryTap < 380L) { lastLibraryTap = 0L; activeTab = MainTab.SEARCH } else if (tab == MainTab.LIBRARY && wasLibrary) { lastLibraryTap = now; if (state.showLibraryHome) viewModel.selectCategory(LibraryCategory.FOLDERS) else viewModel.openLibraryHome() } else activeTab = tab },
                onMiniPlayerClick = { keyboard?.hide(); focusManager.clearFocus(); onMiniPlayerClick() }, onMiniDragEnterProgress = onInteractiveEnterProgress, onMiniDragEnterEnd = onInteractiveEnterEnd,
                onMiniPlayPause = onMiniPlayPause, onMiniSkip = onMiniSkip, onMiniDismiss = onMiniDismiss,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
            if (showNetworkShares) {
                viewModel.networkServers?.let { store ->
                    com.localreel.app.feature.network.NetworkBrowserSheet(store = store, prefs = viewModel.prefs, onPlayMedia = { vids, idx -> onLaunchFeed(FeedLaunchRequest(vids.toImmutableList(), idx, null, state.sortOption, state.sortDescending, 0L)) }, onDismiss = { showNetworkShares = false })
                }
            }
        }
    }
    BrowserDialogsHost(
        state, viewModel, viewModel.prefs, showViewOptions, showManageFolders, showFolderPicker, showCustomOrder,
        renameVideoTarget, renameFolderTarget, deleteVideoTargets, deleteFolderTarget, ruleTarget, playlistAddPaths, showCreatePlaylist, showYouTubeDialog, renamePlaylistTarget,
        onPlayYouTubeNow = { ext -> onLaunchFeed(FeedLaunchRequest(ext.items.toImmutableList(), 0, null, SortOption.CUSTOM, false, 1L, sourceCategory = LibraryCategory.PLAYLISTS)) },
        onSaveYouTubeAndPlay = { ext -> viewModel.saveAndLaunchYouTubePlaylist(ext, onLaunchFeed) },
        onDismissViewOptions = { showViewOptions = false }, onDismissManage = { showManageFolders = false }, onSwitchManageToPicker = { showManageFolders = false; showFolderPicker = true },
        onDismissPicker = { showFolderPicker = false }, onDismissCustomOrder = { showCustomOrder = false },
        onDismissRenameVideo = { renameVideoTarget = null }, onDismissRenameFolder = { renameFolderTarget = null },
        onDismissDeleteVideos = { deleteVideoTargets = emptyList() }, onDismissDeleteFolder = { deleteFolderTarget = null }, onDismissRule = { ruleTarget = null },
        onDismissPlaylistAdd = { playlistAddPaths = emptyList() }, onDismissCreatePlaylist = { showCreatePlaylist = false }, onDismissYouTube = { showYouTubeDialog = false }, onDismissRenamePlaylist = { renamePlaylistTarget = null }
    )
}
