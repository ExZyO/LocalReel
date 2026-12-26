package com.localreel.app.core.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs

object ReelTransitions {
    val springSpec = spring<Float>(dampingRatio = 0.85f, stiffness = 360f)
    val settleSpec = spring<Float>(dampingRatio = 0.82f, stiffness = Spring.StiffnessMedium)
    val slideSpringSpec = spring<IntOffset>(dampingRatio = 0.85f, stiffness = 360f)
    val slideSettleSpec = spring<IntOffset>(dampingRatio = 0.82f, stiffness = Spring.StiffnessMedium)
    const val MIN_SCALE = 0.72f
    const val MAX_CORNER_DP = 32f
}

// Offset read inside graphicsLayer (draw phase), not composition, so
// pager scrolling does not recompose the page every frame. No clip/shape:
// clipping a full-screen TextureView each frame is the expensive part.
fun Modifier.reelPagerTransform(offsetFraction: () -> Float): Modifier = graphicsLayer {
    val off = offsetFraction()
    val o = abs(off).coerceIn(0f, 1f)
    val s = 1f - o * (1f - ReelTransitions.MIN_SCALE)
    scaleX = s; scaleY = s
    translationX = off * 180f
    alpha = (1f - o * 0.85f).coerceIn(0.15f, 1f)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReelSheet(
    onDismissRequest: () -> Unit,
    containerColor: Color,
    dismissible: Boolean = true,
    content: @Composable () -> Unit
) {
    val latestDismissible by rememberUpdatedState(dismissible)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { latestDismissible || it != SheetValue.Hidden }
    )
    ModalBottomSheet(
        onDismissRequest = { if (latestDismissible) onDismissRequest() },
        sheetState = sheetState,
        containerColor = containerColor,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
    ) {
        val state = remember { MutableTransitionState(false).apply { targetState = true } }
        AnimatedVisibility(
            visibleState = state,
            enter = scaleIn(ReelTransitions.springSpec, initialScale = 0.92f) + fadeIn(ReelTransitions.springSpec)
        ) {
            Box(modifier = Modifier.fillMaxWidth()) { content() }
        }
    }
}
