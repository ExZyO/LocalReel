package com.localreel.app

import com.localreel.app.core.model.DspSettings
import com.localreel.app.core.model.ParametricBand
import com.localreel.app.core.util.PowerampImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerampImporterTest {

    @Test
    fun parametricExportAndReimportRoundTripsAccurately() {
        val original = DspSettings(
            eqEnabled = true,
            parametricMode = true,
            preampDb = -3.5f,
            presetName = "WH-1000XM5 Oratory",
            parametricBands = listOf(
                ParametricBand(type = 0, channels = 0, frequency = 105f, q = 0.71f, gain = -2.4f),
                ParametricBand(type = 3, channels = 0, frequency = 3200f, q = 2.5f, gain = 4.2f)
            )
        )
        val json = PowerampImporter.exportDspToPowerampJson(original)
        val parsed = PowerampImporter.parsePowerampEqJson(json)

        assertEquals(1, parsed.size)
        val p = parsed.first()
        assertEquals("WH-1000XM5 Oratory", p.name)
        assertTrue(p.parametric)
        assertEquals(-3.5f, p.preampDb, 0.01f)
        assertEquals(2, p.parametricBands.size)
        assertEquals(105f, p.parametricBands[0].frequency, 0.1f)
        assertEquals(4.2f, p.parametricBands[1].gain, 0.01f)
    }

    @Test
    fun graphicTenBandJsonParsesAsGraphicPreset() {
        val raw = """
            [{
              "name": "Warm Bass",
              "preamp": -1.5,
              "parametric": false,
              "bands": [
                {"gain": 4.0}, {"gain": 3.0}, {"gain": 1.5}, {"gain": 0.0}, {"gain": 0.0},
                {"gain": 0.0}, {"gain": 1.0}, {"gain": 1.5}, {"gain": 2.0}, {"gain": 2.5}
              ]
            }]
        """.trimIndent()
        val parsed = PowerampImporter.parsePowerampEqJson(raw)
        assertEquals(1, parsed.size)
        assertFalse(parsed[0].parametric)
        assertEquals(10, parsed[0].bandsDb.size)
        assertEquals(4.0f, parsed[0].bandsDb[0], 0.01f)
        assertEquals(2.5f, parsed[0].bandsDb[9], 0.01f)
    }
}
