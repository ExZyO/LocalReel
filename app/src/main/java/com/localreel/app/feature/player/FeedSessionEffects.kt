package com.localreel.app.feature.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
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

    DisposableEffect(lifecycleOwner, backgroundPlay, isInPipMode) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    activeVideo?.let { v ->
                        val pos = app.playerPool.getBoundPlayer(v.path)?.currentPosition ?: 0L
                        scope.launch { app.repository.saveProgress(v.path, pos) }
                    }
                    if (!backgroundPlay && !isInPipMode) app.playerPool.pauseAll()
                    else if (backgroundPlay) BackgroundPlaybackService.startOrUpdate(context)
                }
                Lifecycle.Event.ON_STOP -> if (!backgroundPlay && !isInPipMode) app.playerPool.releaseAll()
                Lifecycle.Event.ON_START -> {
                    app.playerPool.reopenIfNeeded()
                    onResumePool()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (!backgroundPlay && !isInPipMode) app.playerPool.releaseAll()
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
    sleepEndAtMs: Long?,
    poolEpoch: Int,
    onPosition: (Long) -> Unit,
    onDuration: (Long) -> Unit,
    onSkippingSilence: (Boolean) -> Unit,
    onSleepTriggered: () -> Unit,
    onAutoNext: () -> Unit
) {
    LaunchedEffect(activePath, baseSpeed, holdSpeedActive, skipSilenceEnabled, loopEnabled, abPointA, abPointB, sleepEndAtMs, poolEpoch) {
        val path = activePath ?: return@LaunchedEffect
        var tick = 0
        var lastSkipState = false
        while (isActive) {
            val player = app.playerPool.getBoundPlayer(path)
            if (player != null) {
                val pos = player.currentPosition.coerceAtLeast(0L)
                if (!isScrubbing) onPosition(pos)
                val dur = player.duration
                if (dur > 0L) onDuration(dur)

                // Smart Auto-Skip Silence speed boost
                val shouldSkip = !holdSpeedActive && skipSilenceEnabled && player.playWhenReady && app.playerPool.isActiveSilent(path)
                if (shouldSkip != lastSkipState) {
                    lastSkipState = shouldSkip
                    onSkippingSilence(shouldSkip)
                    app.playerPool.setSpeedImmediate(path, if (shouldSkip) maxOf(2.5f, baseSpeed) else baseSpeed)
                }

                if (abPointA != null && abPointB != null && abPointB > abPointA + 300L && pos >= abPointB) player.seekTo(abPointA)
                if (sleepEndAtMs != null && System.currentTimeMillis() >= sleepEndAtMs) onSleepTriggered()
                if (!loopEnabled && player.playbackState == Player.STATE_ENDED) onAutoNext()
                if (++tick % 20 == 0 && pos > 1000L) app.repository.saveProgress(path, pos)
            }
            delay(120L)
        }
    }
}

@Composable
fun TouchUnlockBadge(onUnlock: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.windowInsetsPadding(WindowInsets.statusBars).padding(16.dp)
            .size(44.dp).clip(CircleShape).background(Color(0x99000000)).clickable(onClick = onUnlock),
        contentAlignment = Alignment.Center
    ) { Icon(Icons.Rounded.LockOpen, "Unlock screen", tint = ReelColors.Accent) }
}

@Composable
fun ResumePlaybackBanner(resumeMs: Long?, visible: Boolean, onStartOver: () -> Unit, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = visible && resumeMs != null, enter = fadeIn(), exit = fadeOut(),
        modifier = modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 112.dp)
    ) {
        Row(
            modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Color(0xD8141824)).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Resumed from ${Formatters.formatDuration(resumeMs ?: 0L)}", color = Color.White, fontSize = 12.5.sp)
            Text("START OVER", color = ReelColors.Accent, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable(onClick = onStartOver))
        }
    }
}
