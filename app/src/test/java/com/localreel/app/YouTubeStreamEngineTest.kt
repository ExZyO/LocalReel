package com.localreel.app

import com.localreel.app.feature.media.AudioCandidate
import com.localreel.app.feature.media.VideoCandidate
import com.localreel.app.feature.media.YouTubeStreamEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeStreamEngineTest {

    @Test
    fun extractsPlaylistAndVideoIds() {
        assertEquals("PL1234567890abcdef", YouTubeStreamEngine.extractPlaylistId("https://www.youtube.com/playlist?list=PL1234567890abcdef"))
        assertEquals("PL1234567890abcdef", YouTubeStreamEngine.extractPlaylistId("https://youtube.com/watch?v=dQw4w9WgXcQ&list=PL1234567890abcdef"))
        assertEquals("dQw4w9WgXcQ", YouTubeStreamEngine.extractVideoId("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YouTubeStreamEngine.extractVideoId("https://www.youtube.com/shorts/dQw4w9WgXcQ"))
        assertNull(YouTubeStreamEngine.extractVideoId("https://example.com/not-youtube"))
    }

    @Test
    fun encodesAndDetectsAudioOnlyPaths() {
        val vidPath = YouTubeStreamEngine.encodePath("dQw4w9WgXcQ", audioOnly = false)
        val audPath = YouTubeStreamEngine.encodePath("dQw4w9WgXcQ", audioOnly = true)
        assertTrue(YouTubeStreamEngine.isYouTubePath(vidPath))
        assertTrue(YouTubeStreamEngine.isYouTubePath(audPath))
        assertFalse(YouTubeStreamEngine.isYouTubeAudioOnlyPath(vidPath))
        assertTrue(YouTubeStreamEngine.isYouTubeAudioOnlyPath(audPath))
        assertEquals("dQw4w9WgXcQ", YouTubeStreamEngine.extractVideoId(audPath))
    }

    @Test
    fun selectsBest1080pAdaptiveAudioOnlyAndHlsFallback() {
        val videoOnly = listOf(
            VideoCandidate("https://cdn.example/v2160.webm", 2160, "video/webm", 12_000_000),
            VideoCandidate("https://cdn.example/v1080.mp4", 1080, "video/mp4", 4_000_000),
            VideoCandidate("https://cdn.example/v1080.webm", 1080, "video/webm", 3_500_000),
            VideoCandidate("https://cdn.example/v720.mp4", 720, "video/mp4", 2_000_000)
        )
        val audios = listOf(
            AudioCandidate("https://cdn.example/a128.m4a", "audio/mp4", 128_000),
            AudioCandidate("https://cdn.example/a160.webm", "audio/webm", 160_000)
        )

        val vid = YouTubeStreamEngine.selectBestStreams(
            videoOnly = videoOnly, muxed = emptyList(), audios = audios, hlsUrl = null,
            audioOnly = false, title = "Demo Clip", channel = "DemoCh", durationMs = 125_000L
        )
        assertNotNull(vid)
        assertEquals("https://cdn.example/v1080.mp4", vid?.videoUrl)
        assertEquals("https://cdn.example/a160.webm", vid?.audioUrl)
        assertEquals(125_000L, vid?.durationMs)

        val aud = YouTubeStreamEngine.selectBestStreams(
            videoOnly = videoOnly, muxed = emptyList(), audios = audios, hlsUrl = null,
            audioOnly = true, title = "Demo Clip", channel = "DemoCh", durationMs = 125_000L
        )
        assertNotNull(aud)
        assertNull(aud?.videoUrl)
        assertEquals("https://cdn.example/a160.webm", aud?.audioUrl)

        val hls = YouTubeStreamEngine.selectBestStreams(
            videoOnly = emptyList(), muxed = emptyList(), audios = emptyList(), hlsUrl = "https://cdn.example/live.m3u8",
            audioOnly = false, title = "Live", channel = "Ch", durationMs = 0L
        )
        assertEquals("https://cdn.example/live.m3u8", hls?.hlsManifestUrl)
    }
}
