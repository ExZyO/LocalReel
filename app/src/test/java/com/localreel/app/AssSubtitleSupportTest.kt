package com.localreel.app

import androidx.media3.common.MimeTypes
import com.localreel.app.feature.player.AssSubtitleEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssSubtitleSupportTest {

    @Test
    fun detectsAssAndSsaFormatsWithoutFalsePositives() {
        assertTrue(AssSubtitleEngine.isAssSubtitleMime(MimeTypes.TEXT_SSA))
        assertTrue(AssSubtitleEngine.isAssSubtitleMime("text/x-ass"))
        assertFalse(AssSubtitleEngine.isAssSubtitleMime(MimeTypes.APPLICATION_SUBRIP))
        assertFalse(AssSubtitleEngine.isAssSubtitleMime(null))

        assertTrue(AssSubtitleEngine.isAssFileName("episode01.ASS"))
        assertTrue(AssSubtitleEngine.isAssFileName("sub.ssa"))
        assertFalse(AssSubtitleEngine.isAssFileName("sub.srt"))
    }

    @Test
    fun computesLetterboxedAndPillarboxedOverlayBoundsInFitMode() {
        // 16:9 video on 9:16 portrait screen (360 x 640 dp) -> letterboxed to 360 x 202.5 dp
        val portrait = AssSubtitleEngine.computeOverlayBounds(360f, 640f, 1920, 1080, fitInsideContainer = true)
        assertEquals(360f, portrait.widthDp, 0.1f)
        assertEquals(202.5f, portrait.heightDp, 0.1f)

        // 4:3 video on 20:9 landscape screen (800 x 360 dp) -> pillarboxed to 480 x 360 dp
        val landscape = AssSubtitleEngine.computeOverlayBounds(800f, 360f, 1440, 1080, fitInsideContainer = true)
        assertEquals(480f, landscape.widthDp, 0.1f)
        assertEquals(360f, landscape.heightDp, 0.1f)

        // Fill/Zoom mode uses full container bounds
        val fill = AssSubtitleEngine.computeOverlayBounds(360f, 640f, 1920, 1080, fitInsideContainer = false)
        assertEquals(360f, fill.widthDp, 0.1f)
        assertEquals(640f, fill.heightDp, 0.1f)
    }
}
