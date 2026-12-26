package com.localreel.app.feature.browser

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.ui.ReelColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Draggable fast scrollbar: auto-hides 1.2s after scrolling stops, disables
 * hit-testing when hidden so it never intercepts card/row ⋮ overflow buttons,
 * and reads scroll metrics in layout/draw phase only.
 */
@Composable
fun BoxScope.ReelFastScrollbar(
    totalItems: Int,
    columns: Int,
    gridState: LazyGridState?,
    listState: LazyListState?,
    labelForIndex: (Int) -> String,
    modifier: Modifier = Modifier
) {
    if (totalItems < 20 || (gridState == null && listState == null)) return
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val latestLabel by rememberUpdatedState(labelForIndex)

    val isScrolling by remember(gridState, listState) {
        derivedStateOf { gridState?.isScrollInProgress ?: listState?.isScrollInProgress ?: false }
    }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var dragIndex by remember { mutableIntStateOf(0) }
    var trackHeightPx by remember { mutableFloatStateOf(0f) }
    var isVisible by remember { mutableStateOf(false) }
    var lastLabel by remember { mutableStateOf("") }
    var scrubJob by remember { mutableStateOf<Job?>(null) }

    DisposableEffect(totalItems, columns) {
        onDispose { isDragging = false; scrubJob?.cancel(); scrubJob = null }
    }

    LaunchedEffect(isScrolling, isDragging) {
        if (isScrolling || isDragging) isVisible = true else { delay(1200L); isVisible = false }
    }
    val alphaState = animateFloatAsState(if (isVisible) 1f else 0f, tween(220), label = "scrollbarAlpha")

    // Read inside layout/offset lambdas only — never in composition scope.
    val metricsState = remember(gridState, listState, totalItems, columns) {
        derivedStateOf {
            val vis: Int; val first: Int
            if (gridState != null) { vis = gridState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(columns); first = gridState.firstVisibleItemIndex }
            else { vis = listState!!.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1); first = listState.firstVisibleItemIndex }
            val maxTop = (totalItems - vis).coerceAtLeast(1)
            (first.toFloat() / maxTop).coerceIn(0f, 1f) to (vis.toFloat() / totalItems).coerceIn(0f, 1f)
        }
    }
    val fixedThumbHeightDp = 52.dp
    val thumbHeightPx = with(density) { fixedThumbHeightDp.toPx() }
    val thumbWidth by animateDpAsState(if (isDragging) 9.dp else 6.dp, label = "thumbW")
    val bubbleLabel = if (isDragging) latestLabel(dragIndex.coerceIn(0, totalItems - 1)) else ""

    fun thumbTopPx(): Int {
        val frac = if (isDragging) dragFraction else metricsState.value.first
        return (frac * (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)).roundToInt()
    }
    fun scrubTo(y: Float, heightPx: Float) {
        val frac = ((y - thumbHeightPx / 2f) / (heightPx - thumbHeightPx).coerceAtLeast(1f)).coerceIn(0f, 1f)
        dragFraction = frac
        val rawIdx = (frac * (totalItems - 1)).roundToInt().coerceIn(0, totalItems - 1)
        dragIndex = rawIdx
        val cur = latestLabel(rawIdx)
        if (cur != lastLabel && cur.isNotBlank()) {
            lastLabel = cur
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        val snapBottom = frac >= 0.99f
        scrubJob?.cancel()
        scrubJob = scope.launch {
            if (gridState != null) gridState.scrollToItem(if (snapBottom) totalItems - 1 else (rawIdx / columns) * columns, if (snapBottom) 10_000 else 0)
            else listState?.scrollToItem(if (snapBottom) totalItems - 1 else rawIdx, if (snapBottom) 10_000 else 0)
        }
    }

    // Do not mount touch target when fully hidden so it NEVER blocks ⋮ overflow buttons.
    if (!isVisible && !isDragging && alphaState.value <= 0.01f) return

    Box(modifier = modifier.align(Alignment.CenterEnd).fillMaxHeight().graphicsLayer { this.alpha = alphaState.value }) {
        AnimatedVisibility(
            visible = isDragging && bubbleLabel.isNotBlank(),
            enter = fadeIn(tween(100)), exit = fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.TopEnd).padding(end = 36.dp)
                .offset { IntOffset(0, (thumbTopPx() + thumbHeightPx / 2f - 20f).roundToInt().coerceAtLeast(0)) }
        ) {
            Box(
                Modifier.clip(RoundedCornerShape(999.dp)).background(ReelColors.SurfaceElevated)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) { Text(bubbleLabel, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = ReelColors.Accent) }
        }
        val touchMod = if (isVisible || isDragging) {
            Modifier
                .pointerInput(totalItems, columns) {
                    detectTapGestures { offset ->
                        isDragging = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        scrubTo(offset.y, size.height.toFloat())
                        isDragging = false
                    }
                }
                .pointerInput(totalItems, columns) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true; lastLabel = ""
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            scrubTo(offset.y, size.height.toFloat())
                        },
                        onDragEnd = { isDragging = false },
                        onDragCancel = { isDragging = false },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            scrubTo(change.position.y, size.height.toFloat())
                        }
                    )
                }
        } else Modifier

        Box(
            Modifier.align(Alignment.CenterEnd).width(28.dp).fillMaxHeight()
                .onSizeChanged { trackHeightPx = it.height.toFloat() }
                .then(touchMod)
        ) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(end = 4.dp)
                    .offset { IntOffset(0, thumbTopPx()) }
                    .width(thumbWidth).height(fixedThumbHeightDp)
                    .clip(RoundedCornerShape(999.dp)).background(ReelColors.Accent)
            )
        }
    }
}
