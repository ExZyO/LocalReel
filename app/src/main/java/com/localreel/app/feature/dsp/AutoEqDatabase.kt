package com.localreel.app.feature.dsp

import com.localreel.app.core.model.AudioRouteType
import com.localreel.app.core.model.DspSettings
import com.localreel.app.core.model.ParametricBand

/**
 * Curated Harman-target AutoEQ headphone, earbud, IEM & speaker profiles,
 * featuring true parametric PEQ curves (LSC/HSC/PK + exact Fc, Q, Preamp) for popular models
 * and automatic output-device matching for Poweramp-style per-output EQ switching.
 */
object AutoEqDatabase {
    private val BRAND_PREFIXES = listOf(
        "sony ", "apple ", "samsung ", "steelseries ", "bose ", "sennheiser ",
        "audio technica ", "beyerdynamic ", "moondrop ", "truthear ", "7hz ",
        "koss ", "nothing ", "google ", "hyperx "
    )
    private val GENERIC_NAMES = setOf("", "bluetooth audio", "wired headphones", "usb audio dac", "phone speaker")

    private fun peq(name: String, preampDb: Float, category: String, vararg filters: ParametricBand): EqPreset =
        EqPreset(name = name, parametric = true, preampDb = preampDb, parametricBands = filters.toList(), category = category)

    private fun ls(fc: Float, gain: Float, q: Float = 0.71f) = ParametricBand(0, 0, fc, q, gain, EqPresets.BAND_PALETTE[0])
    private fun hs(fc: Float, gain: Float, q: Float = 0.71f) = ParametricBand(1, 0, fc, q, gain, EqPresets.BAND_PALETTE[8])
    private fun pk(fc: Float, gain: Float, q: Float, c: Int = 3) = ParametricBand(3, 0, fc, q, gain, EqPresets.BAND_PALETTE[c % EqPresets.BAND_PALETTE.size])

    val PROFILES: List<EqPreset> = listOf(
        peq("Sony WH-1000XM5 (AutoEQ)", -4.6f, "Over-Ear",
            ls(105f, -1.8f, 0.71f), pk(130f, -4.6f, 0.75f, 2), pk(320f, -1.5f, 1.4f, 3),
            pk(1150f, 1.8f, 1.2f, 5), pk(2700f, 3.8f, 1.6f, 6), pk(4300f, 2.2f, 2.4f, 7),
            pk(7800f, -2.5f, 3.0f, 8), hs(10000f, 1.8f, 0.71f)),
        peq("Sony WH-1000XM4 (AutoEQ)", -5.2f, "Over-Ear",
            ls(105f, -2.5f, 0.71f), pk(140f, -5.2f, 0.70f, 2), pk(350f, -2.0f, 1.3f, 3),
            pk(1250f, 1.8f, 1.2f, 5), pk(2900f, 4.5f, 1.6f, 6), pk(6400f, -1.8f, 2.8f, 7),
            hs(10000f, 2.2f, 0.71f)),
        peq("Sony WF-1000XM5 (AutoEQ)", -3.4f, "TWS",
            ls(105f, -1.2f, 0.71f), pk(180f, -2.2f, 0.90f, 2), pk(1800f, 1.4f, 1.5f, 5),
            pk(4200f, 3.0f, 1.8f, 7), pk(8500f, 1.6f, 2.2f, 8), hs(11000f, 0.8f, 0.71f)),
        peq("SteelSeries Arctis Nova Pro (AutoEQ)", -3.8f, "Gaming",
            ls(105f, 1.6f, 0.71f), pk(210f, -2.4f, 1.1f, 2), pk(1400f, 1.8f, 1.4f, 5),
            pk(2600f, 3.2f, 1.8f, 6), pk(7400f, -2.2f, 3.2f, 8), hs(10500f, 1.2f, 0.71f)),
        peq("Apple AirPods Pro 2 (AutoEQ)", -2.2f, "TWS",
            ls(105f, 0.8f, 0.71f), pk(240f, -1.2f, 1.1f, 2), pk(2200f, 1.6f, 1.6f, 6),
            pk(6200f, -1.4f, 3.0f, 7), hs(10000f, 1.2f, 0.71f)),
        peq("Samsung Galaxy Buds2 Pro (AutoEQ)", -2.0f, "TWS",
            ls(105f, -0.8f, 0.71f), pk(170f, -1.0f, 1.0f, 2), pk(1100f, 0.8f, 1.4f, 5),
            pk(5200f, -2.2f, 2.6f, 7), pk(8200f, -2.6f, 3.4f, 8), hs(11000f, 1.0f, 0.71f)),
        peq("Samsung Galaxy Buds3 Pro (AutoEQ)", -2.4f, "TWS",
            ls(105f, -1.4f, 0.71f), pk(160f, -1.6f, 0.90f, 2), pk(1200f, 1.2f, 1.4f, 5),
            pk(5600f, -1.8f, 2.8f, 7), pk(8400f, -2.0f, 3.2f, 8), hs(10500f, 1.0f, 0.71f)),
        peq("Bose QuietComfort Ultra (AutoEQ)", -3.2f, "Over-Ear",
            ls(105f, -1.6f, 0.71f), pk(150f, -3.2f, 0.85f, 2), pk(1200f, 1.4f, 1.3f, 5),
            pk(2600f, 2.4f, 1.7f, 6), pk(7600f, -1.8f, 3.0f, 8), hs(10000f, 1.6f, 0.71f)),
        peq("Sennheiser Momentum 4 (AutoEQ)", -3.6f, "Over-Ear",
            ls(105f, -2.2f, 0.71f), pk(150f, -3.6f, 0.80f, 2), pk(1300f, 1.4f, 1.3f, 5),
            pk(2800f, 2.8f, 1.6f, 6), pk(5600f, 1.6f, 2.4f, 7), hs(10000f, 1.2f, 0.71f)),
        peq("Sennheiser HD 600 (AutoEQ)", -5.8f, "Audiophile",
            ls(105f, 5.5f, 0.71f), pk(195f, -1.4f, 1.1f, 2), pk(3350f, -1.8f, 2.2f, 6),
            pk(5400f, 1.6f, 2.8f, 7), hs(10000f, 1.8f, 0.71f)),
        peq("Sennheiser HD 650 / 6XX (AutoEQ)", -5.4f, "Audiophile",
            ls(105f, 5.2f, 0.71f), pk(200f, -1.8f, 1.0f, 2), pk(3200f, 1.2f, 1.8f, 6),
            pk(6200f, 1.8f, 2.4f, 7), hs(10000f, 2.2f, 0.71f)),
        peq("Beyerdynamic DT 770 Pro (AutoEQ)", -4.2f, "Studio",
            ls(105f, 1.8f, 0.71f), pk(215f, 2.6f, 2.0f, 3), pk(3900f, 3.4f, 2.4f, 6),
            pk(6100f, -3.2f, 3.5f, 7), pk(8400f, -5.8f, 3.8f, 8), hs(11000f, -1.2f, 0.71f)),
        peq("Moondrop Chu II (AutoEQ)", -1.6f, "IEM",
            ls(105f, 0.5f, 0.71f), pk(220f, -0.8f, 1.1f, 2), pk(1100f, 0.8f, 1.5f, 5),
            pk(5800f, -1.4f, 3.0f, 7), hs(11000f, 1.0f, 0.71f)),

        EqPreset("SteelSeries Arctis Nova 7 (AutoEQ)", listOf(1.0f, 0.0f, -2.0f, -2.5f, 0.5f, 1.5f, 2.0f, 0.5f, -2.0f, 0.5f), preampDb = -2.0f, category = "Gaming"),
        EqPreset("Apple AirPods Max (AutoEQ)", listOf(-0.5f, -1.0f, -1.5f, -0.5f, 0.5f, 1.0f, 2.5f, 3.5f, 1.5f, 1.0f), preampDb = -3.5f, category = "Over-Ear"),
        EqPreset("Sennheiser HD 560S (AutoEQ)", listOf(4.0f, 2.5f, 0.5f, -0.5f, 0.0f, 0.0f, -0.5f, -2.0f, -1.0f, 0.5f), preampDb = -4.0f, category = "Audiophile"),
        EqPreset("Audio-Technica ATH-M50x (AutoEQ)", listOf(0.5f, -1.5f, -2.5f, -1.0f, 1.0f, 0.5f, 1.5f, -1.0f, -2.0f, 1.0f), preampDb = -1.5f, category = "Studio"),
        EqPreset("Beyerdynamic DT 990 Pro (AutoEQ)", listOf(4.0f, 1.5f, -2.0f, -1.5f, 0.5f, 1.0f, 1.5f, -1.0f, -5.5f, -2.0f), preampDb = -4.0f, category = "Studio"),
        EqPreset("Truthear Hexa (AutoEQ)", listOf(2.5f, 1.5f, 0.5f, 0.0f, 0.0f, 0.5f, 0.0f, -0.5f, -1.0f, 0.5f), preampDb = -2.5f, category = "IEM"),
        EqPreset("Nothing Ear (2024) (AutoEQ)", listOf(-1.0f, -1.5f, -1.5f, -0.5f, 0.5f, 1.0f, 0.5f, -1.0f, -1.5f, 0.5f), preampDb = -1.0f, category = "TWS"),
        EqPreset("Google Pixel Buds Pro 2 (AutoEQ)", listOf(0.0f, -0.5f, -1.0f, -0.5f, 0.5f, 1.0f, 1.5f, 0.5f, -1.0f, 1.0f), preampDb = -1.5f, category = "TWS"),
        EqPreset("Phone Speaker Clarity", listOf(-4.0f, -2.0f, 1.5f, 2.0f, 1.0f, 1.5f, 2.5f, 2.0f, 1.0f, -1.0f), preampDb = -2.5f, category = "Speaker"),
        EqPreset("Phone Speaker Cinema", listOf(-2.0f, 0.5f, 2.5f, 1.5f, 0.0f, 1.0f, 2.0f, 2.5f, 1.5f, 0.0f), preampDb = -2.5f, stereoExpand = 0.3f, category = "Speaker")
    )

    fun deviceSlug(deviceName: String): String {
        val cleaned = normalize(deviceName)
        return if (cleaned in GENERIC_NAMES) "" else cleaned.replace(" ", "")
    }

    /** Matches a connected Bluetooth/USB/Wired device name to its AutoEQ preset; returns null for Phone Speaker (defaults Flat). */
    fun matchForRoute(route: AudioRouteType, deviceName: String): EqPreset? {
        if (route == AudioRouteType.SPEAKER) return null
        val devNorm = normalize(deviceName)
        if (devNorm in GENERIC_NAMES) return null
        val devCompact = devNorm.replace(" ", "")

        var best: EqPreset? = null
        var bestScore = 0
        for (p in PROFILES) {
            if (p.category == "Speaker") continue
            val candidates = candidateKeys(p.name)
            for (cand in candidates) {
                val matched = devCompact == cand || (cand.length >= 4 && devCompact.contains(cand))
                if (matched && cand.length > bestScore) {
                    bestScore = cand.length
                    best = p
                }
            }
        }
        return best
    }

    private fun candidateKeys(profileName: String): List<String> {
        val cleaned = profileName.replace("(AutoEQ)", "", ignoreCase = true)
            .replace(Regex("\\(\\d{4}\\)"), "")
            .trim()
        val fullNorm = normalize(cleaned)
        val modelNorm = BRAND_PREFIXES.firstOrNull { fullNorm.startsWith(it) }?.let { fullNorm.removePrefix(it) } ?: fullNorm
        val out = LinkedHashSet<String>()
        out += fullNorm.replace(" ", "")
        out += modelNorm.replace(" ", "")
        if ('/' in cleaned) {
            val parts = cleaned.split('/').map { it.trim() }.filter { it.isNotEmpty() }
            val firstNorm = normalize(parts.first())
            val firstModel = BRAND_PREFIXES.firstOrNull { firstNorm.startsWith(it) }?.let { firstNorm.removePrefix(it) } ?: firstNorm
            out += firstNorm.replace(" ", "")
            out += firstModel.replace(" ", "")
            val prefixTokens = firstModel.split(" ").dropLast(1).joinToString(" ")
            for (extra in parts.drop(1)) {
                val eNorm = normalize(extra)
                out += eNorm.replace(" ", "")
                if (prefixTokens.isNotBlank()) out += normalize("$prefixTokens $extra").replace(" ", "")
            }
        }
        if (modelNorm == "airpods pro 2") out += "airpodspro"
        if (fullNorm == "nothing ear") out += "nothingear"
        return out.filter { it.isNotEmpty() }
    }

    /** Applies an auto-matched preset with safe negative preamp headroom so positive boosts don't clip. */
    fun toDefaultDsp(preset: EqPreset): DspSettings {
        val applied = EqPresets.applyPreset(DspSettings(), preset)
        val peakBoost = if (preset.parametric) {
            preset.parametricBands.maxOfOrNull { it.gain }?.coerceAtLeast(0f) ?: 0f
        } else {
            preset.bandsDb.maxOrNull()?.coerceAtLeast(0f) ?: 0f
        }
        val safePreamp = if (preset.preampDb == 0f && peakBoost > 0f) -peakBoost else preset.preampDb
        return applied.copy(eqEnabled = true, preampDb = safePreamp)
    }

    private fun normalize(raw: String): String = raw.lowercase()
        .replace("(autoeq)", "")
        .replace(Regex("^le[_\\s-]+"), "")
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()
}
