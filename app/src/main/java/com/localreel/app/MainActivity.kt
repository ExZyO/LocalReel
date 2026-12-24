package com.localreel.app

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.localreel.app.core.model.FeedLaunchRequest
import com.localreel.app.core.ui.LocalReelTheme
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.util.StorageAccess
import com.localreel.app.feature.browser.BrowserScreen
import com.localreel.app.feature.browser.BrowserViewModel
import com.localreel.app.feature.player.BackgroundPlaybackService
import com.localreel.app.feature.player.VerticalFeedScreen

class MainActivity : ComponentActivity() {

    private var openPlayerSignal by mutableStateOf(0)

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (intent?.getBooleanExtra(BackgroundPlaybackService.EXTRA_OPEN_PLAYER, false) == true) {
            openPlayerSignal++
        }

        val app = application as LocalReelApp
        setContent {
            LocalReelTheme { LocalReelRoot(app = app, openPlayerSignal = openPlayerSignal) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(BackgroundPlaybackService.EXTRA_OPEN_PLAYER, false)) {
            openPlayerSignal++
        }
    }
}

@Composable
private fun LocalReelRoot(app: LocalReelApp, openPlayerSignal: Int) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasAccess by remember { mutableStateOf(StorageAccess.hasAllFilesAccess(context)) }
    var activeFeed by remember { mutableStateOf<FeedLaunchRequest?>(null) }

    val nowPlayingVideo by app.currentPlayingVideo.collectAsStateWithLifecycle()
    val isPlayingNow by app.isActivePlaying.collectAsStateWithLifecycle()
    val savedSession by app.activeSession.collectAsStateWithLifecycle()

    LaunchedEffect(openPlayerSignal) {
        if (openPlayerSignal > 0 && savedSession != null) activeFeed = savedSession
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) hasAccess = StorageAccess.hasAllFilesAccess(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (!hasAccess) {
        PermissionGateScreen { context.startActivity(StorageAccess.buildManageAllFilesIntent(context)) }
        return
    }

    val browserVm: BrowserViewModel = viewModel(
        factory = remember(app) { BrowserViewModel.Factory(app.repository, app.prefs) }
    )

    LaunchedEffect(Unit) {
        if (app.prefs.rootFolders.value.isNotEmpty()) browserVm.triggerRescan()
    }

    val feedRequest = activeFeed
    if (feedRequest != null) {
        VerticalFeedScreen(
            app = app,
            request = feedRequest,
            onClose = { activeFeed = null }
        )
    } else {
        BrowserScreen(
            viewModel = browserVm,
            nowPlayingVideo = nowPlayingVideo,
            isPlayingNow = isPlayingNow,
            onMiniPlayerClick = { savedSession?.let { activeFeed = it } },
            onMiniPlayPause = {
                app.toggleActivePlayPause()
                if (app.prefs.backgroundPlay.value) BackgroundPlaybackService.startOrUpdate(context)
            },
            onLaunchFeed = { activeFeed = it }
        )
    }
}

@Composable
private fun PermissionGateScreen(onGrantClick: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().background(ReelColors.Background).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Rounded.FolderOpen, null, tint = ReelColors.Accent, modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(18.dp))
        Text("All Files Access Required", color = ReelColors.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Text(
            "Grant All Files Access so LocalReel can recursively scan your chosen folders and instantly rename or delete files without system popups.",
            color = ReelColors.TextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onGrantClick, colors = ButtonDefaults.buttonColors(containerColor = ReelColors.Accent)) {
            Text("Grant Storage Access", color = ReelColors.Background, fontWeight = FontWeight.SemiBold)
        }
    }
}
