package com.localreel.app.feature.dsp

import com.localreel.app.core.model.ParametricBand

/**
 * Equalizer APO / AutoEq / oratory1990 ParametricEQ.txt parser.
 * Supports Preamp + PK, LSC/LS, HSC/HS, LP/LPQ, HP/HPQ, BP filters (skips OFF bands).
 */
object AutoEqParser {

    private val PREAMP_REGEX = Regex("""(?i)^\s*Preamp:\s*([+-]?\d+(?:[.,]\d+)?)\s*dB""")
    private val FILTER_REGEX = Regex(
        """(?i)^\s*Filter\s+\d+:\s*(ON|OFF)\s+(PK|LSC|LS|HSC|HS|LPQ|LP|HPQ|HP|BP)\s+Fc\s+(\d+(?:[.,]\d+)?)\s*Hz(?:\s+Gain\s+([+-]?\d+(?:[.,]\d+)?)\s*dB)?(?:\s+Q\s+(\d+(?:[.,]\d+)?))?"""
    )

    fun looksLikeParametricEqTxt(text: String): Boolean =
        text.contains("Filter ", ignoreCase = true) && text.contains("Fc ", ignoreCase = true)

    fun parseParametricEqTxt(name: String, rawText: String, category: String = "AutoEQ"): EqPreset? {
        var preampDb = 0f
        val bands = ArrayList<ParametricBand>(12)
        val palette = EqPresets.BAND_PALETTE

        for (line in rawText.lineSequence()) {
            PREAMP_REGEX.find(line)?.let { m ->
                preampDb = m.groupValues[1].replace(',', '.').toFloatOrNull()?.coerceIn(-20f, 20f) ?: 0f
                continue
            }
            val m = FILTER_REGEX.find(line) ?: continue
            if (!m.groupValues[1].equals("ON", ignoreCase = true)) continue
            val type = when (m.groupValues[2].uppercase()) {
                "LSC", "LS" -> 0
                "HSC", "HS" -> 1
                "LP", "LPQ" -> 2
                "HP", "HPQ" -> 4
                "BP" -> 5
                else -> 3
            }
            val freq = m.groupValues[3].replace(',', '.').toFloatOrNull()?.coerceIn(15f, 22_000f) ?: continue
            val gain = m.groupValues[4].replace(',', '.').toFloatOrNull()?.coerceIn(-24f, 24f) ?: 0f
            val q = m.groupValues[5].replace(',', '.').toFloatOrNull()?.coerceIn(0.1f, 12f) ?: 0.707f
            bands += ParametricBand(
                type = type, channels = 0, frequency = freq, q = q, gain = gain,
                color = palette[bands.size % palette.size]
            )
        }
        if (bands.isEmpty()) return null
        val cleanName = name.substringBeforeLast('.').replace('_', ' ').trim().ifBlank { "Imported AutoEQ" }
        return EqPreset(
            name = cleanName,
            parametric = true,
            preampDb = preampDb,
            parametricBands = bands,
            category = category
        )
    }
}
