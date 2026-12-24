package com.localreel.app

import com.localreel.app.feature.media.SponsorBlockClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SponsorBlockClientTest {

    @Test
    fun computesKAnonymity4CharSha256Prefix() {
        assertEquals("5f6b", SponsorBlockClient.sha256Prefix4("dQw4w9WgXcQ"))
    }

    @Test
    fun parsesAndFiltersOnlySkipSegmentsForTargetVideo() {
        val raw = """
            [
              {
                "videoID": "otherVideo1",
                "segments": [
                  {"UUID": "u0", "category": "sponsor", "actionType": "skip", "segment": [5.0, 20.0]}
                ]
              },
              {
                "videoID": "dQw4w9WgXcQ",
                "segments": [
                  {"UUID": "u2", "category": "outro", "actionType": "skip", "segment": [180.5, 205.0]},
                  {"UUID": "u_mute", "category": "sponsor", "actionType": "mute", "segment": [40.0, 50.0]},
                  {"UUID": "u_short", "category": "intro", "actionType": "skip", "segment": [1.0, 1.2]},
                  {"UUID": "u1", "category": "sponsor", "actionType": "skip", "segment": [12.0, 35.5]}
                ]
              }
            ]
        """.trimIndent()

        val segs = SponsorBlockClient.parseSkipSegmentsJson("dQw4w9WgXcQ", raw)
        assertEquals(2, segs.size)
        assertEquals("u1", segs[0].uuid)
        assertEquals(12_000L, segs[0].startMs)
        assertEquals(35_500L, segs[0].endMs)
        assertEquals("Sponsor", segs[0].label)
        assertEquals("u2", segs[1].uuid)
        assertEquals("Outro", segs[1].label)

        val skipped = HashSet<String>()
        assertNull(SponsorBlockClient.findActiveSegment(segs, 5_000L, skipped))
        val hit = SponsorBlockClient.findActiveSegment(segs, 15_000L, skipped)
        assertEquals("u1", hit?.uuid)

        skipped.add("u1")
        assertNull(SponsorBlockClient.findActiveSegment(segs, 15_000L, skipped))
    }
}
