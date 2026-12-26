package com.localreel.app

import com.localreel.app.core.ui.formatTimeInput
import com.localreel.app.core.ui.parseTimeInputMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackRuleParserTest {

    @Test
    fun parsesSecondsMinutesAndHours() {
        assertEquals(15_000L, parseTimeInputMs("15"))
        assertEquals(90_000L, parseTimeInputMs("1:30"))
        assertEquals(3_725_000L, parseTimeInputMs("1:02:05"))
        assertEquals(12_500L, parseTimeInputMs("12.5"))
    }

    @Test
    fun rejectsMalformedTimeStrings() {
        assertNull(parseTimeInputMs(""))
        assertNull(parseTimeInputMs("-5"))
        assertNull(parseTimeInputMs("1:75"))
        assertNull(parseTimeInputMs("abc"))
        assertNull(parseTimeInputMs("Infinity"))
        assertNull(parseTimeInputMs("NaN"))
        assertNull(parseTimeInputMs("1:NaN"))
    }

    @Test
    fun formatsMillisRoundTrip() {
        assertEquals("0:15", formatTimeInput(15_000L))
        assertEquals("1:30", formatTimeInput(90_000L))
        assertEquals("1:02:05", formatTimeInput(3_725_000L))
    }
}
