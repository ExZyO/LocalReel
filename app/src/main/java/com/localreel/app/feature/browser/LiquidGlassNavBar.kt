package com.localreel.app.feature.browser

import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.model.MainTab
import com.localreel.app.core.ui.ReelColors
import kotlin.math.abs
import kotlin.math.roundToInt

private data class NavTabSpec(val tab: MainTab, val icon: ImageVector, val label: String)

private val NAV_TABS = listOf(
    NavTabSpec(MainTab.LIBRARY, Icons.Rounded.GridView, "Library"),
    NavTabSpec(MainTab.EQUALIZER, Icons.Rounded.Equalizer, "EQ"),
    NavTabSpec(MainTab.SEARCH, Icons.Rounded.Search, "Search"),
    NavTabSpec(MainTab.SETTINGS, Icons.Rounded.Menu, "Settings")
)

/**
 * True GPU-blurred iOS Liquid Glass floating bottom navigation bar:
 * - On Android 12+ (API 31+), renders live hardware-blurred backdrop content via Compose
 *   GraphicsLayer + BlurEffect(RenderEffect) directly behind the glass capsule
 * - Finger-tracked refractive liquid glass lens with caustic radial glow, velocity stretch & haptics
 */
@Composable
fun LiquidGlassNavBar(
    activeTab: MainTab,
    hasUpdateBadge: Boolean,
    backdropLayer: GraphicsLayer?,
    backdropOrigin: Offset,
    onSelectTab: (MainTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val latestOnSelect by rememberUpdatedState(onSelectTab)
    val activeIdx = NAV_TABS.indexOfFirst { it.tab == activeTab }.coerceAtLeast(0)

    var barWidthPx by remember { mutableIntStateOf(1) }
    var barOrigin by remember { mutableStateOf(Offset.Zero) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(activeIdx.toFloat()) }
    var dragVelocityStretch by remember { mutableFloatStateOf(0f) }

    val targetPos = if (isDragging) dragFraction else activeIdx.toFloat()
    val animatedPos by animateFloatAsState(
        targetValue = targetPos,
        animationSpec = if (isDragging) spring(dampingRatio = 0.85f, stiffness = 1200f)
        else spring(dampingRatio = 0.68f, stiffness = Spring.StiffnessMediumLow),
        label = "glassLensPos"
    )
    val lensScale by animateFloatAsState(
        targetValue = if (isDragging) 1.12f else 1.0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "glassLensScale"
    )
    val liquidStretch by animateFloatAsState(
        targetValue = if (isDragging) dragVelocityStretch else (abs(animatedPos - targetPos) * 0.22f).coerceAtMost(0.18f),
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
        label = "glassStretch"
    )

    val hoveredIdx = animatedPos.roundToInt().coerceIn(0, NAV_TABS.lastIndex)
    val glassShape = RoundedCornerShape(30.dp)
    val lensShape = RoundedCornerShape(24.dp)
    val outerPadPx = with(density) { 5.dp.toPx() }
    val blurRadiusPx = with(density) { 14.dp.toPx() }
    val innerWidthPx = (barWidthPx - outerPadPx * 2f).coerceAtLeast(1f)
    val slotWidthPx = innerWidthPx / NAV_TABS.size
    val slotWidthDp = with(density) { slotWidthPx.toDp() }
    val supportsRealBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && backdropLayer != null

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 8.dp)
            .height(60.dp)
            .shadow(16.dp, glassShape, ambientColor = Color.Black, spotColor = Color(0x99000000))
            .clip(glassShape)
            .onGloballyPositioned { barOrigin = it.positionInRoot() }
            .onSizeChanged { barWidthPx = it.width.coerceAtLeast(1) }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val innerW = (size.width - outerPadPx * 2f).coerceAtLeast(1f)
                    val slotW = innerW / NAV_TABS.size
                    fun xToPos(x: Float): Float = ((x - outerPadPx) / slotW - 0.5f).coerceIn(0f, (NAV_TABS.size - 1).toFloat())

                    var lastX = down.position.x
                    var curPos = xToPos(lastX)
                    var lastHapticIdx = curPos.roundToInt().coerceIn(0, NAV_TABS.lastIndex)
                    var moved = false
                    dragFraction = curPos

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        if (!change.pressed) {
                            change.consume()
                            val finalIdx = xToPos(change.position.x).roundToInt().coerceIn(0, NAV_TABS.lastIndex)
                            isDragging = false; dragVelocityStretch = 0f
                            latestOnSelect(NAV_TABS[finalIdx].tab)
                            break
                        }
                        val dx = change.position.x - lastX
                        if (!moved && abs(change.position.x - down.position.x) > 8f) {
                            moved = true; isDragging = true
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        if (moved) {
                            change.consume()
                            curPos = xToPos(change.position.x)
                            dragFraction = curPos
                            dragVelocityStretch = (abs(dx) / 42f).coerceIn(0f, 0.22f)
                            val idx = curPos.roundToInt().coerceIn(0, NAV_TABS.lastIndex)
                            if (idx != lastHapticIdx) { lastHapticIdx = idx; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                        }
                        lastX = change.position.x
                    }
                    isDragging = false; dragVelocityStretch = 0f
                }
            }
    ) {
        // Real-time GPU blurred backdrop layer (Android 12+)
        if (supportsRealBlur && backdropLayer != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { renderEffect = BlurEffect(blurRadiusPx, blurRadiusPx, TileMode.Clamp) }
                    .drawBehind {
                        translate(left = backdropOrigin.x - barOrigin.x, top = backdropOrigin.y - barOrigin.y) {
                            drawLayer(backdropLayer)
                        }
                    }
            )
        }

        // Specular liquid glass tint + radial caustic glow + rim border
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        if (supportsRealBlur) listOf(Color(0x681E273E), Color(0x820E1422), Color(0x900A0E18))
                        else listOf(Color(0xC21E273E), Color(0xD4101624), Color(0xDE0A0E18))
                    )
                )
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(if (isDragging) 0x448AB4FF else 0x267B9DFF), Color.Transparent),
                        center = Offset((animatedPos + 0.5f) * slotWidthPx + outerPadPx, 30f),
                        radius = (slotWidthPx * 1.35f).coerceAtLeast(120f)
                    )
                )
                .border(1.dp, Brush.verticalGradient(listOf(Color(0x5EFFFFFF), Color(0x18FFFFFF), Color(0x2EFFFFFF))), glassShape)
                .padding(5.dp)
        ) {
            // Sliding Refractive Glass Lens
            Box(
                modifier = Modifier
                    .offset { IntOffset((animatedPos * slotWidthPx).roundToInt(), 0) }
                    .width(slotWidthDp)
                    .fillMaxHeight()
                    .graphicsLayer {
                        scaleX = lensScale * (1f + liquidStretch)
                        scaleY = lensScale * (1f - liquidStretch * 0.45f)
                    }
                    .clip(lensShape)
                    .background(
                        Brush.verticalGradient(
                            if (isDragging) listOf(Color(0x4CFFFFFF), Color(0x248AB4FF), Color(0x36FFFFFF))
                            else listOf(Color(0x32FFFFFF), Color(0x187B9DFF), Color(0x22FFFFFF))
                        )
                    )
                    .border(
                        width = if (isDragging) 1.25.dp else 0.9.dp,
                        brush = Brush.verticalGradient(listOf(Color(0x90FFFFFF), Color(0x14FFFFFF), Color(0x48A5C4FF))),
                        shape = lensShape
                    )
            )

            Row(modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                NAV_TABS.forEachIndexed { idx, spec ->
                    val focused = idx == hoveredIdx
                    val iconScale by animateFloatAsState(
                        targetValue = if (focused) (if (isDragging) 1.18f else 1.08f) else 0.94f,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                        label = "tabScale_$idx"
                    )
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight().graphicsLayer { scaleX = iconScale; scaleY = iconScale },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center
                    ) {
                        Box {
                            Icon(spec.icon, spec.label, tint = if (focused) Color.White else ReelColors.TextSecondary, modifier = Modifier.size(21.dp))
                            if (spec.tab == MainTab.SETTINGS && hasUpdateBadge) {
                                Box(modifier = Modifier.align(Alignment.TopEnd).size(7.dp).background(ReelColors.AccentGreen, CircleShape))
                            }
                        }
                        Text(spec.label, color = if (focused) ReelColors.Accent else ReelColors.TextSecondary.copy(alpha = 0.85f), fontSize = 10.sp, fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium)
                    }
                }
            }
        }
    }
}
