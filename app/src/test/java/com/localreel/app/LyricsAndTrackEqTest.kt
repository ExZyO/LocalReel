package com.localreel.app

import com.localreel.app.core.model.DspSettings
import com.localreel.app.feature.dsp.AutoEqDatabase
import com.localreel.app.feature.dsp.EqPresets
import com.localreel.app.feature.dsp.PerTrackEqStore
import com.localreel.app.feature.media.LyricsEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsAndTrackEqTest {

    @Test
    fun parsesMultiTimestampLrcWithOffsetAndKaraokeTags() {
        val raw = """
            [ti:Sample Song]
            [ar:Artist]
            [offset:500]
            [00:02.50]First <00:02.80>line
            [00:10.00][01:00.250]Chorus repeat
            [00:05.00]Second line
        """.trimIndent()

        val doc = LyricsEngine.parseLrc(raw, "Local .lrc")
        assertNotNull(doc)
        val parsed = requireNotNull(doc)
        assertTrue(parsed.isSynced)
        assertEquals(4, parsed.lines.size)
        assertEquals(2_000L, parsed.lines[0].timeMs)
        assertEquals("First line", parsed.lines[0].text)
        assertEquals(4_500L, parsed.lines[1].timeMs)
        assertEquals("Second line", parsed.lines[1].text)
        assertEquals(9_500L, parsed.lines[2].timeMs)
        assertEquals("Chorus repeat", parsed.lines[2].text)
        assertEquals(59_750L, parsed.lines[3].timeMs)

        assertEquals(-1, LyricsEngine.activeLineIndex(parsed.lines, 1_999L))
        assertEquals(0, LyricsEngine.activeLineIndex(parsed.lines, 2_000L))
        assertEquals(1, LyricsEngine.activeLineIndex(parsed.lines, 6_000L))
        assertEquals(3, LyricsEngine.activeLineIndex(parsed.lines, 90_000L))
    }

    @Test
    fun fallsBackToUnsyncedPlainLyricsAndSelectsBestLrcLibMatch() {
        val plain = LyricsEngine.parseLrc("Line one\nLine two", "Embedded")
        assertNotNull(plain)
        assertFalse(requireNotNull(plain).isSynced)
        assertEquals(2, plain.lines.size)

        assertEquals("The Neighbourhood - Sweater Weather", LyricsEngine.cleanQueryTitle("The_Neighbourhood - Sweater Weather (Official Video).mp4"))
        assertEquals("The Killers - Mr. Brightside", LyricsEngine.cleanQueryTitle("The Killers - Mr. Brightside (Official Music Video)"))

        val lrcLibJson = """
            [
              {"duration": 300.0, "syncedLyrics": "[00:01.00]Wrong duration"},
              {"duration": 240.0, "plainLyrics": "Plain only match"},
              {"duration": 242.0, "syncedLyrics": "[00:05.00]Synced match"}
            ]
        """.trimIndent()
        val chosen = LyricsEngine.selectBestLrcLibMatch(lrcLibJson, targetDurationMs = 240_000L)
        assertNotNull(chosen)
        assertTrue(requireNotNull(chosen).isSynced)
        assertEquals("Synced match", chosen.lines.first().text)

        assertNull(LyricsEngine.selectBestLrcLibMatch("""[{"duration": 240.0, "instrumental": true}]""", 240_000L))
    }

    @Test
    fun resolvesPerTrackEqOverrideAndFallsBackCleanly() {
        val base = DspSettings(eqEnabled = false, presetName = "Flat", bassBoost = 0.2f)
        val allPresets = EqPresets.BUILT_IN + AutoEqDatabase.PROFILES

        assertEquals(base, PerTrackEqStore.resolveEffectiveDsp(null, base, allPresets))
        assertEquals(base, PerTrackEqStore.resolveEffectiveDsp("Missing Preset", base, allPresets))

        val overridden = PerTrackEqStore.resolveEffectiveDsp("Sony WH-1000XM5 (AutoEQ)", base, allPresets)
        assertTrue(overridden.eqEnabled)
        assertEquals("Sony WH-1000XM5 (AutoEQ)", overridden.presetName)
        assertTrue(overridden.parametricMode)

        val map = mapOf("/storage/music/a.flac" to "Deep Bass", "yt://dQw4w9WgXcQ" to "Vocal Clarity")
        assertEquals(map, PerTrackEqStore.fromJson(PerTrackEqStore.toJson(map)))

        val toned = DspSettings(eqEnabled = true, bassBoost = 0.45f, trebleBoost = 0.30f, stereoExpand = 0.25f)
        val vocalPreset = requireNotNull(EqPresets.BUILT_IN.firstOrNull { it.name == "Vocal Clarity" })
        val afterVocal = EqPresets.applyPreset(toned, vocalPreset)
        assertEquals(0.45f, afterVocal.bassBoost, 0.001f)
        assertEquals(0.30f, afterVocal.trebleBoost, 0.001f)
        assertEquals(0.25f, afterVocal.stereoExpand, 0.001f)
    }
}
