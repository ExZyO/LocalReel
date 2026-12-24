package com.localreel.app.feature.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localreel.app.core.model.BrowserViewMode
import com.localreel.app.core.model.LayoutMode
import com.localreel.app.core.model.SortOption
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.data.prefs.AppPrefs

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ViewOptionsSheet(
    prefs: AppPrefs,
    onSelectSort: (SortOption, Boolean) -> Unit,
    onTriggerRescan: () -> Unit,
    onDismiss: () -> Unit
) {
    val viewMode by prefs.viewMode.collectAsStateWithLifecycle()
    val layoutMode by prefs.layoutMode.collectAsStateWithLifecycle()
    val sortOption by prefs.sortOption.collectAsStateWithLifecycle()
    val descending by prefs.sortDescending.collectAsStateWithLifecycle()
    val showExt by prefs.showFileExt.collectAsStateWithLifecycle()
    val showDur by prefs.showDurationBadge.collectAsStateWithLifecycle()
    val showHidden by prefs.showHiddenFiles.collectAsStateWithLifecycle()
    val respectNomedia by prefs.respectNomedia.collectAsStateWithLifecycle()

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = ReelColors.Surface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("View & Sort Options", color = ReelColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)

            Text("View Mode", color = ReelColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BrowserViewMode.entries.forEach { mode ->
                    FilterChip(selected = viewMode == mode, onClick = { prefs.setViewMode(mode) }, label = { Text(mode.label, fontSize = 12.sp) })
                }
            }

            Text("Layout", color = ReelColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LayoutMode.entries.forEach { lm ->
                    FilterChip(selected = layoutMode == lm, onClick = { prefs.setLayoutMode(lm) }, label = { Text(lm.label, fontSize = 12.sp) })
                }
            }

            HorizontalDivider(color = ReelColors.PlaceholderWave)
            Text("Sort By", color = ReelColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SortOption.entries.forEach { opt ->
                    FilterChip(selected = sortOption == opt, onClick = { onSelectSort(opt, descending) }, label = { Text(opt.label, fontSize = 12.sp) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = descending, onClick = { onSelectSort(sortOption, true) }, label = { Text("Newest / Z–A") })
                FilterChip(selected = !descending, onClick = { onSelectSort(sortOption, false) }, label = { Text("Oldest / A–Z") })
            }

            HorizontalDivider(color = ReelColors.PlaceholderWave)
            Text("Fields & Advanced", color = ReelColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            OptionSwitch("Display duration over thumbnail", showDur, prefs::setShowDurationBadge)
            OptionSwitch("Show file extensions", showExt, prefs::setShowFileExt)
            OptionSwitch("Show hidden files & folders", showHidden) { prefs.setShowHiddenFiles(it); onTriggerRescan() }
            OptionSwitch("Recognize .nomedia", respectNomedia) { prefs.setRespectNomedia(it); onTriggerRescan() }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun OptionSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = ReelColors.TextPrimary, fontSize = 14.sp)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
