package com.localreel.app.feature.browser

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.localreel.app.core.model.BrowserSnapshot
import com.localreel.app.core.model.FeedLaunchRequest
import com.localreel.app.core.model.SortOption
import com.localreel.app.core.model.VideoItem
import com.localreel.app.data.db.VideoEntity
import com.localreel.app.data.prefs.AppPrefs
import com.localreel.app.data.scanner.VideoRepository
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
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

@Immutable
data class BrowserUiState(
    val snapshot: BrowserSnapshot = BrowserSnapshot(null, "Folders", persistentListOf(), persistentListOf(), 0),
    val rootFolders: ImmutableSet<String> = persistentSetOf(),
    val sortOption: SortOption = SortOption.MODIFIED_DESC,
    val flattenFolders: Boolean = false,
    val searchQuery: String = "",
    val searchVisible: Boolean = false,
    val selectionMode: Boolean = false,
    val selectedPaths: ImmutableSet<String> = persistentSetOf(),
    val isScanning: Boolean = false,
    val shuffleSeed: Long = 1L
)

class BrowserViewModel(
    val repository: VideoRepository,
    val prefs: AppPrefs
) : ViewModel() {

    private val currentDirFlow = MutableStateFlow(resolveInitialDir(prefs))
    private val searchQueryFlow = MutableStateFlow("")
    private val shuffleSeedFlow = MutableStateFlow(System.currentTimeMillis())
    private var latestEntities: List<VideoEntity> = emptyList()

    private val _uiState = MutableStateFlow(BrowserUiState())
    val uiState: StateFlow<BrowserUiState> = _uiState.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    init {
        val baseFlow = combine(
            repository.allVideosFlow,
            prefs.rootFolders,
            currentDirFlow,
            prefs.flattenFolders,
            prefs.sortOption
        ) { entities, roots, dir, flatten, sort ->
            latestEntities = entities
            BaseInputs(entities, roots, dir, flatten, sort)
        }

        combine(baseFlow, searchQueryFlow, shuffleSeedFlow) { base, query, seed ->
            val snapshot = repository.buildSnapshot(
                base.entities, base.roots, base.dir, base.flatten, base.sort, query, seed
            )
            _uiState.update { state ->
                val validSelected = state.selectedPaths.filter { p -> snapshot.videos.any { it.path == p } }.toImmutableSet()
                state.copy(
                    snapshot = snapshot,
                    rootFolders = base.roots.toImmutableSet(),
                    sortOption = base.sort,
                    flattenFolders = base.flatten,
                    searchQuery = query,
                    shuffleSeed = seed,
                    selectedPaths = validSelected,
                    selectionMode = state.selectionMode && snapshot.videos.isNotEmpty()
                )
            }
        }.launchIn(viewModelScope)
    }

    private fun setCurrentDir(path: String?) {
        currentDirFlow.value = path
        prefs.setLastOpenedDir(path)
    }

    fun triggerRescan() {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true) }
            try {
                _messages.tryEmit("Synced ${repository.syncRoots(prefs.rootFolders.value)} videos")
            } finally {
                _uiState.update { it.copy(isScanning = false) }
            }
        }
    }

    fun addRootFolder(path: String) {
        val wasEmpty = prefs.rootFolders.value.isEmpty()
        prefs.addRootFolder(path)
        if (wasEmpty) setCurrentDir(path)
        triggerRescan()
    }

    fun removeRootFolder(path: String) {
        prefs.removeRootFolder(path)
        val cur = currentDirFlow.value
        if (cur == path || cur?.startsWith("$path${File.separator}") == true) setCurrentDir(null)
        triggerRescan()
    }

    fun openFolder(path: String) { clearSelection(); setCurrentDir(path) }

    fun navigateUp(): Boolean {
        if (_uiState.value.selectionMode) { clearSelection(); return true }
        if (_uiState.value.searchVisible) { setSearchVisible(false); return true }
        val current = currentDirFlow.value ?: return false
        val roots = prefs.rootFolders.value
        if (current in roots) { setCurrentDir(null); return true }
        val parent = File(current).parent
        setCurrentDir(parent?.takeIf { p -> roots.any { p == it || p.startsWith("$it${File.separator}") } })
        return true
    }

    fun setSortOption(option: SortOption) {
        if (option == SortOption.SHUFFLE) shuffleSeedFlow.value = System.currentTimeMillis()
        prefs.setSortOption(option)
    }

    fun toggleFlatten() { clearSelection(); prefs.setFlattenFolders(!prefs.flattenFolders.value) }

    fun setSearchVisible(visible: Boolean) {
        _uiState.update { it.copy(searchVisible = visible) }
        if (!visible) searchQueryFlow.value = ""
    }

    fun updateSearchQuery(query: String) { searchQueryFlow.value = query }

    fun toggleSelectionMode() {
        _uiState.update { s ->
            if (s.selectionMode) s.copy(selectionMode = false, selectedPaths = persistentSetOf())
            else s.copy(selectionMode = true)
        }
    }

    fun toggleSelectPath(path: String) {
        _uiState.update { s ->
            val next = if (path in s.selectedPaths) s.selectedPaths - path else s.selectedPaths + path
            s.copy(selectionMode = true, selectedPaths = next.toImmutableSet())
        }
    }

    fun selectAllVisible() {
        _uiState.update { s ->
            s.copy(selectionMode = true, selectedPaths = s.snapshot.videos.map { it.path }.toImmutableSet())
        }
    }

    fun clearSelection() { _uiState.update { it.copy(selectionMode = false, selectedPaths = persistentSetOf()) } }

    fun renameVideo(oldPath: String, newName: String) {
        viewModelScope.launch {
            repository.renameVideo(oldPath, newName)
                .onSuccess { _messages.tryEmit("Renamed to ${it.name}") }
                .onFailure { _messages.tryEmit(it.message ?: "Rename failed") }
        }
    }

    fun deletePaths(paths: Collection<String>) {
        if (paths.isEmpty()) return
        viewModelScope.launch {
            val deleted = repository.deleteVideos(paths)
            clearSelection()
            _messages.tryEmit("Deleted $deleted video(s)")
        }
    }

    fun renameFolder(oldPath: String, newName: String) {
        viewModelScope.launch {
            repository.renameFolder(oldPath, newName)
                .onSuccess { newPath ->
                    prefs.replaceRootFolder(oldPath, newPath)
                    val cur = currentDirFlow.value
                    if (cur == oldPath) setCurrentDir(newPath)
                    else if (cur?.startsWith("$oldPath${File.separator}") == true) {
                        setCurrentDir(newPath + cur.removePrefix(oldPath))
                    }
                    _messages.tryEmit("Folder renamed")
                }
                .onFailure { _messages.tryEmit(it.message ?: "Folder rename failed") }
        }
    }

    fun deleteFolder(path: String) {
        viewModelScope.launch {
            repository.deleteFolder(path)
                .onSuccess { count ->
                    prefs.removeRootFolder(path)
                    val cur = currentDirFlow.value
                    if (cur == path || cur?.startsWith("$path${File.separator}") == true) setCurrentDir(null)
                    _messages.tryEmit("Deleted folder ($count videos)")
                }
                .onFailure { _messages.tryEmit(it.message ?: "Folder delete failed") }
        }
    }

    fun saveCustomOrder(orderedPaths: List<String>) {
        viewModelScope.launch {
            repository.saveCustomOrder(orderedPaths)
            prefs.setSortOption(SortOption.CUSTOM)
            _messages.tryEmit("Custom order saved")
        }
    }

    fun buildFeedLaunch(clickedVideo: VideoItem? = null, forceShuffle: Boolean = false, onReady: (FeedLaunchRequest) -> Unit) {
        viewModelScope.launch {
            val state = _uiState.value
            val effectiveSort = if (forceShuffle) SortOption.SHUFFLE else state.sortOption
            val seed = if (forceShuffle) System.currentTimeMillis() else state.shuffleSeed
            val queue = if (clickedVideo != null && !forceShuffle && state.snapshot.videos.isNotEmpty()) {
                state.snapshot.videos.toList()
            } else {
                repository.buildPlaybackQueue(
                    latestEntities, state.snapshot.currentDir, state.flattenFolders,
                    effectiveSort, state.searchQuery, seed
                )
            }
            if (queue.isEmpty()) { _messages.tryEmit("No videos in this folder"); return@launch }
            val startIndex = clickedVideo?.let { t -> queue.indexOfFirst { it.path == t.path }.coerceAtLeast(0) } ?: 0
            onReady(
                FeedLaunchRequest(
                    queue.toImmutableList(), startIndex, effectiveSort, seed,
                    state.snapshot.currentDir, state.flattenFolders, state.searchQuery
                )
            )
        }
    }

    private data class BaseInputs(
        val entities: List<VideoEntity>, val roots: Set<String>, val dir: String?,
        val flatten: Boolean, val sort: SortOption
    )

    class Factory(private val repository: VideoRepository, private val prefs: AppPrefs) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = BrowserViewModel(repository, prefs) as T
    }

    private companion object {
        fun resolveInitialDir(prefs: AppPrefs): String? {
            val saved = prefs.getLastOpenedDir() ?: return null
            val roots = prefs.rootFolders.value
            val insideRoot = roots.any { saved == it || saved.startsWith("$it${File.separator}") }
            if (insideRoot && File(saved).isDirectory) return saved
            prefs.setLastOpenedDir(null)
            return null
        }
    }
}
