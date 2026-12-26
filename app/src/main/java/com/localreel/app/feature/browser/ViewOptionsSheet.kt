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
import com.localreel.app.core.ui.FlatToggleChip
import androidx.compose.material3.HorizontalDivider
import com.localreel.app.core.ui.ReelSheet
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

    ReelSheet(onDismissRequest = onDismiss, containerColor = ReelColors.Surface) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("View & Sort Options", color = ReelColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)

            Text("View Mode", color = ReelColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BrowserViewMode.entries.forEach { mode -> FlatToggleChip(mode.label, viewMode == mode) { prefs.setViewMode(mode) } }
            }

            Text("Layout", color = ReelColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LayoutMode.entries.forEach { lm -> FlatToggleChip(lm.label, layoutMode == lm) { prefs.setLayoutMode(lm) } }
            }

            HorizontalDivider(color = ReelColors.PlaceholderWave)
            Text("Sort By", color = ReelColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SortOption.entries.forEach { opt -> FlatToggleChip(opt.label, sortOption == opt) { onSelectSort(opt, descending) } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FlatToggleChip("Newest / Z–A", descending) { onSelectSort(sortOption, true) }
                FlatToggleChip("Oldest / A–Z", !descending) { onSelectSort(sortOption, false) }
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
        Text(label, color = ReelColors.TextPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
