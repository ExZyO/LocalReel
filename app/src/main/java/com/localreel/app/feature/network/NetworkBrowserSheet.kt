package com.localreel.app.feature.network

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.ui.FlatToggleChip
import com.localreel.app.core.ui.ReelColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetworkBrowserSheet(
    store: NetworkServerStore,
    onPlayMedia: (videos: List<VideoItem>, startIndex: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val servers by store.servers.collectAsStateWithLifecycle()
    var activeServer by remember { mutableStateOf<NetworkServer?>(null) }
    var currentPath by remember { mutableStateOf("") }
    var addingServer by remember { mutableStateOf(false) }
    var listing by remember { mutableStateOf<NetworkDirectoryListing?>(null) }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var reloadEpoch by remember { mutableIntStateOf(0) }

    LaunchedEffect(activeServer, currentPath, reloadEpoch) {
        val srv = activeServer ?: return@LaunchedEffect
        loading = true; errorMsg = null
        NetworkMediaClient.listDirectory(srv, currentPath)
            .onSuccess { listing = it }
            .onFailure { errorMsg = it.message ?: "Connection failed" }
        loading = false
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = ReelColors.Surface) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(min = 340.dp, max = 640.dp).padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (activeServer != null || addingServer) {
                    IconButton(onClick = {
                        when {
                            addingServer -> addingServer = false
                            currentPath.isNotEmpty() -> currentPath = currentPath.substringBeforeLast('/', "")
                            else -> { activeServer = null; listing = null; errorMsg = null }
                        }
                    }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = ReelColors.TextPrimary) }
                }
                Column(modifier = Modifier.weight(1f)) {
                    val title = when {
                        addingServer -> "Add Network Server"
                        activeServer != null -> activeServer?.name.orEmpty()
                        else -> "Network Shares (SMB / WebDAV)"
                    }
                    Text(title, color = ReelColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (activeServer != null && !addingServer) {
                        Text(if (currentPath.isEmpty()) "/" else "/$currentPath", color = ReelColors.TextSecondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (activeServer == null && !addingServer) {
                    IconButton(onClick = { addingServer = true }) { Icon(Icons.Rounded.Add, "Add Server", tint = ReelColors.Accent) }
                } else if (activeServer != null && !addingServer) {
                    IconButton(onClick = { if (!loading) reloadEpoch++ }) { Icon(Icons.Rounded.Refresh, "Refresh", tint = ReelColors.Accent) }
                }
            }

            when {
                addingServer -> AddNetworkServerForm(
                    onSave = { srv -> store.save(srv); addingServer = false },
                    onCancel = { addingServer = false }
                )
                activeServer == null -> ServerListContent(
                    servers = servers,
                    onSelect = { srv -> activeServer = srv; currentPath = ""; listing = null },
                    onDelete = { store.delete(it.id) },
                    onAddClick = { addingServer = true },
                    modifier = Modifier.weight(1f)
                )
                loading -> Box(modifier = Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ReelColors.Accent, strokeWidth = 2.5.dp)
                }
                errorMsg != null -> Column(modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(errorMsg.orEmpty(), color = ReelColors.Danger, fontSize = 13.sp)
                    Button(onClick = { reloadEpoch++ }, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.SurfaceElevated)) {
                        Text("Retry", color = ReelColors.Accent)
                    }
                }
                else -> RemoteDirectoryContent(
                    listing = listing,
                    onOpenFolder = { currentPath = it.relativePath },
                    onPlayVideo = { vids, idx -> onPlayMedia(vids, idx); onDismiss() },
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun ServerListContent(
    servers: List<NetworkServer>,
    onSelect: (NetworkServer) -> Unit,
    onDelete: (NetworkServer) -> Unit,
    onAddClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (servers.isEmpty()) {
        Column(modifier = modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.Dns, null, tint = ReelColors.Accent, modifier = Modifier.size(44.dp))
            Text("No SMB or WebDAV servers saved", color = ReelColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("Stream directly from a NAS, Windows share, or WebDAV server.", color = ReelColors.TextSecondary, fontSize = 12.sp)
            Button(onClick = onAddClick, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.Accent)) {
                Text("Add Server", color = ReelColors.Background, fontWeight = FontWeight.SemiBold)
            }
        }
        return
    }
    LazyColumn(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(servers, key = { it.id }) { srv ->
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ReelColors.SurfaceElevated)
                    )
                    .clickable { onSelect(srv) }.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Dns, null, tint = ReelColors.Accent, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(srv.name, color = ReelColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val subtitle = if (srv.protocol == NetworkProtocol.SMB) "SMB • ${srv.host}/${srv.share}" else "WebDAV • ${srv.host}"
                    Text(subtitle, color = ReelColors.TextSecondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { onDelete(srv) }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.DeleteOutline, "Remove", tint = ReelColors.Danger, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun RemoteDirectoryContent(
    listing: NetworkDirectoryListing?,
    onOpenFolder: (NetworkFolderEntry) -> Unit,
    onPlayVideo: (List<VideoItem>, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val data = listing ?: return
    if (data.folders.isEmpty() && data.videos.isEmpty()) {
        Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("No media files in this folder.", color = ReelColors.TextSecondary, fontSize = 13.sp)
        }
        return
    }
    LazyColumn(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(data.folders, key = { "dir_${it.relativePath}" }) { dir ->
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(ReelColors.SurfaceElevated)
                    .clickable { onOpenFolder(dir) }.padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Folder, null, tint = ReelColors.Accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(dir.name, color = ReelColors.TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        itemsIndexed(data.videos, key = { _, v -> v.path }) { idx, v ->
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(ReelColors.SurfaceElevated)
                    .clickable { onPlayVideo(data.videos, idx) }.padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Movie, null, tint = ReelColors.AccentGreen, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(v.displayName, color = ReelColors.TextPrimary, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(v.sizeLabel, color = ReelColors.TextSecondary, fontSize = 11.5.sp)
                }
            }
        }
    }
}

@Composable
private fun AddNetworkServerForm(onSave: (NetworkServer) -> Unit, onCancel: () -> Unit) {
    var proto by remember { mutableStateOf(NetworkProtocol.SMB) }
    var name by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var share by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FlatToggleChip(NetworkProtocol.SMB.label, proto == NetworkProtocol.SMB) { proto = NetworkProtocol.SMB }
            FlatToggleChip(NetworkProtocol.WEBDAV.label, proto == NetworkProtocol.WEBDAV) { proto = NetworkProtocol.WEBDAV }
        }
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Display Name (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            value = host, onValueChange = { host = it },
            label = { Text(if (proto == NetworkProtocol.SMB) "Host / IP (e.g. 192.168.1.50)" else "WebDAV URL (https://...)") },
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
