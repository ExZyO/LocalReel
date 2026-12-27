package com.localreel.app.feature.network

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localreel.app.core.model.LayoutMode
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.data.prefs.AppPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext

/**
 * Full-screen SMB / WebDAV (e.g. TorBox) browser styled identically to LocalReel's normal folders,
 * with Grid/List layout toggle, Sort By menu, and background memory-mapped ARM64 NEON instant search.
 */
@Composable
fun NetworkBrowserSheet(
    store: NetworkServerStore,
    prefs: AppPrefs,
    onPlayMedia: (videos: List<VideoItem>, startIndex: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    val servers by store.servers.collectAsStateWithLifecycle()
    val layoutMode by prefs.layoutMode.collectAsStateWithLifecycle()
    val gridColumns by prefs.gridColumns.collectAsStateWithLifecycle()
    val showExt by prefs.showFileExt.collectAsStateWithLifecycle()

    var activeServer by remember { mutableStateOf<NetworkServer?>(null) }
    var currentPath by remember { mutableStateOf("") }
    var addingServer by remember { mutableStateOf(false) }
    var listing by remember { mutableStateOf<NetworkDirectoryListing?>(null) }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var reloadEpoch by remember { mutableIntStateOf(0) }

    var sortMode by remember { mutableStateOf(NetworkSortMode.NAME_ASC) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    val dirGridState = rememberLazyGridState()
    val dirListState = rememberLazyListState()
    val searchGridState = rememberLazyGridState()
    val searchListState = rememberLazyListState()
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchHitIndices by remember { mutableStateOf(IntArray(0)) }
    var searchTotalMatches by remember { mutableIntStateOf(0) }

    LaunchedEffect(sortMode, currentPath, activeServer?.id) {
        dirGridState.scrollToItem(0)
        dirListState.scrollToItem(0)
    }
    LaunchedEffect(sortMode, searchQuery, activeServer?.id) {
        searchGridState.scrollToItem(0)
        searchListState.scrollToItem(0)
    }

    val activeSrv = activeServer
    val indexState by remember(activeSrv?.id) {
        activeSrv?.let { NetworkCatalogIndexer.stateFlow(it.id) } ?: flowOf(NetworkIndexState())
    }.collectAsStateWithLifecycle(NetworkIndexState())

    LaunchedEffect(activeSrv?.id) {
        val srv = activeSrv ?: return@LaunchedEffect
        NetworkCatalogIndexer.ensureIndexed(context, srv, forceReindex = false)
    }

    LaunchedEffect(activeSrv, currentPath, reloadEpoch) {
        val srv = activeSrv ?: return@LaunchedEffect
        loading = true; errorMsg = null
        NetworkMediaClient.listDirectory(srv, currentPath, forceRefresh = reloadEpoch > 0)
            .onSuccess { listing = it }
            .onFailure { errorMsg = it.message ?: "Connection failed" }
        loading = false
    }

    // Debounced zero-heap NEON SIMD search over the server's memory-mapped catalog (off main thread).
    LaunchedEffect(activeSrv?.id, searchQuery, sortMode, indexState.ready, indexState.builtAtMs) {
        val srv = activeSrv
        val q = searchQuery.trim()
        if (srv == null || q.isEmpty()) {
            searchHitIndices = IntArray(0); searchTotalMatches = 0
            return@LaunchedEffect
        }
        delay(65L)
        val mmapStore = NetworkCatalogIndexer.getOrOpenStore(context, srv.id)
        if (mmapStore != null) {
            val (hits, total) = withContext(Dispatchers.Default) {
                NetworkCatalogIndexer.searchSortedIndices(mmapStore, q, sortMode)
            }
            searchHitIndices = hits
            searchTotalMatches = total
        } else {
            searchHitIndices = IntArray(0); searchTotalMatches = 0
        }
    }

    fun navigateBack() {
        when {
            addingServer -> addingServer = false
            searchOpen && searchQuery.isNotEmpty() -> searchQuery = ""
            searchOpen -> { searchOpen = false; keyboard?.hide(); focusManager.clearFocus() }
            currentPath.isNotEmpty() -> currentPath = currentPath.substringBeforeLast('/', "")
            activeServer != null -> { activeServer = null; listing = null; errorMsg = null; searchQuery = ""; searchOpen = false }
            else -> onDismiss()
        }
    }

    BackHandler { navigateBack() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ReelColors.Background)
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        // Same full-screen top bar style as normal LocalReel folders
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = ::navigateBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = ReelColors.TextPrimary)
            }
            Column(modifier = Modifier.weight(1f).padding(horizontal = 2.dp)) {
                val title = when {
                    addingServer -> "Add Network Server"
                    activeSrv != null -> if (currentPath.isEmpty()) activeSrv.name else currentPath.substringAfterLast('/')
                    else -> "Network Shares"
                }
                Text(title, color = ReelColors.TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = when {
                    addingServer -> "WebDAV (TorBox) or SMB share"
                    activeSrv != null -> {
                        val pathLabel = if (currentPath.isEmpty()) "/" else "/$currentPath"
                        if (searchQuery.isNotBlank()) "$searchTotalMatches matches • ${sortMode.label}"
                        else "$pathLabel • ${sortMode.label}"
                    }
                    else -> "${servers.size} saved server(s)"
                }
                Text(sub, color = ReelColors.TextSecondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            if (activeSrv == null && !addingServer) {
                IconButton(onClick = { addingServer = true }) { Icon(Icons.Rounded.Add, "Add Server", tint = ReelColors.Accent) }
            } else if (activeSrv != null && !addingServer) {
                IconButton(onClick = { searchOpen = !searchOpen; if (!searchOpen) { searchQuery = ""; keyboard?.hide() } }) {
                    Icon(Icons.Rounded.Search, "Search", tint = if (searchOpen) ReelColors.Accent else ReelColors.TextPrimary)
                }
                Box {
                    IconButton(onClick = { sortMenuOpen = true }) {
                        Icon(Icons.AutoMirrored.Rounded.Sort, "Sort by", tint = ReelColors.TextPrimary)
                    }
                    if (sortMenuOpen) {
                        DropdownMenu(expanded = true, onDismissRequest = { sortMenuOpen = false }, containerColor = ReelColors.SurfaceElevated) {
                            NetworkSortMode.entries.forEach { mode ->
                                DropdownMenuItem(
                                    text = { Text(mode.label, color = if (mode == sortMode) ReelColors.Accent else ReelColors.TextPrimary, fontWeight = if (mode == sortMode) FontWeight.Bold else FontWeight.Normal) },
                                    onClick = { sortMode = mode; sortMenuOpen = false }
                                )
                            }
                        }
                    }
                }
                IconButton(onClick = { prefs.setLayoutMode(if (layoutMode == LayoutMode.GRID) LayoutMode.LIST else LayoutMode.GRID) }) {
                    Icon(if (layoutMode == LayoutMode.GRID) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView, "Toggle layout", tint = ReelColors.TextPrimary)
                }
                IconButton(onClick = {
                    if (!loading) {
                        reloadEpoch++
                        NetworkCatalogIndexer.ensureIndexed(context, activeSrv, forceReindex = true)
                    }
                }) {
                    Icon(Icons.Rounded.Refresh, "Refresh & Re-index", tint = ReelColors.Accent)
                }
            }
        }

        // Instant Search field + background mmap index status pill
        if (activeSrv != null && !addingServer && searchOpen) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                singleLine = true,
                placeholder = { Text("Instant search across all folders on ${activeSrv.name}…") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); focusManager.clearFocus() }),
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) { Icon(Icons.Rounded.Close, "Clear") }
                    }
                },
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val statusText = when {
                    indexState.isIndexing -> "Indexing server… ${indexState.indexedCount} items (${indexState.foldersScanned} folders)"
                    indexState.rateLimited -> "Indexed ${indexState.indexedCount} items (paused for server rate limit)"
                    indexState.ready -> "Indexed ${indexState.indexedCount} items • Instant Search ready"
                    else -> "Preparing instant search index…"
                }
                Text(statusText, color = if (indexState.rateLimited) ReelColors.AccentAmber else if (indexState.ready) ReelColors.AccentGreen else ReelColors.TextSecondary, fontSize = 11.5.sp)
                if (!indexState.isIndexing) {
                    Text(
                        text = "Re-index",
                        color = ReelColors.Accent,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(4.dp)).clickable {
                            NetworkCatalogIndexer.ensureIndexed(context, activeSrv, forceReindex = true)
                        }.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                addingServer -> AddNetworkServerForm(
                    onSave = { srv -> store.save(srv); addingServer = false },
                    onCancel = { addingServer = false }
                )
                activeSrv == null -> NetworkServerList(
                    servers = servers,
                    onSelect = { srv -> activeServer = srv; currentPath = ""; listing = null; reloadEpoch = 0 },
                    onDelete = { srv -> store.delete(srv.id); NetworkCatalogIndexer.clearServer(context, srv.id) },
                    onAddClick = { addingServer = true }
                )
                searchQuery.isNotBlank() -> {
                    val mmapStore = NetworkCatalogIndexer.getLoadedStore(activeSrv.id)
                    if (mmapStore != null) {
                        NetworkInstantSearchResults(
                            server = activeSrv,
                            store = mmapStore,
                            hitIndices = searchHitIndices,
                            layoutMode = layoutMode,
                            gridColumns = gridColumns,
                            showExt = showExt,
                            gridState = searchGridState,
                            listState = searchListState,
                            onOpenFolder = { path -> currentPath = path; searchQuery = ""; searchOpen = false; keyboard?.hide() },
                            onPlayFromSearch = { vids, idx -> keyboard?.hide(); onPlayMedia(vids, idx); onDismiss() }
                        )
                    } else {
                        // Fallback to instant filtering of current folder while initial catalog crawl runs
                        val q = searchQuery.trim().lowercase()
                        val filteredFolders = listing?.folders.orEmpty().filter { it.name.lowercase().contains(q) }
                        val filteredVideos = listing?.videos.orEmpty().filter { it.name.lowercase().contains(q) }
                        val (sFolders, sVideos) = sortListing(NetworkDirectoryListing(currentPath, filteredFolders, filteredVideos), sortMode)
                        NetworkDirectoryGridOrList(
                            folders = sFolders,
                            videos = sVideos,
                            layoutMode = layoutMode,
                            gridColumns = gridColumns,
                            showExt = showExt,
                            gridState = searchGridState,
                            listState = searchListState,
                            onOpenFolder = { path -> currentPath = path; searchQuery = ""; searchOpen = false; keyboard?.hide() },
                            onPlayVideo = { vids, idx -> keyboard?.hide(); onPlayMedia(vids, idx); onDismiss() }
                        )
                    }
                }
                loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ReelColors.Accent, strokeWidth = 2.5.dp)
                }
                errorMsg != null -> Column(modifier = Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text(errorMsg.orEmpty(), color = ReelColors.Danger, fontSize = 13.5.sp)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { reloadEpoch++ }, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.SurfaceElevated)) {
                        Text("Retry", color = ReelColors.Accent)
                    }
                }
                else -> {
                    val (sortedFolders, sortedVideos) = remember(listing, sortMode) {
                        listing?.let { sortListing(it, sortMode) } ?: (emptyList<NetworkFolderEntry>() to emptyList())
                    }
                    NetworkDirectoryGridOrList(
                        folders = sortedFolders,
                        videos = sortedVideos,
                        layoutMode = layoutMode,
                        gridColumns = gridColumns,
                        showExt = showExt,
                        gridState = dirGridState,
                        listState = dirListState,
                        onOpenFolder = { currentPath = it },
                        onPlayVideo = { vids, idx -> onPlayMedia(vids, idx); onDismiss() }
                    )
                }
            }
        }
    }
}
