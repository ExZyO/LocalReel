package com.localreel.app

import com.localreel.app.feature.media.YouTubeStreamEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
