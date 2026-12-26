package com.localreel.app.feature.player

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.ui.FlatToggleChip
import com.localreel.app.core.ui.ReelColors

/**
 * Full-screen interactive Player Layout & Style Editor overlaying the paused video frame
 * (adapted from REX-Player's LayoutEditorHost architecture).
 *
 * Tap any button in Top Bar, Quick Strip, Bottom Left, or Bottom Right to reorder it,
 * move it to another bar, or hide it. Tap hidden buttons to add them back.
 */
@Composable
fun PlayerLayoutEditor(
    layoutConfig: PlayerLayoutConfig,
    controlStyle: PlayerControlStyle,
    initialLandscape: Boolean,
    onLayoutChange: (PlayerLayoutConfig) -> Unit,
    onStyleChange: (PlayerControlStyle) -> Unit,
    onResetAll: () -> Unit,
    onNotify: (String) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var editingLandscape by remember { mutableStateOf(initialLandscape) }
    var selectedAction by remember { mutableStateOf<PlayerActionId?>(null) }
    var addTargetZone by remember { mutableStateOf(PlayerZone.TOP_RIGHT) }
    var showStyleCard by remember { mutableStateOf(false) }

    val activeLayout = layoutConfig.forOrientation(editingLandscape)
    val selectedZone = selectedAction?.let { activeLayout.zoneOf(it) }
    val unused = remember(activeLayout) { PlayerLayoutOps.unusedActions(activeLayout) }

    fun applyOrientation(next: OrientationLayout) {
        onLayoutChange(layoutConfig.updateOrientation(editingLandscape, next))
    }

    BackHandler {
        when {
            showStyleCard -> showStyleCard = false
            selectedAction != null -> selectedAction = null
            else -> onDone()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xA806080E))
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .windowInsetsPadding(WindowInsets.displayCutout)
    ) {
        // LIVE TOP REPLICA (Top Bar + Quick Strip)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Color(0x99000000))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = Color(0x88FFFFFF), modifier = Modifier.padding(6.dp).size(20.dp))
                Text("Top Bar", color = Color(0xAAFFFFFF), fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    activeLayout.buttonsIn(PlayerZone.TOP_RIGHT).forEach { id ->
                        EditableButtonToken(id, compact = true, selected = selectedAction == id, style = controlStyle) {
                            selectedAction = if (selectedAction == id) null else id
                            showStyleCard = false
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(8.dp))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val quick = activeLayout.buttonsIn(PlayerZone.QUICK_ROW)
                if (quick.isEmpty()) {
                    Text("Quick Strip (empty — add buttons below)", color = Color(0x88FFFFFF), fontSize = 11.sp, modifier = Modifier.padding(6.dp))
                } else {
                    quick.forEach { id ->
                        EditableButtonToken(id, compact = false, selected = selectedAction == id, style = controlStyle) {
                            selectedAction = if (selectedAction == id) null else id
                            showStyleCard = false
                        }
                    }
                }
            }
        }

        // CENTER WORKSPACE: Toolbar + Selected-Button Mover OR Style Card OR Hidden Buttons Tray
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.Center)
                .padding(horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Mode & Actions bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xE8141822))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    FlatToggleChip("Portrait", !editingLandscape) { editingLandscape = false; selectedAction = null }
                    FlatToggleChip("Landscape", editingLandscape) { editingLandscape = true; selectedAction = null }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { showStyleCard = !showStyleCard; if (showStyleCard) selectedAction = null }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Palette, "Style", tint = if (showStyleCard) ReelColors.Accent else Color.White, modifier = Modifier.size(19.dp))
                    }
                    IconButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("LocalReel Layout", PlayerLayoutOps.encodeLayoutJson(layoutConfig)))
                        onNotify("Copied player layout to clipboard")
                    }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.ContentCopy, "Copy layout", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val raw = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                        val parsed = PlayerLayoutOps.decodeLayoutJson(raw)
                        if (parsed != null) { onLayoutChange(parsed); onNotify("Applied layout from clipboard") }
                        else onNotify("Clipboard does not contain a valid layout")
                    }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.ContentPaste, "Paste layout", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { onResetAll(); selectedAction = null; onNotify("Reset layout & style") }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.RestartAlt, "Reset", tint = ReelColors.AccentAmber, modifier = Modifier.size(19.dp))
                    }
                    IconButton(onClick = onDone, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Check, "Done", tint = ReelColors.AccentGreen, modifier = Modifier.size(21.dp))
                    }
                }
            }

            when {
                showStyleCard -> PlayerLayoutStyleCard(
                    style = controlStyle,
                    onStyleChange = onStyleChange,
                    onResetStyle = { onStyleChange(PlayerControlStyle()) },
                    onClose = { showStyleCard = false }
                )

                selectedAction != null && selectedZone != null -> {
                    val act = selectedAction ?: return@Column
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xEB141822))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Icon(actionPreviewIcon(act), null, tint = ReelColors.Accent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("${act.label} (${selectedZone.label})", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            IconButton(onClick = { applyOrientation(PlayerLayoutOps.hideAction(activeLayout, act)); selectedAction = null }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Rounded.DeleteOutline, "Hide button", tint = ReelColors.Danger, modifier = Modifier.size(19.dp))
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MoveChip(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Move Left", Modifier.weight(1f)) {
                                applyOrientation(PlayerLayoutOps.moveWithinZone(activeLayout, selectedZone, act, -1))
                            }
                            MoveChip(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Move Right", Modifier.weight(1f)) {
                                applyOrientation(PlayerLayoutOps.moveWithinZone(activeLayout, selectedZone, act, 1))
                            }
                        }
                        Text("Move to bar:", color = ReelColors.TextSecondary, fontSize = 11.5.sp)
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PlayerZone.entries.forEach { z ->
                                FlatToggleChip(z.label, z == selectedZone) {
                                    if (z != selectedZone) applyOrientation(PlayerLayoutOps.moveToZone(activeLayout, act, z))
                                }
                            }
                        }
                    }
                }

                else -> Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xE0141822))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = if (unused.isEmpty()) "Tap any button above or below to move or hide it" else "Hidden Buttons (${unused.size}) — tap to add",
                            color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = if (editingLandscape) "Copy → Portrait" else "Copy → Landscape",
                            color = ReelColors.Accent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(RoundedCornerShape(4.dp)).clickable {
                                val nextCfg = if (editingLandscape) layoutConfig.copy(portrait = activeLayout) else layoutConfig.copy(landscape = activeLayout)
                                onLayoutChange(nextCfg)
                                onNotify(if (editingLandscape) "Copied landscape layout to portrait" else "Copied portrait layout to landscape")
                            }.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (unused.isNotEmpty()) {
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PlayerZone.entries.forEach { z ->
                                FlatToggleChip("Add → ${z.label}", addTargetZone == z) { addTargetZone = z }
                            }
                        }
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 104.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth().heightIn(max = 156.dp)
                        ) {
                            items(unused, key = { it.name }) { act ->
                                Row(
                                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(ReelColors.SurfaceElevated)
                                        .clickable { applyOrientation(PlayerLayoutOps.addAction(activeLayout, act, addTargetZone)) }
                                        .padding(horizontal = 8.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(Icons.Rounded.Add, null, tint = ReelColors.Accent, modifier = Modifier.size(14.dp))
                                    Icon(actionPreviewIcon(act), null, tint = Color.White, modifier = Modifier.size(15.dp))
                                    Text(act.shortLabel, color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }

        // LIVE BOTTOM REPLICA (Bottom Left + Transport + Bottom Right)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Color(0xAA000000))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF))) {
                Box(modifier = Modifier.fillMaxWidth(0.38f).height(3.dp).background(ReelColors.Accent))
            }
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val left = activeLayout.buttonsIn(PlayerZone.BOTTOM_LEFT)
                    if (left.isEmpty()) Text("Bottom L", color = Color(0x66FFFFFF), fontSize = 10.sp)
                    else left.forEach { id ->
                        EditableButtonToken(id, compact = true, selected = selectedAction == id, style = controlStyle) {
                            selectedAction = if (selectedAction == id) null else id; showStyleCard = false
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, null, tint = Color(0x99FFFFFF), modifier = Modifier.size(22.dp))
                    Icon(Icons.Rounded.PlayArrow, null, tint = Color(0xCCFFFFFF), modifier = Modifier.size(28.dp))
                    Icon(Icons.Rounded.SkipNext, null, tint = Color(0x99FFFFFF), modifier = Modifier.size(22.dp))
                }
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val right = activeLayout.buttonsIn(PlayerZone.BOTTOM_RIGHT)
                    if (right.isEmpty()) Text("Bottom R", color = Color(0x66FFFFFF), fontSize = 10.sp)
                    else right.forEach { id ->
                        EditableButtonToken(id, compact = true, selected = selectedAction == id, style = controlStyle) {
                            selectedAction = if (selectedAction == id) null else id; showStyleCard = false
                        }
                    }
                }
            }
        }
    }
}
