package com.localreel.app.feature.browser

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import coil3.video.videoFramePercent
import com.localreel.app.core.ui.ReelColors
import com.localreel.app.core.util.Formatters
import java.io.File

@Composable
fun VideoThumbImage(
    path: String,
    cacheKey: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    sizePx: Int = 360,
    enableCrossfade: Boolean = true
) {
    if (Formatters.isAudioOnly(path)) return
    val context = LocalContext.current
    val request = remember(path, cacheKey, sizePx, enableCrossfade) {
        ImageRequest.Builder(context)
            .data(File(path))
            .memoryCacheKey(cacheKey)
            .diskCacheKey(cacheKey)
            .size(sizePx, sizePx)
            .precision(Precision.INEXACT)
            .videoFramePercent(0.15)
            .crossfade(enableCrossfade)
            .build()
    }
    AsyncImage(model = request, contentDescription = null, contentScale = contentScale, modifier = modifier)
}

@Composable
fun WaveformPlaceholder(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.14f, h * 0.62f)
            lineTo(w * 0.30f, h * 0.34f)
            lineTo(w * 0.44f, h * 0.66f)
            lineTo(w * 0.60f, h * 0.30f)
            lineTo(w * 0.74f, h * 0.62f)
            lineTo(w * 0.86f, h * 0.44f)
        }
        drawPath(
            path = path,
            color = ReelColors.PlaceholderWave,
            style = Stroke(width = w * 0.055f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}
