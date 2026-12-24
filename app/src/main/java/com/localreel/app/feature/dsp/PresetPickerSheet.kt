package com.localreel.app.feature.dsp

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.ui.ReelColors
import java.util.Locale

private enum class PresetFilter(val label: String) {
    ALL("All"), USER("User"), BUILTIN("Built-in"), AUTOEQ("AutoEQ"), PARAM("Parametric"), GRAPHIC("Graphic")
}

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
    var filter by remember { mutableStateOf(PresetFilter.ALL) }

    val allPresets = remember(userPresets) {
        userPresets + EqPresets.BUILT_IN + AutoEqDatabase.PROFILES.map { it.copy(category = "AutoEQ") }
    }

    val filtered = remember(allPresets, query, filter) {
        val q = query.trim().lowercase(Locale.ROOT)
        allPresets.filter { p ->
            val matchFilter = when (filter) {
                PresetFilter.ALL -> true
                PresetFilter.USER -> p.isUser
                PresetFilter.BUILTIN -> !p.isUser && p.category != "AutoEQ"
                PresetFilter.AUTOEQ -> p.category == "AutoEQ"
                PresetFilter.PARAM -> p.parametric
                PresetFilter.GRAPHIC -> !p.parametric
            }
            matchFilter && (q.isEmpty() || p.name.lowercase(Locale.ROOT).contains(q))
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = ReelColors.Surface) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 26.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("EQ Presets", color = ReelColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = { onDismiss(); onImportJsonClick() }) {
                    Icon(Icons.Rounded.FileUpload, null, tint = ReelColors.Accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Import Poweramp JSON", color = ReelColors.Accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text("Search presets or headphones (Sony, XM5, Movie…)") },
                shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
            )

            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PresetFilter.entries.forEach { f ->
                    FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label, fontSize = 11.5.sp) })
                }
            }

            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                items(filtered, key = { "${it.isUser}_${it.category}_${it.name}" }) { preset ->
                    val curve = remember(preset) { EqCurveMath.evaluatePreset(preset) }
                    val selected = preset.name == activeName
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onSelect(preset); onDismiss() }.padding(vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        EqFrequencyCurveGraph(curveDb = curve, enabled = true, mini = true, modifier = Modifier.width(54.dp).height(24.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(preset.name, color = if (selected) ReelColors.Accent else ReelColors.TextPrimary, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (preset.parametric) "Parametric • ${preset.parametricBands.size} bands" else "Graphic • ${preset.category}", color = ReelColors.TextSecondary, fontSize = 11.sp)
                        }
                        if (preset.isUser) {
                            IconButton(onClick = { onDeleteUser(preset.name) }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Rounded.DeleteOutline, "Delete preset", tint = ReelColors.Danger, modifier = Modifier.size(18.dp))
                            }
                        }
                        if (selected) Icon(Icons.Rounded.Check, null, tint = ReelColors.Accent, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}
