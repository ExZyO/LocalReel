package com.localreel.app.feature.browser

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.localreel.app.core.model.BookmarkItem
import com.localreel.app.core.model.BrowserSnapshot
import com.localreel.app.core.model.BrowserViewMode
import com.localreel.app.core.model.FeedLaunchRequest
import com.localreel.app.core.model.LayoutMode
import com.localreel.app.core.model.LibraryCategory
import com.localreel.app.core.model.SortOption
import com.localreel.app.core.model.TrashItem
import com.localreel.app.core.model.VaultItem
import com.localreel.app.core.model.VideoItem
import com.localreel.app.data.db.VideoEntity
import com.localreel.app.data.prefs.AppPrefs
import com.localreel.app.core.ui.PlaybackRuleTarget
import com.localreel.app.data.scanner.CustomPlaylistItem
import com.localreel.app.data.scanner.PlaybackRuleStore
import com.localreel.app.data.scanner.PlaylistRepository
import com.localreel.app.feature.media.ExtractedYouTubePlaylist
import com.localreel.app.feature.media.YouTubeStreamEngine
import com.localreel.app.data.scanner.TrashVaultRepository
import com.localreel.app.data.scanner.VideoRepository
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@Immutable
data class BrowserToast(val message: String, val undoTrashPaths: List<String> = emptyList())

@Immutable
data class BrowserUiState(
    val snapshot: BrowserSnapshot = BrowserSnapshot(null, LibraryCategory.FOLDERS, "Folders", "Library > Folders", persistentListOf(), persistentListOf(), 0),
    val showLibraryHome: Boolean = false, val rootFolders: ImmutableSet<String> = persistentSetOf(),
    val sortOption: SortOption = SortOption.MODIFIED, val sortDescending: Boolean = true,
    val viewMode: BrowserViewMode = BrowserViewMode.HIERARCHY, val layoutMode: LayoutMode = LayoutMode.GRID, val gridColumns: Int = 2,
    val showFileExt: Boolean = false, val showDurationBadge: Boolean = true, val searchQuery: String = "",
    val selectionMode: Boolean = false, val selectedPaths: ImmutableSet<String> = persistentSetOf(),
    val isScanning: Boolean = false, val isScanningNewEntries: Boolean = false,
    val newEntriesScanLabel: String? = null, val shuffleSeed: Long = 1L,
    val bookmarks: ImmutableList<BookmarkItem> = persistentListOf(), val trashItems: ImmutableList<TrashItem> = persistentListOf(),
    val vaultItems: ImmutableList<VaultItem> = persistentListOf(), val playlists: ImmutableList<CustomPlaylistItem> = persistentListOf(),
    val activePlaylistId: Long? = null, val totalLibraryVideos: Int = 0, val topRatedCount: Int = 0,
    val lowRatedCount: Int = 0, val recentCount: Int = 0, val longCount: Int = 0
)

@OptIn(FlowPreview::class)
class BrowserViewModel(
    val repository: VideoRepository,
    val trashVault: TrashVaultRepository,
    val playbackRules: PlaybackRuleStore,
    val playlistRepo: PlaylistRepository,
    val prefs: AppPrefs,
    private val trackEq: com.localreel.app.feature.dsp.PerTrackEqStore? = null,
    private val networkServersProvider: (() -> com.localreel.app.feature.network.NetworkServerStore)? = null
) : ViewModel() {

    /** Resolved on first access (network sheet), not at cold composition. */
    val networkServers: com.localreel.app.feature.network.NetworkServerStore? get() = networkServersProvider?.invoke()

    private val currentDirFlow = MutableStateFlow(resolveInitialDir(prefs)); private val categoryFlow = MutableStateFlow(LibraryCategory.FOLDERS)
    private val libraryHomeFlow = MutableStateFlow(false); private val searchQueryFlow = MutableStateFlow(""); private val shuffleSeedFlow = MutableStateFlow(System.currentTimeMillis()); private val activePlaylistIdFlow = MutableStateFlow<Long?>(null)

    @Volatile private var latestEntities: List<VideoEntity> = emptyList()
    @Volatile private var latestBookmarkPaths: Set<String> = emptySet()

    private val _uiState = MutableStateFlow(BrowserUiState())
    val uiState: StateFlow<BrowserUiState> = _uiState.asStateFlow()

    private val _toasts = MutableSharedFlow<BrowserToast>(extraBufferCapacity = 4)
    val toasts: SharedFlow<BrowserToast> = _toasts.asSharedFlow()

    init {
        val dataFlow = combine(repository.allVideosFlow.distinctUntilChanged(), repository.allBookmarksFlow.distinctUntilChanged(), prefs.rootFolders, currentDirFlow, categoryFlow) { e, b, r, d, c ->
            latestEntities = e
            latestBookmarkPaths = b.map { it.videoPath }.toSet()
            DataTuple(e, b, r, d, c)
        }
        val extraFlow = combine(trashVault.trashFlow, trashVault.vaultFlow, playlistRepo.playlistsFlow, activePlaylistIdFlow) { tr, va, pls, pid -> ExtraTuple(tr, va, pls, pid) }
        val viewPrefsFlow = combine(prefs.viewMode, combine(prefs.layoutMode, prefs.gridColumns) { l, c -> l to c }, prefs.sortOption, prefs.sortDescending, combine(prefs.showFileExt, prefs.showDurationBadge) { x, y -> x to y }) { vm, (lm, cols), s, desc, (ext, dur) ->
            ViewTuple(vm, lm, cols, s, desc, ext, dur)
        }
        val debouncedSearch = searchQueryFlow.debounce { q -> if (q.isEmpty()) 0L else 100L }
        val controlFlow = combine(libraryHomeFlow, debouncedSearch, shuffleSeedFlow) { h, q, seed -> Triple(h, q, seed) }

        var lastSnapKey: List<Any?>? = null; var lastSnapshot: BrowserSnapshot? = null
        var lastCountsEntities: List<VideoEntity>? = null; var lastCounts = intArrayOf(0, 0, 0, 0)
        var lastBm: List<BookmarkItem>? = null; var lastBmImm: ImmutableList<BookmarkItem> = persistentListOf()
        var lastTrash: List<TrashItem>? = null; var lastTrashImm: ImmutableList<TrashItem> = persistentListOf()
        var lastVault: List<VaultItem>? = null; var lastVaultImm: ImmutableList<VaultItem> = persistentListOf()
        var lastPls: List<CustomPlaylistItem>? = null; var lastPlsImm: ImmutableList<CustomPlaylistItem> = persistentListOf()
        combine(dataFlow, extraFlow, viewPrefsFlow, controlFlow) { data, extra, vp, (showHome, query, seed) ->
            val activePl = extra.activePlId?.let { id -> extra.playlists.firstOrNull { it.id == id } }
            // Snapshot inputs only: layout/cols/ext/duration prefs don't affect it, so
            // changing those reuses the cached snapshot instead of resorting/remapping.
            val snapKey = listOf<Any?>(data.entities, data.roots, data.category, data.dir, vp.viewMode, vp.sort, vp.desc, query, seed, data.bookmarks, activePl)
            val cachedSnap = lastSnapshot
            val snapshot = if (cachedSnap != null && lastSnapKey?.let { k -> k.indices.all { i -> if (i == 0 || i == 9) k[i] === snapKey[i] else k[i] == snapKey[i] } } == true) cachedSnap
            else if (query.isBlank() && data.category == LibraryCategory.PLAYLISTS && activePl != null) {
                val byPath = data.entities.associateBy { it.path }
                val ordered = ArrayList<VideoItem>(activePl.videoPaths.size)
                activePl.videoPaths.forEachIndexed { i, p ->
                    val rawP = p.substringBefore("|")
                    if (YouTubeStreamEngine.isYouTubePath(rawP)) {
                        val vid = YouTubeStreamEngine.extractVideoId(rawP)
                        if (vid != null) {
                            ordered += YouTubeStreamEngine.buildVideoItem(
                                vid,
                                p.substringAfter("|", "").ifBlank { "YouTube ${i + 1}" },
                                activePl.name,
                                0L,
                                YouTubeStreamEngine.isYouTubeAudioOnlyPath(rawP),
                                i
                            )
                        }
                    } else {
                        byPath[p]?.let { entity ->
                            ordered += with(com.localreel.app.data.scanner.VideoQueryHelper) { entity.toUiModel() }
                        }
                    }
                }
                val finalItems = if (vp.sort == SortOption.SHUFFLE) ordered.shuffled(kotlin.random.Random(seed)) else ordered
                BrowserSnapshot(
                    currentDir = null,
                    category = LibraryCategory.PLAYLISTS,
                    title = activePl.name,
                    breadcrumb = "Library > Playlists > ${activePl.name}",
                    folders = persistentListOf(),
                    videos = finalItems.toImmutableList(),
                    totalVideoCount = finalItems.size
                )
            } else {
                repository.buildSnapshot(data.entities, data.roots, data.category, data.dir, vp.viewMode, vp.sort, vp.desc, query, seed, latestBookmarkPaths)
            }
            lastSnapKey = snapKey; lastSnapshot = snapshot
            if (lastCountsEntities !== data.entities) {
                lastCountsEntities = data.entities
                var top = 0; var low = 0; var recent = 0; var long = 0
                for (e in data.entities) { if (e.rating >= 4) top++; if (e.rating in 1..2) low++; if (e.lastPlayedAt > 0L) recent++; if (e.durationMs >= 5L * 60L * 1000L) long++ }
                lastCounts = intArrayOf(top, low, recent, long)
            }
            if (lastBm !== data.bookmarks) { lastBm = data.bookmarks; lastBmImm = data.bookmarks.toImmutableList() }
            if (lastTrash !== extra.trash) { lastTrash = extra.trash; lastTrashImm = extra.trash.toImmutableList() }
            if (lastVault !== extra.vault) { lastVault = extra.vault; lastVaultImm = extra.vault.toImmutableList() }
            if (lastPls !== extra.playlists) { lastPls = extra.playlists; lastPlsImm = extra.playlists.toImmutableList() }
            _uiState.update { state ->
                val validSelected = if (state.selectedPaths.isEmpty()) state.selectedPaths else { val visible = snapshot.videos.mapTo(HashSet(snapshot.videos.size)) { it.path }; state.selectedPaths.filter { it in visible }.toImmutableSet() }
                state.copy(
                    snapshot = snapshot,
                    showLibraryHome = showHome && query.isBlank(),
                    rootFolders = data.roots.toImmutableSet(),
                    sortOption = vp.sort, sortDescending = vp.desc,
                    viewMode = vp.viewMode, layoutMode = vp.layoutMode, gridColumns = vp.cols,
                    showFileExt = vp.showExt, showDurationBadge = vp.showDur,
                    searchQuery = query, shuffleSeed = seed,
                    selectedPaths = validSelected,
                    selectionMode = state.selectionMode && snapshot.videos.isNotEmpty(),
                    bookmarks = lastBmImm, trashItems = lastTrashImm,
                    vaultItems = lastVaultImm, playlists = lastPlsImm, activePlaylistId = activePl?.id,
                    totalLibraryVideos = data.entities.size, topRatedCount = lastCounts[0],
                    lowRatedCount = lastCounts[1], recentCount = lastCounts[2], longCount = lastCounts[3]
                )
            }
        }.flowOn(Dispatchers.Default).launchIn(viewModelScope)
    }

    private fun setCurrentDir(path: String?) { currentDirFlow.value = path; prefs.setLastOpenedDir(path) }
    fun openLibraryHome() { clearSelection(); libraryHomeFlow.value = true }

    fun selectCategory(cat: LibraryCategory) {
        clearSelection(); libraryHomeFlow.value = false; activePlaylistIdFlow.value = null; categoryFlow.value = cat
        if (cat == LibraryCategory.FOLDERS && currentDirFlow.value == null) currentDirFlow.value = resolveInitialDir(prefs)
    }

    private var scanNewEntriesJob: Job? = null

    /** Incremental: adds only new video/audio files. No deletes, no reparse of known files. */
    fun scanLibraryForNewEntries() {
        if (scanNewEntriesJob?.isActive == true) {
            _toasts.tryEmit(BrowserToast("Scan for new entries already running")); return
        }
        // Separate flag from full sync (isScanning): never claim/clear the other's state.
        if (_uiState.value.isScanning) {
            _toasts.tryEmit(BrowserToast("Library sync already running — try again when it finishes")); return
        }
        if (prefs.rootFolders.value.isEmpty()) {
            _toasts.tryEmit(BrowserToast("No library folders selected — add a folder first")); return
        }
        // Progress callbacks arrive off the main thread; cancellation toast reads this.
        val lastAdded = AtomicInteger(0)
        scanNewEntriesJob = viewModelScope.launch {
            _uiState.update {
                it.copy(isScanningNewEntries = true, newEntriesScanLabel = "Scanning for new entries…")
            }
            try {
                val added = repository.scanNewEntries(
                    prefs.rootFolders.value, prefs.showHiddenFiles.value, prefs.respectNomedia.value
                ) { scanned, newFound, addedSoFar ->
                    lastAdded.set(addedSoFar)
                    _uiState.update {
                        it.copy(newEntriesScanLabel = "Scanning… $scanned files checked • $newFound new • $addedSoFar added")
                    }
                }
                _toasts.tryEmit(BrowserToast(
                    if (added == 0) "No new entries found"
                    else "Added $added new ${if (added == 1) "entry" else "entries"}"
                ))
            } catch (e: CancellationException) {
                val kept = lastAdded.get()
                _toasts.tryEmit(BrowserToast(
                    "Scan cancelled — $kept new ${if (kept == 1) "entry" else "entries"} kept"
                ))
                throw e
            } catch (e: Exception) {
                _toasts.tryEmit(BrowserToast("Scan failed: ${e.message ?: "unknown error"}"))
            } finally {
                _uiState.update { it.copy(isScanningNewEntries = false, newEntriesScanLabel = null) }
            }
        }
    }

    fun cancelScanNewEntries() {
        if (scanNewEntriesJob?.isActive != true) return
        _uiState.update { it.copy(newEntriesScanLabel = "Cancelling…") }
        scanNewEntriesJob?.cancel()
    }

    fun triggerRescan(silent: Boolean = false) {
        if (_uiState.value.isScanningNewEntries) {
            if (!silent) _toasts.tryEmit(BrowserToast("Scan for new entries running — try again when it finishes"))
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true) }
            try { trashVault.purgeExpiredTrash(); val count = repository.syncRoots(prefs.rootFolders.value, prefs.showHiddenFiles.value, prefs.respectNomedia.value); if (!silent) _toasts.tryEmit(BrowserToast("Synced $count media files")) }
            finally { _uiState.update { it.copy(isScanning = false) } }
        }
    }

    fun addRootFolder(path: String) { val wasEmpty = prefs.rootFolders.value.isEmpty(); prefs.addRootFolder(path); if (wasEmpty) { libraryHomeFlow.value = false; categoryFlow.value = LibraryCategory.FOLDERS; setCurrentDir(path) }; triggerRescan() }
    fun removeRootFolder(path: String) { prefs.removeRootFolder(path); val cur = currentDirFlow.value; if (cur == path || cur?.startsWith("$path${File.separator}") == true) setCurrentDir(null); triggerRescan() }

    fun openFolder(path: String) { clearSelection(); libraryHomeFlow.value = false; activePlaylistIdFlow.value = null; categoryFlow.value = LibraryCategory.FOLDERS; setCurrentDir(path) }
    fun openCustomPlaylist(pl: CustomPlaylistItem) { clearSelection(); libraryHomeFlow.value = false; categoryFlow.value = LibraryCategory.PLAYLISTS; activePlaylistIdFlow.value = pl.id }
    fun saveAndLaunchYouTubePlaylist(extracted: ExtractedYouTubePlaylist, onReady: (FeedLaunchRequest) -> Unit) {
        viewModelScope.launch {
            val plId = playlistRepo.createPlaylist(extracted.title, extracted.items.map { "${it.path}|${it.displayName.replace("|", "-")}" })
            _toasts.tryEmit(BrowserToast("Saved \"${extracted.title}\" (${extracted.items.size} streams)"))
            onReady(FeedLaunchRequest(extracted.items.toImmutableList(), 0, null, SortOption.CUSTOM, false, 1L, sourceCategory = LibraryCategory.PLAYLISTS, sourcePlaylistId = plId))
        }
    }

    fun createPlaylist(name: String, paths: Collection<String> = emptyList()) { viewModelScope.launch { playlistRepo.createPlaylist(name, paths); clearSelection(); _toasts.tryEmit(BrowserToast("Created playlist \"$name\"")) } }
    fun addToPlaylist(pl: CustomPlaylistItem, paths: Collection<String>) { viewModelScope.launch { val n = playlistRepo.addVideos(pl.id, paths); clearSelection(); _toasts.tryEmit(BrowserToast("Added $n item(s) to ${pl.name}")) } }
    fun renamePlaylist(id: Long, name: String) { viewModelScope.launch { playlistRepo.renamePlaylist(id, name); _toasts.tryEmit(BrowserToast("Playlist renamed")) } }
    fun deletePlaylist(id: Long) { viewModelScope.launch { if (activePlaylistIdFlow.value == id) activePlaylistIdFlow.value = null; playlistRepo.deletePlaylist(id); _toasts.tryEmit(BrowserToast("Playlist deleted")) } }
    fun removeFromActivePlaylist(path: String) { val pid = activePlaylistIdFlow.value ?: return; viewModelScope.launch { playlistRepo.removeVideo(pid, path); _toasts.tryEmit(BrowserToast("Removed from playlist")) } }

    fun navigateUp(): Boolean {
        if (_uiState.value.selectionMode) { clearSelection(); return true }
        if (searchQueryFlow.value.isNotEmpty()) { searchQueryFlow.value = ""; return true }
        if (activePlaylistIdFlow.value != null) { activePlaylistIdFlow.value = null; return true }
        if (categoryFlow.value != LibraryCategory.FOLDERS) { categoryFlow.value = LibraryCategory.FOLDERS; libraryHomeFlow.value = true; return true }
        val current = currentDirFlow.value ?: return if (!libraryHomeFlow.value) { libraryHomeFlow.value = true; true } else false
        val roots = prefs.rootFolders.value
        if (current in roots) { setCurrentDir(null); return true }
        val parent = File(current).parent
        setCurrentDir(parent?.takeIf { p -> roots.any { p == it || p.startsWith("$it${File.separator}") } })
        return true
    }

    fun pinchZoomStep(zoomIn: Boolean) {
        val isList = prefs.layoutMode.value == LayoutMode.LIST; val cols = prefs.gridColumns.value
        if (zoomIn) { if (!isList && cols > 2) prefs.setGridColumns(cols - 1) else if (!isList) prefs.setLayoutMode(LayoutMode.LIST) }
        else { if (isList) { prefs.setLayoutMode(LayoutMode.GRID); prefs.setGridColumns(2) } else if (cols < 4) prefs.setGridColumns(cols + 1) }
    }

    fun emitToast(msg: String) { _toasts.tryEmit(BrowserToast(msg)) }
    fun emitTrashToast(trashedPaths: List<String>) {
        if (trashedPaths.isNotEmpty()) _toasts.tryEmit(BrowserToast("Moved ${trashedPaths.size} file(s) to Trash", undoTrashPaths = trashedPaths))
    }

    fun setSort(option: SortOption, descending: Boolean) {
        if (option == SortOption.SHUFFLE) shuffleSeedFlow.value = System.currentTimeMillis()
        prefs.setSortOption(option); prefs.setSortDescending(descending)
    }

    fun updateSearchQuery(query: String) { searchQueryFlow.value = query }
    fun toggleSelectionMode() = _uiState.update { s -> if (s.selectionMode) s.copy(selectionMode = false, selectedPaths = persistentSetOf()) else s.copy(selectionMode = true) }
    fun toggleSelectPath(path: String) = _uiState.update { s -> s.copy(selectionMode = true, selectedPaths = (if (path in s.selectedPaths) s.selectedPaths - path else s.selectedPaths + path).toImmutableSet()) }
    fun selectAllVisible() = _uiState.update { s -> s.copy(selectionMode = true, selectedPaths = s.snapshot.videos.map { it.path }.toImmutableSet()) }
    fun clearSelection() = _uiState.update { it.copy(selectionMode = false, selectedPaths = persistentSetOf()) }

    fun renameVideo(oldPath: String, newName: String) {
        viewModelScope.launch { repository.renameVideo(oldPath, newName).onSuccess { playbackRules.remapVideoPath(oldPath, it.path); playlistRepo.remapVideoPath(oldPath, it.path); trackEq?.remapPath(oldPath, it.path); _toasts.tryEmit(BrowserToast("Renamed to ${it.name}")) }.onFailure { _toasts.tryEmit(BrowserToast(it.message ?: "Rename failed")) } }
    }

    fun moveToTrash(paths: Collection<String>) { if (paths.isNotEmpty()) viewModelScope.launch { val m = trashVault.moveToTrash(paths); clearSelection(); if (m.isNotEmpty()) _toasts.tryEmit(BrowserToast("Moved ${m.size} file(s) to Trash", undoTrashPaths = m)) } }
    fun undoTrash(trashPaths: List<String>) { viewModelScope.launch { val c = trashVault.restoreFromTrash(trashPaths); if (c > 0) _toasts.tryEmit(BrowserToast("Restored $c file(s)")) } }
    fun lockInVault(paths: Collection<String>) { if (paths.isNotEmpty()) viewModelScope.launch { val c = trashVault.lockInVault(paths); clearSelection(); if (c > 0) _toasts.tryEmit(BrowserToast("Encrypted $c file(s) in Vault")) } }

    fun renameFolder(oldPath: String, newName: String) {
        viewModelScope.launch {
            repository.renameFolder(oldPath, newName).onSuccess { np ->
                prefs.replaceRootFolder(oldPath, np); playbackRules.remapFolderPath(oldPath, np)
                playlistRepo.remapFolderPrefix(oldPath, np); trackEq?.remapFolderPrefix(oldPath, np)
                val cur = currentDirFlow.value; if (cur == oldPath) setCurrentDir(np) else if (cur?.startsWith("$oldPath${File.separator}") == true) setCurrentDir(np + cur.removePrefix(oldPath))
                _toasts.tryEmit(BrowserToast("Folder renamed"))
            }.onFailure { _toasts.tryEmit(BrowserToast(it.message ?: "Folder rename failed")) }
        }
    }

    fun deleteFolder(path: String) {
        viewModelScope.launch {
            repository.deleteFolder(path).onSuccess { c ->
                prefs.removeRootFolder(path); val cur = currentDirFlow.value; if (cur == path || cur?.startsWith("$path${File.separator}") == true) setCurrentDir(null)
                _toasts.tryEmit(BrowserToast("Deleted folder ($c files)"))
            }.onFailure { _toasts.tryEmit(BrowserToast(it.message ?: "Folder delete failed")) }
        }
    }

    fun savePlaybackRule(target: PlaybackRuleTarget, startFromBeginning: Int, clipStartMs: Long?, clipEndMs: Long?) {
        viewModelScope.launch {
            if (target.batchVideoPaths.isNotEmpty()) {
                playbackRules.saveBatchVideoRules(target.batchVideoPaths, startFromBeginning, clipStartMs, clipEndMs); clearSelection()
                _toasts.tryEmit(BrowserToast("Updated rules for ${target.batchVideoPaths.size} video(s)"))
            } else if (target.targetKey != null) {
                playbackRules.saveRule(target.targetKey, target.targetType, startFromBeginning, clipStartMs, clipEndMs)
                _toasts.tryEmit(BrowserToast("Saved playback rule for ${target.title}"))
            }
        }
    }

    fun saveCustomOrder(orderedPaths: List<String>) {
        viewModelScope.launch { repository.saveCustomOrder(orderedPaths); prefs.setSortOption(SortOption.CUSTOM); _toasts.tryEmit(BrowserToast("Custom order saved")) }
    }

    fun buildFeedLaunch(clickedVideo: VideoItem? = null, startPositionMs: Long? = null, forceShuffle: Boolean = false, onReady: (FeedLaunchRequest) -> Unit) {
        viewModelScope.launch {
            val s = _uiState.value
            val effectiveSort = if (forceShuffle) SortOption.SHUFFLE else s.sortOption
            val seed = if (forceShuffle) System.currentTimeMillis() else s.shuffleSeed
            val queue = when {
                s.activePlaylistId != null -> if (forceShuffle) s.snapshot.videos.shuffled(kotlin.random.Random(seed)) else s.snapshot.videos.toList()
                clickedVideo != null && !forceShuffle && s.snapshot.videos.isNotEmpty() -> s.snapshot.videos.toList()
                else -> repository.buildPlaybackQueue(latestEntities, s.snapshot.category, s.snapshot.currentDir, s.viewMode, effectiveSort, s.sortDescending, s.searchQuery, seed, latestBookmarkPaths)
            }
            if (queue.isEmpty()) { _toasts.tryEmit(BrowserToast("No playable media here")); return@launch }
            val idx = clickedVideo?.let { t -> queue.indexOfFirst { it.path == t.path }.coerceAtLeast(0) } ?: 0
            onReady(FeedLaunchRequest(queue.toImmutableList(), idx, startPositionMs, effectiveSort, s.sortDescending, seed, sourceCategory = s.snapshot.category, sourcePlaylistId = s.activePlaylistId))
        }
    }

    fun launchVaultItem(clicked: VaultItem, allVault: List<VaultItem>, onReady: (FeedLaunchRequest) -> Unit) {
        val q = allVault.map { trashVault.vaultItemToVideoItem(it) }; onReady(FeedLaunchRequest(q.toImmutableList(), q.indexOfFirst { it.path == clicked.vaultPath }.coerceAtLeast(0), null, SortOption.MODIFIED, true, 1L, fromVault = true))
    }

    fun launchBookmark(bm: BookmarkItem, onReady: (FeedLaunchRequest) -> Unit) {
        viewModelScope.launch {
            val all = repository.buildPlaybackQueue(latestEntities, LibraryCategory.ALL_VIDEOS, null, BrowserViewMode.ALL_FILES, SortOption.MODIFIED, true, "", shuffleSeedFlow.value, latestBookmarkPaths)
            val idx = all.indexOfFirst { it.path == bm.videoPath }
            if (idx < 0) _toasts.tryEmit(BrowserToast("Bookmarked file no longer exists"))
            else onReady(FeedLaunchRequest(all.toImmutableList(), idx, bm.positionMs, SortOption.MODIFIED, true, shuffleSeedFlow.value, sourceCategory = LibraryCategory.BOOKMARKS))
        }
    }

    private data class DataTuple(val entities: List<VideoEntity>, val bookmarks: List<BookmarkItem>, val roots: Set<String>, val dir: String?, val category: LibraryCategory)
    private data class ExtraTuple(val trash: List<TrashItem>, val vault: List<VaultItem>, val playlists: List<CustomPlaylistItem>, val activePlId: Long?)
    private data class ViewTuple(val viewMode: BrowserViewMode, val layoutMode: LayoutMode, val cols: Int, val sort: SortOption, val desc: Boolean, val showExt: Boolean, val showDur: Boolean)

    class Factory(
        private val repository: VideoRepository,
        private val trashVault: TrashVaultRepository,
        private val playbackRules: PlaybackRuleStore,
        private val playlists: PlaylistRepository,
        private val prefs: AppPrefs,
        private val trackEq: com.localreel.app.feature.dsp.PerTrackEqStore? = null,
        private val networkServersProvider: (() -> com.localreel.app.feature.network.NetworkServerStore)? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = BrowserViewModel(repository, trashVault, playbackRules, playlists, prefs, trackEq, networkServersProvider) as T
    }

    private companion object {
        fun resolveInitialDir(prefs: AppPrefs): String? {
            val saved = prefs.getLastOpenedDir() ?: return null
            val roots = prefs.rootFolders.value
            if (roots.any { saved == it || saved.startsWith("$it${File.separator}") }) return saved
            prefs.setLastOpenedDir(null); return null
        }
    }
}
