package com.localreel.app.feature.dsp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal val EqNeonGreen = Color(0xFF52FF00)
internal val EqChipBlack = Color(0xFF0E121E)
private val EqPreampCard = Color(0xFF131928)
private val EqChipShape = RoundedCornerShape(10.dp)
private val EqPreampShape = RoundedCornerShape(26.dp)
private val EqDashShape = RoundedCornerShape(2.dp)

/** Black rounded value chip under a control, e.g. "Gain / 4.0", "Freq / 80". */
@Composable
fun EqValueChip(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.clip(EqChipShape).background(EqChipBlack)
            .padding(horizontal = 12.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, lineHeight = 14.sp)
        Text(value, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, lineHeight = 17.sp)
    }
}

@Composable
fun PreampVerticalFader(
    preampDb: Float,
    enabled: Boolean,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    bandScrollState: ScrollState? = null
) {
    val scrollMod = if (bandScrollState != null) {
        Modifier
            .bandHorizontalScrollGuard(bandScrollState)
            .scrollable(
                state = bandScrollState,
                orientation = Orientation.Horizontal,
                reverseDirection = true
            )
    } else Modifier
    Column(
        modifier = modifier.width(64.dp).fillMaxHeight().clip(EqPreampShape)
            .background(EqPreampCard).then(scrollMod).padding(top = 18.dp, bottom = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        VerticalGainTrack(preampDb, enabled, EqNeonGreen, onChange, Modifier.weight(1f), thumbWidth = 34.dp, thumbHeight = 60.dp)
        Spacer(Modifier.height(12.dp))
        Text("Preamp", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text(
            String.format(Locale.US, "%.1f", preampDb),
            color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold
        )
    }
}

/**
 * Lets Compose's native horizontalScroll handle dragging and physics momentum
 * fling directly without any artificial delay or tween override, while
 * absorbing leftover fling/overscroll momentum at the strip boundaries so fast
 * flicks across EQ bands never accidentally flip the outer HorizontalPager.
 */
@Composable
internal fun Modifier.bandHorizontalScrollGuard(state: ScrollState): Modifier {
    val connection = remember(state) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (available.x == 0f || state.maxValue <= 0) return Offset.Zero
                return if (source == NestedScrollSource.SideEffect || consumed.x != 0f) {
                    Offset(available.x, 0f)
                } else {
                    Offset.Zero
                }
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                return if (state.maxValue > 0 && (consumed.x != 0f || available.x != 0f)) {
                    Velocity(available.x, 0f)
                } else {
                    Velocity.Zero
                }
            }
        }
    }
    return this.nestedScroll(connection)
}

/**
 * Poweramp-style vertical fader: thin centre line, neon fill below the
 * thumb, large oval thumb with a dash. Drag to set, double-tap resets to 0 dB.
 * Uses direct Box + IntOffset layout (no BoxWithConstraints subcomposition).
 */
@Composable
fun VerticalGainTrack(
    db: Float,
    enabled: Boolean,
    accent: Color,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    thumbWidth: Dp = 36.dp,
    thumbHeight: Dp = 64.dp
) {
    var heightPx by remember { mutableIntStateOf(1) }
    val latestChange by rememberUpdatedState(onChange)
    val frac = ((db + 15f) / 30f).coerceIn(0f, 1f)
    val thumbHeightPx = with(LocalDensity.current) { thumbHeight.toPx() }
    val thumbShape = remember(thumbWidth) { RoundedCornerShape(thumbWidth / 2) }

    fun setFromY(y: Float) {
        val ratio = 1f - (y / heightPx.toFloat()).coerceIn(0f, 1f)
        latestChange((ratio * 30f - 15f).coerceIn(-15f, 15f))
    }

    Box(
        modifier = modifier
            .width(56.dp)
            .onSizeChanged { heightPx = it.height.coerceAtLeast(1) }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { latestChange(0f) }) }
            .pointerInput(Unit) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var totalDx = 0f
                    var totalDy = 0f
                    var lockedVertical = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (lockedVertical) change.consume()
                            break
                        }
                        val delta = change.positionChange()
                        if (!lockedVertical) {
                            if (change.isConsumed) break
                            totalDx += delta.x
                            totalDy += delta.y
                            if (abs(totalDx) > slop && abs(totalDx) >= abs(totalDy) * 0.85f) {
                                break
                            }
                            if (abs(totalDy) > slop && abs(totalDy) > abs(totalDx) * 1.15f) {
                                lockedVertical = true
                                change.consume()
                                setFromY(change.position.y)
                            }
                        } else {
                            change.consume()
                            setFromY(change.position.y)
                        }
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val top = thumbHeight.toPx() / 2f
            val bottom = size.height - thumbHeight.toPx() / 2f
            val mid = (top + bottom) * 0.5f
            val thumbY = top + (bottom - top) * (1f - frac)
            drawLine(
                Color(0xFF6B7280), Offset(cx, top), Offset(cx, bottom),
                strokeWidth = 3f, cap = StrokeCap.Round
            )
            if (enabled && thumbY < bottom) {
                drawLine(
                    accent, Offset(cx, thumbY), Offset(cx, bottom),
                    strokeWidth = 4f, cap = StrokeCap.Round
                )
            }
            val tickColor = Color(0xFF9CA3AF)
            drawLine(tickColor, Offset(cx - 26f, top), Offset(cx - 14f, top), strokeWidth = 3f)
            drawLine(tickColor, Offset(cx + 14f, top), Offset(cx + 26f, top), strokeWidth = 3f)
            drawLine(tickColor, Offset(cx - 26f, mid), Offset(cx - 14f, mid), strokeWidth = 3f)
            drawLine(tickColor, Offset(cx + 14f, mid), Offset(cx + 26f, mid), strokeWidth = 3f)
            drawLine(tickColor, Offset(cx - 26f, bottom), Offset(cx - 14f, bottom), strokeWidth = 3f)
            drawLine(tickColor, Offset(cx + 14f, bottom), Offset(cx + 26f, bottom), strokeWidth = 3f)
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset {
                    val travel = (heightPx - thumbHeightPx).coerceAtLeast(0f)
                    IntOffset(0, (travel * (1f - frac)).roundToInt())
                }
                .size(thumbWidth, thumbHeight)
                .clip(thumbShape)
                .background(Color(0xFF141A2E))
                .border(2.dp, Color(0xFF5B6B8C), thumbShape),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier.width(18.dp).height(4.dp)
                    .clip(EqDashShape).background(Color(0xFF8FA3C8))
            )
        }
    }
}
