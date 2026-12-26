package com.localreel.app.feature.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.model.BookmarkItem
import com.localreel.app.core.model.LibraryCategory
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.data.db.PlaybackRuleEntity
import kotlinx.collections.immutable.ImmutableList
import kotlin.math.abs

@Composable
fun LibraryHomeView(
    totalCount: Int,
    folderCount: Int,
    playlistCount: Int,
    topRatedCount: Int,
    lowRatedCount: Int,
    recentCount: Int,
    longCount: Int,
    vaultCount: Int,
    trashCount: Int,
    bookmarks: ImmutableList<BookmarkItem>,
    activeRuleKeys: Set<String>,
    canSwipeEnterPlayer: Boolean,
    onSwipeEnterPlayerProgress: (Float) -> Unit,
    onSwipeEnterPlayerEnd: (Boolean) -> Unit,
    onSwipeRightToFolders: () -> Unit,
    onOpenYouTubeStream: () -> Unit,
    onOpenNetworkShares: () -> Unit = {},
    onSelectCategory: (LibraryCategory) -> Unit,
    onCategoryRule: (LibraryCategory) -> Unit,
    onOpenBookmark: (BookmarkItem) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val latestCanEnter by rememberUpdatedState(canSwipeEnterPlayer)
    val latestEnterProg by rememberUpdatedState(onSwipeEnterPlayerProgress)
    val latestEnterEnd by rememberUpdatedState(onSwipeEnterPlayerEnd)
    val latestRightFolders by rememberUpdatedState(onSwipeRightToFolders)

    val entries = remember(folderCount, playlistCount, totalCount, topRatedCount, lowRatedCount, recentCount, bookmarks.size, longCount, vaultCount, trashCount) {
        listOf(
            Triple(LibraryCategory.FOLDERS, Icons.Rounded.Folder, Color(0xFF4F8CFF) to "$folderCount root(s)"),
            Triple(LibraryCategory.PLAYLISTS, Icons.Rounded.PlaylistPlay, Color(0xFF38BDF8) to "$playlistCount playlist(s)"),
            Triple(LibraryCategory.ALL_VIDEOS, Icons.Rounded.Movie, Color(0xFF60A5FA) to "$totalCount files"),
            Triple(LibraryCategory.TOP_RATED, Icons.Rounded.ThumbUp, Color(0xFFFBBF24) to "$topRatedCount rated"),
            Triple(LibraryCategory.LOW_RATED, Icons.Rounded.ThumbDown, Color(0xFF94A3B8) to "$lowRatedCount rated"),
            Triple(LibraryCategory.RECENTLY_PLAYED, Icons.Rounded.History, Color(0xFF34D399) to "$recentCount played"),
            Triple(LibraryCategory.RECENTLY_ADDED, Icons.Rounded.LibraryAdd, Color(0xFF818CF8) to "Newest"),
            Triple(LibraryCategory.MOST_PLAYED, Icons.Rounded.LocalFireDepartment, Color(0xFFF472B6) to "Top watched"),
            Triple(LibraryCategory.BOOKMARKS, Icons.Rounded.Bookmark, Color(0xFFFBBF24) to "${bookmarks.size} saved"),
            Triple(LibraryCategory.LONG_VIDEOS, Icons.Rounded.Timer, Color(0xFFA78BFA) to "$longCount clips"),
            Triple(LibraryCategory.PRIVATE_VAULT, Icons.Rounded.Lock, Color(0xFF2DD4BF) to "$vaultCount locked"),
            Triple(LibraryCategory.TRASH_BIN, Icons.Rounded.DeleteOutline, Color(0xFFFF6B6B) to "$trashCount in trash")
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                // Exact Poweramp Library gesture: Swipe LEFT from anywhere on Library Home -> 1:1 enter Player!
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val sx = down.position.x; val sy = down.position.y
                    var mode = 0; var prog = 0f; var lastVel = 0f; var completed = false
                    try {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            if (ev.changes.none { it.pressed }) {
                                if (mode == 2 || mode == 3) ev.changes.forEach { it.consume() }
                                completed = true
                                break
                            }
                            val ch = ev.changes.first()
                            if (mode == 0 && ch.isConsumed) continue
                            val dx = ch.position.x - sx; val dy = ch.position.y - sy
                            if (mode == 0) {
                                if (abs(dy) > slop && abs(dy) >= abs(dx) * 0.95f) mode = 1
                                else if (dx < -slop && abs(dx) > abs(dy) * 1.2f && latestCanEnter) mode = 2
                                else if (dx > slop && abs(dx) > abs(dy) * 1.2f) mode = 3
                            }
                            if (mode == 2) {
                                ch.consume(); lastVel = -ch.positionChange().x
                                prog = (-dx / (size.width * 0.42f).coerceAtLeast(160f)).coerceIn(0f, 1f)
                                latestEnterProg(prog)
                            } else if (mode == 3) {
                                ch.consume(); lastVel = ch.positionChange().x
                                prog = (dx / (size.width * 0.42f).coerceAtLeast(160f)).coerceIn(0f, 1f)
                            }
                        }
                    } finally {
                        if (mode == 2) latestEnterEnd(completed && (prog > 0.24f || lastVel > 15f))
                        if (mode == 3 && completed && (prog > 0.25f || lastVel > 15f)) latestRightFolders()
                    }
                }
            },
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 156.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "yt_stream_entry", contentType = "shortcut") {
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ReelColors.Surface)
                    .clickable(onClick = onOpenYouTubeStream).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(36.dp).background(Color(0x33FF4B5C), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.PlayCircleOutline, null, tint = Color(0xFFFF5C6C), modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Stream YouTube Playlist", color = ReelColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text("Play playlists or videos live without downloading", color = ReelColors.TextSecondary, fontSize = 11.5.sp)
                }
            }
        }

        item(key = "net_shares_entry", contentType = "shortcut") {
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ReelColors.Surface)
                    .clickable(onClick = onOpenNetworkShares).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(36.dp).background(Color(0x334F8CFF), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Folder, null, tint = Color(0xFF4F8CFF), modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Network Shares (SMB / WebDAV)", color = ReelColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text("Stream from a NAS, PC share, or WebDAV server", color = ReelColors.TextSecondary, fontSize = 11.5.sp)
                }
            }
        }

        items(entries, key = { it.first.name }, contentType = { "category" }) { (cat, icon, style) ->
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(ReelColors.Surface)
                    .clickable { onSelectCategory(cat) }.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(36.dp).background(style.first.copy(alpha = 0.2f), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = style.first, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(14.dp))
                Text(cat.label, color = ReelColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(style.second, color = ReelColors.TextSecondary, fontSize = 12.sp)
                if (cat != LibraryCategory.FOLDERS && cat != LibraryCategory.PLAYLISTS && cat != LibraryCategory.PRIVATE_VAULT && cat != LibraryCategory.TRASH_BIN) {
                    val hasRule = PlaybackRuleEntity.categoryKey(cat.name) in activeRuleKeys
                    IconButton(onClick = { onCategoryRule(cat) }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Tune, "Playback rules", tint = if (hasRule) ReelColors.Accent else ReelColors.TextSecondary, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        if (bookmarks.isNotEmpty()) {
            item(key = "bm_header", contentType = "header") {
                Spacer(Modifier.height(8.dp))
                Text("Saved Bookmarks", color = ReelColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            items(bookmarks.take(8), key = { "bm_${it.id}" }, contentType = { "bookmark" }) { bm ->
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ReelColors.SurfaceElevated)
                        .clickable { onOpenBookmark(bm) }.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Bookmark, null, tint = ReelColors.AccentAmber, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(bm.videoName, color = ReelColors.TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (bm.note.isNotBlank()) "${bm.positionLabel} • ${bm.note}" else "Jump to ${bm.positionLabel}", color = ReelColors.TextSecondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { onDeleteBookmark(bm.id) }) { Icon(Icons.Rounded.DeleteOutline, "Remove", tint = ReelColors.TextSecondary, modifier = Modifier.size(18.dp)) }
                }
            }
        }
    }
}
