package com.localreel.app

import com.localreel.app.feature.export.ClipPreviewWindow
import com.localreel.app.feature.export.clipPreviewEndFromMs
import com.localreel.app.feature.export.clipPreviewTimeoutMs
import com.localreel.app.feature.export.typedClipRangeError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ClipTypedTimesTest {
    @Test fun validRangePasses() {
        assertNull(typedClipRangeError(60_000L, 125_000L, 14_400_000L))
        assertNull(typedClipRangeError(0L, 500L, 14_400_000L))
        assertNull(typedClipRangeError(0L, 14_400_000L, 14_400_000L))
    }

    @Test fun invalidOrOutOfRangeRejected() {
        assertNotNull(typedClipRangeError(null, 125_000L, 14_400_000L))
        assertNotNull(typedClipRangeError(60_000L, null, 14_400_000L))
        assertNotNull(typedClipRangeError(60_000L, 60_400L, 14_400_000L))
        assertNotNull(typedClipRangeError(60_000L, 59_000L, 14_400_000L))
        assertNotNull(typedClipRangeError(0L, 14_400_001L, 14_400_000L))
        assertNotNull(typedClipRangeError(-1L, 125_000L, 14_400_000L))
        assertNotNull(typedClipRangeError(60_000L, -1L, 14_400_000L))
    }

    @Test fun orderCheckCanBeDeferredWhileTypingEnd() {
        assertNull(typedClipRangeError(600_000L, 6_000L, 14_400_000L, validateOrder = false))
        assertNotNull(typedClipRangeError(600_000L, 6_000L, 14_400_000L))
    }

    @Test fun previewTimeoutComesFromWindowLength() {
        assertEquals(245_000L, clipPreviewTimeoutMs(ClipPreviewWindow(60_000L, 120_000L, 1)))
        assertEquals(25_000L, clipPreviewTimeoutMs(ClipPreviewWindow(120_000L, 125_000L, 2)))
    }

    @Test fun previewEndStartsFiveSecondsBeforeEnd() {
        assertEquals(120_000L, clipPreviewEndFromMs(60_000L, 125_000L))
        assertEquals(60_000L, clipPreviewEndFromMs(60_000L, 63_000L))
    }
}
