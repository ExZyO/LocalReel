package com.localreel.app.feature.network

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.foundation.lazy.itemsIndexed as listItemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.model.LayoutMode
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.ui.FlatToggleChip
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.util.Formatters
import com.localreel.app.feature.media.StorageAnalyzer
import com.localreel.app.feature.search.DecodedCatalogEntry
import com.localreel.app.feature.search.MmapCatalogStore
import java.util.Locale

private val CardShape = RoundedCornerShape(8.dp)
private val RowShape = RoundedCornerShape(6.dp)
private val BadgeShape = RoundedCornerShape(8.dp)

internal fun sortListing(listing: NetworkDirectoryListing, sort: NetworkSortMode): Pair<List<NetworkFolderEntry>, List<VideoItem>> {
    val folders = when (sort) {
        NetworkSortMode.NAME_ASC -> listing.folders.sortedBy { it.name.lowercase(Locale.ROOT) }
        NetworkSortMode.NAME_DESC -> listing.folders.sortedByDescending { it.name.lowercase(Locale.ROOT) }
        NetworkSortMode.DATE_NEW -> listing.folders.sortedByDescending { it.lastModified }
        NetworkSortMode.DATE_OLD -> listing.folders.sortedBy { it.lastModified }
        NetworkSortMode.SIZE_LARGE, NetworkSortMode.SIZE_SMALL -> listing.folders.sortedBy { it.name.lowercase(Locale.ROOT) }
    }
    val videos = when (sort) {
        NetworkSortMode.NAME_ASC -> listing.videos.sortedBy { it.displayName.lowercase(Locale.ROOT) }
        NetworkSortMode.NAME_DESC -> listing.videos.sortedByDescending { it.displayName.lowercase(Locale.ROOT) }
        NetworkSortMode.DATE_NEW -> listing.videos.sortedByDescending { it.lastModified }
        NetworkSortMode.DATE_OLD -> listing.videos.sortedBy { it.lastModified }
        NetworkSortMode.SIZE_LARGE -> listing.videos.sortedByDescending { it.sizeBytes }
        NetworkSortMode.SIZE_SMALL -> listing.videos.sortedBy { it.sizeBytes }
    }
    return folders to videos
}

@Composable
internal fun NetworkServerList(
    servers: List<NetworkServer>,
    onSelect: (NetworkServer) -> Unit,
    onDelete: (NetworkServer) -> Unit,
    onAddClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (servers.isEmpty()) {
        Column(modifier = modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(Icons.Rounded.Dns, null, tint = ReelColors.Accent, modifier = Modifier.size(52.dp))
            Spacer(Modifier.height(12.dp))
            Text("No SMB or WebDAV servers saved", color = ReelColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text("Add TorBox WebDAV, a NAS, or a Windows share to browse with full folder view, sorting & instant search.", color = ReelColors.TextSecondary, fontSize = 12.5.sp)
            Spacer(Modifier.height(16.dp))
            Button(onClick = onAddClick, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.Accent)) {
                Text("Add Server", color = ReelColors.Background, fontWeight = FontWeight.SemiBold)
            }
        }
        return
    }
    LazyColumn(modifier = modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listItems(servers, key = { it.id }) { srv ->
            Row(
                modifier = Modifier.fillMaxWidth().clip(CardShape).background(ReelColors.Surface)
                    .clickable { onSelect(srv) }.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(ReelColors.PlaceholderBg), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Dns, null, tint = ReelColors.Accent, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(srv.name, color = ReelColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val subtitle = if (srv.protocol == NetworkProtocol.SMB) "SMB • ${srv.host}/${srv.share}" else "WebDAV • ${srv.host}"
                    Text(subtitle, color = ReelColors.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { onDelete(srv) }) {
                    Icon(Icons.Rounded.DeleteOutline, "Remove", tint = ReelColors.Danger, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
internal fun NetworkDirectoryGridOrList(
    folders: List<NetworkFolderEntry>,
    videos: List<VideoItem>,
    layoutMode: LayoutMode,
    gridColumns: Int,
    showExt: Boolean,
    gridState: LazyGridState,
    listState: LazyListState,
    onOpenFolder: (String) -> Unit,
    onPlayVideo: (List<VideoItem>, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (folders.isEmpty() && videos.isEmpty()) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No media files in this folder.", color = ReelColors.TextSecondary, fontSize = 13.5.sp)
        }
        return
    }
    if (layoutMode == LayoutMode.GRID) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(gridColumns.coerceIn(2, 4)),
            state = gridState,
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = modifier.fillMaxSize()
        ) {
            gridItems(folders, key = { "dir:${it.relativePath}" }, contentType = { "dir" }) { dir ->
                NetworkFolderGridCard(dir.name, dir.lastModified, onClick = { onOpenFolder(dir.relativePath) })
            }
            gridItemsIndexed(videos, key = { _, v -> v.path }, contentType = { _, _ -> "vid" }) { idx, v ->
                NetworkVideoGridCard(v, showExt, onClick = { onPlayVideo(videos, idx) })
            }
        }
    } else {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = modifier.fillMaxSize()
        ) {
            listItems(folders, key = { "dir:${it.relativePath}" }, contentType = { "dir" }) { dir ->
                NetworkFolderListRow(dir.name, dir.lastModified, subtitleOverride = null, onClick = { onOpenFolder(dir.relativePath) })
            }
            listItemsIndexed(videos, key = { _, v -> v.path }, contentType = { _, _ -> "vid" }) { idx, v ->
                NetworkVideoListRow(v, showExt, onClick = { onPlayVideo(videos, idx) })
            }
        }
    }
}

@Composable
internal fun NetworkInstantSearchResults(
    server: NetworkServer,
    store: MmapCatalogStore,
    hitIndices: IntArray,
    layoutMode: LayoutMode,
    gridColumns: Int,
    showExt: Boolean,
    gridState: LazyGridState,
    listState: LazyListState,
    onOpenFolder: (String) -> Unit,
    onPlayFromSearch: (List<VideoItem>, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (hitIndices.isEmpty()) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No matching files or folders.", color = ReelColors.TextSecondary, fontSize = 13.5.sp)
        }
        return
    }
    fun launchEntry(entry: DecodedCatalogEntry) {
        if (entry.isDir) {
            onOpenFolder(entry.relativePath)
        } else {
            // Materialize nearby matching videos lazily only when user taps Play.
            val cap = minOf(hitIndices.size, 250)
            val playlist = ArrayList<VideoItem>(cap)
            var startIdx = 0
            for (i in 0 until cap) {
                val decoded = store.decodeEntry(hitIndices[i]) ?: continue
                if (decoded.isDir) continue
                val item = NetworkMediaClient.buildRemoteVideoItem(server, decoded.relativePath, decoded.name, decoded.sizeBytes, decoded.lastModified, playlist.size)
                if (decoded.index == entry.index) startIdx = playlist.size
                playlist.add(item)
            }
            if (playlist.isEmpty()) {
                playlist.add(NetworkMediaClient.buildRemoteVideoItem(server, entry.relativePath, entry.name, entry.sizeBytes, entry.lastModified, 0))
            }
            onPlayFromSearch(playlist, startIdx)
        }
    }

    if (layoutMode == LayoutMode.GRID) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(gridColumns.coerceIn(2, 4)),
            state = gridState,
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = modifier.fillMaxSize()
        ) {
            items(count = hitIndices.size, key = { i -> "hit:${hitIndices[i]}" }) { i ->
                val entry = remember(store, hitIndices[i]) { store.decodeEntry(hitIndices[i]) } ?: return@items
                if (entry.isDir) {
                    NetworkFolderGridCard(entry.name, entry.lastModified, subtitleOverride = entry.relativePath.substringBeforeLast('/', "/"), onClick = { launchEntry(entry) })
                } else {
                    val vid = remember(entry) { NetworkMediaClient.buildRemoteVideoItem(server, entry.relativePath, entry.name, entry.sizeBytes, entry.lastModified, i) }
                    NetworkVideoGridCard(vid, showExt, onClick = { launchEntry(entry) })
                }
            }
        }
    } else {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = modifier.fillMaxSize()
        ) {
            items(count = hitIndices.size, key = { i -> "hit:${hitIndices[i]}" }) { i ->
                val entry = remember(store, hitIndices[i]) { store.decodeEntry(hitIndices[i]) } ?: return@items
                if (entry.isDir) {
                    NetworkFolderListRow(entry.name, entry.lastModified, subtitleOverride = entry.relativePath.substringBeforeLast('/', "/"), onClick = { launchEntry(entry) })
                } else {
                    val vid = remember(entry) { NetworkMediaClient.buildRemoteVideoItem(server, entry.relativePath, entry.name, entry.sizeBytes, entry.lastModified, i) }
                    NetworkVideoListRow(vid, showExt, onClick = { launchEntry(entry) })
                }
            }
        }
    }
}

@Composable
private fun NetworkFolderGridCard(name: String, lastModified: Long, subtitleOverride: String? = null, onClick: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().clip(CardShape).clickable(onClick = onClick).padding(bottom = 4.dp)) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(CardShape).background(ReelColors.PlaceholderBg), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Folder, null, tint = ReelColors.Accent, modifier = Modifier.size(48.dp))
            Box(modifier = Modifier.align(Alignment.TopStart).padding(8.dp).background(Color(0xB30A0C12), BadgeShape).padding(horizontal = 7.dp, vertical = 3.dp)) {
                Text("FOLDER", color = ReelColors.Accent, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(name, color = ReelColors.TextPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
        val sub = subtitleOverride ?: if (lastModified > 0L) Formatters.formatDate(lastModified) else "Remote folder"
        Text(sub, color = ReelColors.TextSecondary, fontSize = 11.5.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
    }
}

@Composable
private fun NetworkFolderListRow(name: String, lastModified: Long, subtitleOverride: String?, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RowShape).background(ReelColors.Surface)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(ReelColors.PlaceholderBg), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Folder, null, tint = ReelColors.Accent, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(name, color = ReelColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            val sub = subtitleOverride ?: if (lastModified > 0L) Formatters.formatDate(lastModified) else "Remote folder"
            Text(sub, color = ReelColors.TextSecondary, fontSize = 12.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun NetworkVideoGridCard(item: VideoItem, showExt: Boolean, onClick: () -> Unit) {
    val isAudio = Formatters.isAudioOnly(item.name)
    Column(modifier = Modifier.fillMaxWidth().clip(CardShape).clickable(onClick = onClick).padding(bottom = 4.dp)) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(CardShape).background(ReelColors.PlaceholderBg), contentAlignment = Alignment.Center) {
            Icon(if (isAudio) Icons.Rounded.MusicNote else Icons.Rounded.Movie, null, tint = if (isAudio) ReelColors.AccentAmber else ReelColors.AccentGreen, modifier = Modifier.size(44.dp))
            if (item.sizeBytes > 0L) {
                Text(StorageAnalyzer.formatBytes(item.sizeBytes), color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).background(Color(0xBF0A0C12), BadgeShape).padding(horizontal = 6.dp, vertical = 2.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(if (showExt) item.name else item.displayName, color = ReelColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
        Text("${item.parentName} • ${item.modifiedLabel}", color = ReelColors.TextSecondary, fontSize = 11.5.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
    }
}

@Composable
private fun NetworkVideoListRow(item: VideoItem, showExt: Boolean, onClick: () -> Unit) {
    val isAudio = Formatters.isAudioOnly(item.name)
    Row(
        modifier = Modifier.fillMaxWidth().clip(RowShape).background(ReelColors.Surface)
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.width(64.dp).height(48.dp).clip(RoundedCornerShape(10.dp)).background(ReelColors.PlaceholderBg), contentAlignment = Alignment.Center) {
            Icon(if (isAudio) Icons.Rounded.MusicNote else Icons.Rounded.Movie, null, tint = if (isAudio) ReelColors.AccentAmber else ReelColors.AccentGreen, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(if (showExt) item.name else item.displayName, color = ReelColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${item.parentName} • ${item.modifiedLabel} • ${item.sizeLabel}", color = ReelColors.TextSecondary, fontSize = 11.5.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun AddNetworkServerForm(onSave: (NetworkServer) -> Unit, onCancel: () -> Unit) {
    var proto by remember { mutableStateOf(NetworkProtocol.WEBDAV) }
    var name by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var share by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FlatToggleChip(NetworkProtocol.WEBDAV.label, proto == NetworkProtocol.WEBDAV) { proto = NetworkProtocol.WEBDAV }
            FlatToggleChip(NetworkProtocol.SMB.label, proto == NetworkProtocol.SMB) { proto = NetworkProtocol.SMB }
        }
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Display Name (e.g. TorBox)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            value = host, onValueChange = { host = it },
            label = { Text(if (proto == NetworkProtocol.SMB) "Host / IP (e.g. 192.168.1.50)" else "WebDAV URL (https://webdav.torbox.app)") },
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        if (proto == NetworkProtocol.SMB) {
            OutlinedTextField(value = share, onValueChange = { share = it }, label = { Text("Share Name (e.g. Media)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Password") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = onCancel, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.SurfaceElevated), modifier = Modifier.weight(1f)) { Text("Cancel", color = ReelColors.TextPrimary) }
            val valid = host.isNotBlank() && (proto == NetworkProtocol.WEBDAV || share.isNotBlank())
            Button(
                onClick = { onSave(NetworkServer(name = name, protocol = proto, host = host, share = share, username = username, password = password)) },
                enabled = valid, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.Accent), modifier = Modifier.weight(1f)
            ) { Text("Save Server", color = ReelColors.Background, fontWeight = FontWeight.SemiBold) }
        }
    }
}
