package com.localreel.app.feature.dsp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.ui.ReelSheet
import java.util.Locale

private enum class SourceFilter(val label: String) {
    USER("User"), BUILTIN("Built-in"), AUTOEQ("AutoEq")
}

private enum class TypeFilter(val label: String) {
    GRAPHIC("Graphic"), PARAM("Parametric")
}

private val SheetBg = Color(0xFF161A26)
private val SearchBarBg = Color(0xFF242938)
private val PillActiveBg = Color(0xFF3E4B68)
private val PillBorder = Color(0xFF7B8AA8)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PresetPickerSheet(
    activeName: String,
    userPresets: List<EqPreset>,
    onSelect: (EqPreset) -> Unit,
    onDeleteUser: (String) -> Unit,
    onImportJsonClick: () -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var sourceFilter by remember { mutableStateOf<SourceFilter?>(null) }
    var typeFilter by remember { mutableStateOf<TypeFilter?>(null) }
    var pendingDeleteName by remember { mutableStateOf<String?>(null) }

    val autoEqNames = remember { AutoEqDatabase.PROFILES.map { it.name }.toSet() }
    val allPresets = remember(userPresets) {
        userPresets + EqPresets.BUILT_IN + AutoEqDatabase.PROFILES
    }

    val filtered = remember(allPresets, query, sourceFilter, typeFilter) {
        val q = query.trim().lowercase(Locale.ROOT)
        allPresets.filter { p ->
            val isAutoEq = !p.isUser && p.name in autoEqNames
            val matchSource = when (sourceFilter) {
                null -> true
                SourceFilter.USER -> p.isUser
                SourceFilter.BUILTIN -> !p.isUser && !isAutoEq
                SourceFilter.AUTOEQ -> isAutoEq
            }
            val matchType = when (typeFilter) {
                null -> true
                TypeFilter.GRAPHIC -> !p.parametric
                TypeFilter.PARAM -> p.parametric
            }
            matchSource && matchType && (q.isEmpty() || p.name.lowercase(Locale.ROOT).contains(q) || p.category.lowercase(Locale.ROOT).contains(q))
        }
    }

    val hasAnyFilter = query.isNotEmpty() || sourceFilter != null || typeFilter != null

    val grouped = remember(filtered) {
        val user = filtered.filter { it.isUser }
        val builtIn = filtered.filter { !it.isUser && it.name !in autoEqNames }
        val autoEq = filtered.filter { !it.isUser && it.name in autoEqNames }
        buildList {
            if (user.isNotEmpty()) add("User" to user)
            if (builtIn.isNotEmpty()) add("Built-in" to builtIn)
            if (autoEq.isNotEmpty()) add("AutoEq" to autoEq)
        }
    }

    ReelSheet(onDismissRequest = onDismiss, containerColor = SheetBg) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Poweramp-style compact dark search bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(SearchBarBg)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Rounded.Search, null, tint = Color(0xFF9AA7C0), modifier = Modifier.size(20.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text("Search", color = Color(0xFF8B97B0), fontSize = 15.sp)
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                        cursorBrush = SolidColor(ReelColors.Accent),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (query.isNotEmpty()) {
                    Icon(
                        Icons.Rounded.Close,
                        "Clear search",
                        tint = Color(0xFFCBD5E1),
                        modifier = Modifier.size(20.dp).clickable { query = "" }
                    )
                }
            }

            // Row 1: User, Built-in, AutoEq, Graphic, Parametric
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SourceFilter.entries.forEach { sf ->
                    PresetFilterChip(
                        label = sf.label,
                        selected = sourceFilter == sf,
                        onClick = { sourceFilter = if (sourceFilter == sf) null else sf }
                    )
                }
                PresetFilterChip(
                    label = TypeFilter.GRAPHIC.label,
                    selected = typeFilter == TypeFilter.GRAPHIC,
                    leading = { PresetKindIcon(parametric = false, tint = Color.White, modifier = Modifier.size(13.dp)) },
                    onClick = { typeFilter = if (typeFilter == TypeFilter.GRAPHIC) null else TypeFilter.GRAPHIC }
                )
                PresetFilterChip(
                    label = TypeFilter.PARAM.label,
                    selected = typeFilter == TypeFilter.PARAM,
                    leading = { PresetKindIcon(parametric = true, tint = Color.White, modifier = Modifier.size(13.dp)) },
                    onClick = { typeFilter = if (typeFilter == TypeFilter.PARAM) null else TypeFilter.PARAM }
                )
            }

            // Row 2: Reset filters + Import Poweramp JSON
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PresetFilterChip(
                    label = "Reset filters",
                    selected = false,
                    enabled = hasAnyFilter,
                    leading = {
                        Icon(
                            Icons.Rounded.Close,
                            null,
                            tint = if (hasAnyFilter) Color.White else Color(0xFF6B7894),
                            modifier = Modifier.size(14.dp)
                        )
                    },
                    onClick = { query = ""; sourceFilter = null; typeFilter = null }
                )
                PresetFilterChip(
                    label = "Import JSON",
                    selected = false,
                    leading = {
                        Icon(Icons.Rounded.FileUpload, null, tint = ReelColors.Accent, modifier = Modifier.size(14.dp))
                    },
                    onClick = { onDismiss(); onImportJsonClick() }
                )
            }

            // Grouped preset list with live curve previews
            if (grouped.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No presets match your search or filters.", color = Color(0xFF8F9CB5), fontSize = 13.5.sp)
                }
            } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                grouped.forEach { (sectionTitle, sectionItems) ->
                    item(key = "hdr_$sectionTitle", contentType = "header") {
                        Text(
                            text = sectionTitle,
                            color = Color(0xFFB8C4DC),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                        )
                    }
                    items(sectionItems, key = { "${it.isUser}_${it.category}_${it.name}" }, contentType = { "preset" }) { preset ->
                        val curve = remember(preset) { EqCurveMath.evaluatePreset(preset) }
                        val bandCurves = remember(preset) { EqCurveMath.evaluatePresetBandCurves(preset) }
                        val selected = preset.name == activeName
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelect(preset); onDismiss() }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            EqFrequencyCurveGraph(
                                curveDb = curve,
                                enabled = true,
                                mini = true,
                                bandCurves = bandCurves,
                                modifier = Modifier.width(56.dp).height(28.dp)
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    PresetKindIcon(
                                        parametric = preset.parametric,
                                        tint = if (selected) ReelColors.Accent else Color(0xFFCBD5E1),
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = preset.name,
                                        color = if (selected) ReelColors.Accent else Color.White,
                                        fontSize = 14.5.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = if (preset.parametric) {
                                        "Parametric • ${preset.parametricBands.size} bands • ${preset.category}"
                                    } else {
                                        "Graphic • ${preset.category}"
                                    },
                                    color = Color(0xFF8F9CB5),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (preset.isUser) {
                                IconButton(onClick = { pendingDeleteName = preset.name }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Rounded.DeleteOutline, "Delete preset", tint = ReelColors.Danger, modifier = Modifier.size(19.dp))
                                }
                            }
                            if (selected) {
                                Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(19.dp))
                            }
                        }
                    }
                }
            }
            }
        }
    }

    pendingDeleteName?.let { nameToDelete ->
        AlertDialog(
            onDismissRequest = { pendingDeleteName = null },
            containerColor = SheetBg,
            title = { Text("Delete Preset?", color = Color.White, fontWeight = FontWeight.Bold) },
            text = { Text("Delete saved preset \"$nameToDelete\"?", color = Color(0xFFB8C4DC)) },
            confirmButton = {
                TextButton(onClick = { onDeleteUser(nameToDelete); pendingDeleteName = null }) {
                    Text("Delete", color = ReelColors.Danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteName = null }) {
                    Text("Cancel", color = Color(0xFFCBD5E1))
                }
            }
        )
    }
}

@Composable
private fun PresetFilterChip(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) PillActiveBg else Color.Transparent)
            .border(
                width = 1.dp,
                color = when {
                    selected -> Color(0xFFAEC0E0)
                    enabled -> PillBorder
                    else -> Color(0xFF3E485E)
                },
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (leading != null) leading()
        Text(
            text = label,
            color = if (enabled) Color.White else Color(0xFF6B7894),
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

/** Inline Graphic (3 sliders) / Parametric (3 control nodes) mini glyph from Poweramp's preset rows. */
@Composable
private fun PresetKindIcon(parametric: Boolean, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (parametric) {
            val r = (w * 0.13f).coerceAtLeast(1.6f)
            drawCircle(tint, radius = r, center = Offset(w * 0.22f, h * 0.68f))
            drawCircle(tint, radius = r, center = Offset(w * 0.50f, h * 0.30f))
            drawCircle(tint, radius = r, center = Offset(w * 0.78f, h * 0.64f))
        } else {
            val sw = (w * 0.12f).coerceAtLeast(1.5f)
            drawLine(tint, Offset(w * 0.22f, h * 0.14f), Offset(w * 0.22f, h * 0.86f), strokeWidth = sw, cap = StrokeCap.Round)
            drawLine(tint, Offset(w * 0.50f, h * 0.14f), Offset(w * 0.50f, h * 0.86f), strokeWidth = sw, cap = StrokeCap.Round)
            drawLine(tint, Offset(w * 0.78f, h * 0.14f), Offset(w * 0.78f, h * 0.86f), strokeWidth = sw, cap = StrokeCap.Round)
            drawCircle(tint, radius = sw * 1.15f, center = Offset(w * 0.22f, h * 0.36f))
            drawCircle(tint, radius = sw * 1.15f, center = Offset(w * 0.50f, h * 0.66f))
            drawCircle(tint, radius = sw * 1.15f, center = Offset(w * 0.78f, h * 0.44f))
        }
    }
}
