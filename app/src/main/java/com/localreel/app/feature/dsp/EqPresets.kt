package com.localreel.app.feature.dsp

import com.localreel.app.core.model.DspSettings

data class EqPreset(
    val name: String,
    val bandsDb: List<Float>,
    val bassBoost: Float = 0f,
    val trebleBoost: Float = 0f,
    val stereoExpand: Float = 0f,
    val category: String = "General"
)

object EqPresets {
    val FREQ_LABELS = listOf("32", "64", "125", "250", "500", "1K", "2K", "4K", "8K", "16K")
    val FREQ_HZ = floatArrayOf(32f, 64f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)

    val BUILT_IN = listOf(
        EqPreset("Flat", List(10) { 0f }),
        EqPreset("Cinema Immersion", listOf(4.0f, 3.0f, 1.5f, 0.0f, -0.5f, 1.0f, 2.5f, 3.0f, 2.0f, 1.5f), bassBoost = 0.2f, stereoExpand = 0.25f),
        EqPreset("Vocal Clarity", listOf(-2.0f, -1.5f, 0.0f, 1.5f, 3.0f, 4.0f, 3.5f, 2.0f, 0.5f, 0.0f)),
        EqPreset("Deep Bass", listOf(6.0f, 5.0f, 3.5f, 1.5f, 0.0f, 0.0f, 0.5f, 1.0f, 1.5f, 1.0f), bassBoost = 0.35f),
        EqPreset("Studio Reference", listOf(1.0f, 0.5f, 0.0f, -0.5f, 0.0f, 0.5f, 1.0f, 1.5f, 1.0f, 0.5f)),
        EqPreset("Late Night", listOf(-3.0f, -2.0f, 0.0f, 2.0f, 3.5f, 3.5f, 2.5f, 1.0f, -1.0f, -2.0f))
    )

    fun applyPreset(current: DspSettings, preset: EqPreset): DspSettings = current.copy(
        eqEnabled = preset.name != "Flat" || current.eqEnabled,
        presetName = preset.name,
        bandsDb = preset.bandsDb,
        bassBoost = preset.bassBoost,
        trebleBoost = preset.trebleBoost,
        stereoExpand = preset.stereoExpand
    )
}
