package com.localreel.app.feature.dsp

/**
 * Curated 10-band Harman-target AutoEQ headphone, earbud, IEM & speaker compensation profiles.
 * Bands: [32, 64, 125, 250, 500, 1K, 2K, 4K, 8K, 16K] Hz in dB.
 */
object AutoEqDatabase {
    val PROFILES: List<EqPreset> = listOf(
        EqPreset("Sony WH-1000XM5 (AutoEQ)", listOf(-1.5f, -3.5f, -4.5f, -2.5f, 0.5f, 1.5f, 2.0f, 1.0f, -0.5f, 1.5f), category = "Over-Ear"),
        EqPreset("Sony WH-1000XM4 (AutoEQ)", listOf(-2.0f, -4.0f, -5.0f, -3.0f, 0.5f, 1.5f, 2.5f, 1.5f, 0.0f, 2.0f), category = "Over-Ear"),
        EqPreset("Sony WF-1000XM5 (AutoEQ)", listOf(-1.0f, -1.5f, -2.0f, -1.0f, 0.5f, 0.5f, 1.5f, 2.5f, 1.5f, 0.5f), category = "TWS"),
        EqPreset("SteelSeries Arctis Nova Pro (AutoEQ)", listOf(1.5f, 0.5f, -1.5f, -2.0f, 0.0f, 1.5f, 2.5f, 1.0f, -1.5f, 1.0f), category = "Gaming"),
        EqPreset("SteelSeries Arctis Nova 7 (AutoEQ)", listOf(1.0f, 0.0f, -2.0f, -2.5f, 0.5f, 1.5f, 2.0f, 0.5f, -2.0f, 0.5f), category = "Gaming"),
        EqPreset("Apple AirPods Pro 2 (AutoEQ)", listOf(1.0f, 0.5f, -0.5f, -1.0f, 0.0f, 0.5f, 1.0f, 0.5f, -0.5f, 1.0f), category = "TWS"),
        EqPreset("Apple AirPods Max (AutoEQ)", listOf(-0.5f, -1.0f, -1.5f, -0.5f, 0.5f, 1.0f, 2.5f, 3.5f, 1.5f, 1.0f), category = "Over-Ear"),
        EqPreset("Samsung Galaxy Buds2 Pro (AutoEQ)", listOf(-0.5f, -0.5f, -1.0f, -0.5f, 0.5f, 0.5f, 0.0f, -1.5f, -2.0f, 0.5f), category = "TWS"),
        EqPreset("Samsung Galaxy Buds3 Pro (AutoEQ)", listOf(-1.0f, -1.5f, -1.5f, -0.5f, 0.5f, 1.0f, 0.5f, -1.0f, -1.5f, 0.5f), category = "TWS"),
        EqPreset("Bose QuietComfort Ultra (AutoEQ)", listOf(-1.5f, -2.5f, -3.0f, -1.5f, 0.5f, 1.0f, 1.5f, 0.5f, -1.0f, 1.5f), category = "Over-Ear"),
        EqPreset("Sennheiser Momentum 4 (AutoEQ)", listOf(-2.0f, -3.0f, -3.5f, -2.0f, 0.5f, 1.0f, 2.0f, 1.5f, 0.0f, 1.0f), category = "Over-Ear"),
        EqPreset("Sennheiser HD 600 (AutoEQ)", listOf(5.5f, 3.5f, 0.5f, -1.0f, -0.5f, 0.0f, -0.5f, -1.0f, 0.5f, 1.5f), category = "Audiophile"),
        EqPreset("Sennheiser HD 650 / 6XX (AutoEQ)", listOf(5.0f, 3.0f, 0.0f, -1.5f, -0.5f, 0.0f, 0.5f, 1.0f, 1.5f, 2.0f), category = "Audiophile"),
        EqPreset("Sennheiser HD 560S (AutoEQ)", listOf(4.0f, 2.5f, 0.5f, -0.5f, 0.0f, 0.0f, -0.5f, -2.0f, -1.0f, 0.5f), category = "Audiophile"),
        EqPreset("Audio-Technica ATH-M50x (AutoEQ)", listOf(0.5f, -1.5f, -2.5f, -1.0f, 1.0f, 0.5f, 1.5f, -1.0f, -2.0f, 1.0f), category = "Studio"),
        EqPreset("Beyerdynamic DT 770 Pro (AutoEQ)", listOf(2.0f, 0.5f, -1.5f, 1.0f, 1.5f, 0.0f, 1.5f, -1.5f, -4.5f, -1.0f), category = "Studio"),
        EqPreset("Beyerdynamic DT 990 Pro (AutoEQ)", listOf(4.0f, 1.5f, -2.0f, -1.5f, 0.5f, 1.0f, 1.5f, -1.0f, -5.5f, -2.0f), category = "Studio"),
        EqPreset("Moondrop Chu II (AutoEQ)", listOf(0.5f, 0.0f, -0.5f, -0.5f, 0.5f, 0.5f, 0.0f, -0.5f, -1.0f, 1.0f), category = "IEM"),
        EqPreset("Moondrop Aria (AutoEQ)", listOf(0.5f, 0.0f, -1.0f, -0.5f, 0.5f, 0.5f, 0.0f, 0.5f, -1.0f, 1.0f), category = "IEM"),
        EqPreset("Truthear Hexa (AutoEQ)", listOf(2.5f, 1.5f, 0.5f, 0.0f, 0.0f, 0.5f, 0.0f, -0.5f, -1.0f, 0.5f), category = "IEM"),
        EqPreset("Truthear x Crinacle Zero (AutoEQ)", listOf(-0.5f, -0.5f, 0.5f, 1.0f, 0.5f, 0.0f, -1.0f, -1.0f, 0.5f, 1.0f), category = "IEM"),
        EqPreset("7Hz Salnotes Zero (AutoEQ)", listOf(2.5f, 1.5f, 0.5f, 0.0f, 0.0f, 0.5f, 0.0f, -1.0f, -1.5f, 0.5f), category = "IEM"),
        EqPreset("Koss Porta Pro (AutoEQ)", listOf(3.0f, 0.5f, -3.0f, -3.5f, -1.0f, 0.5f, 2.5f, 3.0f, 2.0f, 2.5f), category = "On-Ear"),
        EqPreset("Nothing Ear (2024) (AutoEQ)", listOf(-1.0f, -1.5f, -1.5f, -0.5f, 0.5f, 1.0f, 0.5f, -1.0f, -1.5f, 0.5f), category = "TWS"),
        EqPreset("Google Pixel Buds Pro 2 (AutoEQ)", listOf(0.0f, -0.5f, -1.0f, -0.5f, 0.5f, 1.0f, 1.5f, 0.5f, -1.0f, 1.0f), category = "TWS"),
        EqPreset("HyperX Cloud II (AutoEQ)", listOf(1.0f, -0.5f, -1.5f, -1.0f, 1.0f, 0.5f, 2.0f, -1.5f, -2.5f, 1.0f), category = "Gaming"),
        EqPreset("Phone Speaker Clarity", listOf(-4.0f, -2.0f, 1.5f, 2.0f, 1.0f, 1.5f, 2.5f, 2.0f, 1.0f, -1.0f), category = "Speaker"),
        EqPreset("Phone Speaker Cinema", listOf(-2.0f, 0.5f, 2.5f, 1.5f, 0.0f, 1.0f, 2.0f, 2.5f, 1.5f, 0.0f), stereoExpand = 0.3f, category = "Speaker")
    )
}
