package com.localreel.app

import com.localreel.app.core.util.Formatters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormattersTest {

    @Test
    fun formatsDurationsAndExtensions() {
        assertEquals("0:05", Formatters.formatDuration(5_000L))
        assertEquals("1:05:09", Formatters.formatDuration(3_909_000L))
        assertEquals("clip", Formatters.stripExtension("clip.mp4"))
        assertTrue(Formatters.isAudioOnly("track.flac"))
        assertFalse(Formatters.isAudioOnly("movie.mkv"))
    }
}
