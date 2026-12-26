package com.localreel.app.feature.dsp

import androidx.compose.runtime.Immutable
import com.localreel.app.core.model.DspSettings
import com.localreel.app.core.model.ParametricBand

@Immutable
data class EqPreset(
    val name: String,
    val bandsDb: List<Float> = List(10) { 0f },
    val parametric: Boolean = false,
    val preampDb: Float = 0f,
    val parametricBands: List<ParametricBand> = emptyList(),
    val bassBoost: Float = 0f,
    val trebleBoost: Float = 0f,
    val stereoExpand: Float = 0f,
    val category: String = "Built-in",
    val isUser: Boolean = false
)

object EqPresets {
    val FREQ_LABELS = listOf("32", "64", "125", "250", "500", "1K", "2K", "4K", "8K", "16K")
    val FREQ_HZ = floatArrayOf(32f, 64f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)

    val BAND_PALETTE = intArrayOf(
        -15649895, -15623885, -6710989, -7829368, -6750055,
        -7859968, -16772728, -15628237, -7829453, -8947849
    )

    val MOVIE_IMMERSION_BANDS = listOf(
        ParametricBand(0, 0, 90f, 0.80f, 0.0f, 0),
        ParametricBand(1, 0, 10000f, 0.60f, 0.0f, 0),
        ParametricBand(3, 0, 80f, 0.707f, 4.0f, -15649895),
        ParametricBand(3, 0, 150f, 0.707f, 2.0f, -15623885),
        ParametricBand(3, 0, 500f, 0.707f, -2.5f, -6710989),
        ParametricBand(3, 0, 1000f, 0.707f, 0.0f, -7829368),
        ParametricBand(3, 0, 2000f, 0.707f, 0.0f, -6750055),
        ParametricBand(3, 0, 4000f, 0.707f, 0.0f, -7859968),
        ParametricBand(3, 0, 6000f, 0.707f, 3.0f, -16772728),
        ParametricBand(3, 0, 8000f, 0.707f, 0.0f, -15628237),
        ParametricBand(3, 0, 12000f, 0.707f, 4.0f, -7829453),
        ParametricBand(3, 0, 16000f, 0.707f, 0.0f, -8947849)
    )

    val DEFAULT_PARAMETRIC_BANDS = listOf(
        ParametricBand(0, 0, 90f, 0.80f, 0f, -15649895),
        ParametricBand(1, 0, 10000f, 0.60f, 0f, -15628237),
        ParametricBand(3, 0, 80f, 0.707f, 0f, -15649895),
        ParametricBand(3, 0, 250f, 0.707f, 0f, -15623885),
        ParametricBand(3, 0, 1000f, 0.707f, 0f, -7829368),
        ParametricBand(3, 0, 4000f, 0.707f, 0f, -16772728),
        ParametricBand(3, 0, 12000f, 0.707f, 0f, -7829453)
    )

    val BUILT_IN = listOf(
        EqPreset("Flat", List(10) { 0f }),
        EqPreset("Movie Immersion", parametric = true, preampDb = 0f, parametricBands = MOVIE_IMMERSION_BANDS),
        EqPreset("Parametric Default", parametric = true, preampDb = 0f, parametricBands = DEFAULT_PARAMETRIC_BANDS),
        EqPreset("Vocal Clarity", listOf(-2.0f, -1.5f, 0.0f, 1.5f, 3.0f, 4.0f, 3.5f, 2.0f, 0.5f, 0.0f)),
        EqPreset("Deep Bass", listOf(6.0f, 5.0f, 3.5f, 1.5f, 0.0f, 0.0f, 0.5f, 1.0f, 1.5f, 1.0f), bassBoost = 0.35f),
        EqPreset("Studio Reference", listOf(1.0f, 0.5f, 0.0f, -0.5f, 0.0f, 0.5f, 1.0f, 1.5f, 1.0f, 0.5f)),
        EqPreset("Late Night", listOf(-3.0f, -2.0f, 0.0f, 2.0f, 3.5f, 3.5f, 2.5f, 1.0f, -1.0f, -2.0f))
    )

    fun applyPreset(current: DspSettings, preset: EqPreset): DspSettings {
        val applyExtras = preset.isUser || preset.name == "Flat" ||
            preset.bassBoost > 0f || preset.trebleBoost > 0f || preset.stereoExpand > 0f
        return current.copy(
            eqEnabled = preset.name != "Flat" || current.eqEnabled,
            parametricMode = preset.parametric,
            preampDb = preset.preampDb,
            presetName = preset.name,
            bandsDb = if (preset.parametric) current.bandsDb else preset.bandsDb,
            parametricBands = if (preset.parametric) preset.parametricBands else current.parametricBands,
            bassBoost = if (applyExtras) preset.bassBoost else current.bassBoost,
            trebleBoost = if (applyExtras) preset.trebleBoost else current.trebleBoost,
            stereoExpand = if (applyExtras) preset.stereoExpand else current.stereoExpand
        )
    }
}
