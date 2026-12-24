package com.localreel.app.feature.browser

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localreel.app.core.ui.ReelColors

private val ALPHABET = listOf(
    'A', 'B', 'C', 'D', 'E', 'F', 'G', 'H', 'I', 'J', 'K', 'L', 'M',
    'N', 'O', 'P', 'Q', 'R', 'S', 'T', 'U', 'V', 'W', 'X', 'Y', 'Z', '#'
)

@Composable
fun AlphabetFastScroller(
    activeChar: Char?,
    onSelectChar: (Char) -> Unit,
    modifier: Modifier = Modifier
) {
    var heightPx by remember { mutableIntStateOf(1) }

    fun charForY(y: Float): Char {
        val ratio = (y / heightPx.coerceAtLeast(1)).coerceIn(0f, 0.999f)
        return ALPHABET[(ratio * ALPHABET.size).toInt()]
    }

    Column(
        modifier = modifier
            .width(24.dp)
            .fillMaxHeight()
            .padding(vertical = 8.dp)
            .onSizeChanged { heightPx = it.height }
            .pointerInput(Unit) {
                detectTapGestures { offset -> onSelectChar(charForY(offset.y)) }
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures { change, _ ->
                    change.consume()
                    onSelectChar(charForY(change.position.y))
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceEvenly
    ) {
        ALPHABET.forEach { letter ->
            val highlighted = letter == activeChar
            Text(
                text = letter.toString(),
                color = if (highlighted) ReelColors.Accent else ReelColors.TextSecondary.copy(alpha = 0.72f),
                fontSize = if (highlighted) 11.sp else 9.5.sp,
                fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium
            )
        }
    }
}
