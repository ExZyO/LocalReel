package com.localreel.app.feature.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.Player
import com.localreel.app.LocalReelApp
import com.localreel.app.core.model.VideoItem
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.util.Formatters
import com.localreel.app.core.util.StorageAccess
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Composable
fun FeedLifecycleSync(
    app: LocalReelApp,
    activeVideo: VideoItem?,
    backgroundPlay: Boolean,
    isInPipMode: Boolean,
    onResumePool: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val latestVideo by rememberUpdatedState(activeVideo)
    val latestBg by rememberUpdatedState(backgroundPlay)
    val latestPip by rememberUpdatedState(isInPipMode)
    val latestResume by rememberUpdatedState(onResumePool)

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            val inPipNow = latestPip || (StorageAccess.findActivity(context)?.isInPictureInPictureMode == true)
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    app.playerPool.setVideoTrackEnabled(true)
                    app.isFeedForeground = !inPipNow
                    app.syncBackgroundRuleMonitor()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    app.isFeedForeground = false
                    app.syncBackgroundRuleMonitor()
                    app.prefs.flushPendingDspWrite()
                    latestVideo?.let { v ->
                        if (!StorageAccess.isVaultPath(v.path) && !v.path.startsWith("content://") && !com.localreel.app.feature.network.NetworkServerStore.isNetworkPath(v.path)) {
                            val pos = app.playerPool.getBoundPlayer(v.path)?.currentPosition ?: 0L
                            app.saveProgressAsync(v.path, pos)
                        }
                    }
                    if (!latestBg && !inPipNow) app.playerPool.pauseAll()
                    else if (latestBg && !inPipNow) { app.playerPool.setVideoTrackEnabled(false); BackgroundPlaybackService.startOrUpdate(context) }
                }
                Lifecycle.Event.ON_STOP -> {
                    app.isFeedForeground = false; app.syncBackgroundRuleMonitor()
                    if (!latestBg) app.playerPool.releaseAll()
                }
                Lifecycle.Event.ON_START -> {
                    app.playerPool.reopenIfNeeded()
                    latestResume()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            app.isFeedForeground = false; app.syncBackgroundRuleMonitor()
            lifecycleOwner.lifecycle.removeObserver(observer)
            // Exiting player to browser (app still foreground): keep playing in mini-player.
            // Only ON_STOP/background rules pause or release.
        }
    }
}

@Composable
fun FeedProgressLoop(
    app: LocalReelApp,
    activePath: String?,
    baseSpeed: Float,
    holdSpeedActive: Boolean,
    skipSilenceEnabled: Boolean,
    isScrubbing: Boolean,
    loopEnabled: Boolean,
    abPointA: Long?,
    abPointB: Long?,
    clipStartMs: Long?,
    clipEndMs: Long?,
    sleepEndAtMs: Long?,
    poolEpoch: Int,
    onPosition: (Long) -> Unit,
    onDuration: (Long) -> Unit,
    onSkippingSilence: (Boolean) -> Unit,
    onExternalPlayStateChange: (Boolean) -> Unit,
    onSleepTriggered: () -> Unit,
    onAutoNext: () -> Unit,
    trimPreviewActive: Boolean = false,
    trimSheetOpen: Boolean = false,
    sponsorSegments: List<com.localreel.app.feature.media.SponsorSegment> = emptyList(),
    onSponsorSkipped: (com.localreel.app.feature.media.SponsorSegment) -> Unit = {}
) {
    val latestTrimPreview by rememberUpdatedState(trimPreviewActive)
    val latestTrimSheetOpen by rememberUpdatedState(trimSheetOpen)
    val latestSegments by rememberUpdatedState(sponsorSegments)
    val latestScrubbing by rememberUpdatedState(isScrubbing)
    val skippedUuids = androidx.compose.runtime.remember(activePath) { HashSet<String>() }
    LaunchedEffect(activePath, baseSpeed, holdSpeedActive, skipSilenceEnabled, loopEnabled, abPointA, abPointB, clipStartMs, clipEndMs, sleepEndAtMs, poolEpoch) {
        val path = activePath ?: return@LaunchedEffect
        var tick = 0
        var lastSkipState = false
        var autoNextDispatched = false

        // Always clear any stale skip-silence badge/speed immediately when inputs change
        if (!skipSilenceEnabled || holdSpeedActive) {
            onSkippingSilence(false)
            if (!holdSpeedActive) app.playerPool.setSpeedImmediate(path, baseSpeed)
        }

        try {
            while (isActive) {
                val player = app.playerPool.getBoundPlayer(path)
                if (player != null) {
                    val scrubbingNow = latestScrubbing
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    if (!scrubbingNow) onPosition(pos)
                    val dur = player.duration
                    if (dur > 0L) onDuration(dur)

                    // Keep UI play/pause synced if headphones unplug, audio focus drops, or PiP toggles playback
                    onExternalPlayStateChange(player.playWhenReady)

                    val shouldSkip = !holdSpeedActive && skipSilenceEnabled && player.playWhenReady && app.playerPool.isActiveSilent(path)
                    if (shouldSkip != lastSkipState) {
                        lastSkipState = shouldSkip
                        onSkippingSilence(shouldSkip)
                        if (!holdSpeedActive) {
                            app.playerPool.setSpeedImmediate(path, if (shouldSkip) maxOf(2.5f, baseSpeed) else baseSpeed)
                        }
                    }

                    if (!latestTrimPreview && !scrubbingNow && player.playWhenReady && latestSegments.isNotEmpty()) {
                        val hit = com.localreel.app.feature.media.SponsorBlockClient.findActiveSegment(latestSegments, pos, skippedUuids)
                        if (hit != null) { skippedUuids.add(hit.uuid); player.seekTo(hit.endMs); onSponsorSkipped(hit) }
                    }
                    val aPoint = abPointA
                    val bPoint = abPointB
                    val hasAb = aPoint != null && bPoint != null && bPoint > aPoint + 300L
                    // A trim preview must play its exact window: no A-B loop,
                    // playback-rule bounds, or auto-next may seek/advance it.
                    if (latestTrimPreview) {
                        // preview window owns playback until it stops
                    } else if (hasAb && !scrubbingNow && player.playWhenReady) {
                        if (pos >= bPoint) player.seekTo(aPoint)
                    } else if (!hasAb) {
                        val startBound = clipStartMs ?: 0L
                        if (!scrubbingNow && startBound > 0L && pos < startBound - 500L && player.playWhenReady) {
                            player.seekTo(startBound)
                        } else if (!scrubbingNow && player.playWhenReady && clipEndMs != null && clipEndMs > startBound + 300L && pos >= clipEndMs) {
                            if (loopEnabled) player.seekTo(startBound)
                            else if (!autoNextDispatched) { autoNextDispatched = true; onAutoNext() }
                        }
                    }
                    if (!latestTrimPreview && sleepEndAtMs != null && System.currentTimeMillis() >= sleepEndAtMs) onSleepTriggered()
                    if (!latestTrimPreview && !latestTrimSheetOpen && !loopEnabled && player.playWhenReady && player.playbackState == Player.STATE_ENDED) {
                        if (!autoNextDispatched) { autoNextDispatched = true; onAutoNext() }
                    } else if (player.playbackState != Player.STATE_ENDED && (clipEndMs == null || pos < clipEndMs)) {
                        autoNextDispatched = false
                    }
                    if (++tick % 125 == 0 && pos > 1000L && !StorageAccess.isVaultPath(path) && !path.startsWith("content://") && !com.localreel.app.feature.network.NetworkServerStore.isNetworkPath(path)) app.repository.saveProgress(path, pos)
                }
                delay(120L)
            }
        } finally {
            if (lastSkipState) {
                onSkippingSilence(false)
                if (!holdSpeedActive) app.playerPool.setSpeedImmediate(path, baseSpeed)
            }
        }
    }
}

@Composable
fun TouchUnlockBadge(onUnlock: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(14.dp)
            .size(40.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0x990A0C12))
            .border(1.dp, Color(0x44FFFFFF), RoundedCornerShape(4.dp))
            .clickable(onClick = onUnlock),
        contentAlignment = Alignment.Center
    ) { Icon(Icons.Rounded.LockOpen, "Unlock screen", tint = ReelColors.Accent, modifier = Modifier.size(20.dp)) }
}

@Composable
fun ResumePlaybackBanner(resumeMs: Long?, visible: Boolean, onStartOver: () -> Unit, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = visible && resumeMs != null, enter = fadeIn(), exit = fadeOut(),
        modifier = modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 112.dp)
    ) {
        Row(
            modifier = Modifier
                .background(Color(0xD80A0C12), RoundedCornerShape(4.dp))
                .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(4.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Resumed from ${Formatters.formatDuration(resumeMs ?: 0L)}", color = Color.White, fontSize = 12.5.sp)
            Text("START OVER", color = ReelColors.Accent, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable(onClick = onStartOver))
        }
    }
}
