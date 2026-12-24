package com.localreel.app

import com.localreel.app.feature.media.YouTubeStreamEngine
import org.json.JSONObject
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
    fun parsesAdaptiveAndHlsInnerTubeResponses() {
        val adaptiveJson = JSONObject(
            """
            {
              "videoDetails": {"title": "Demo Clip", "author": "DemoCh", "lengthSeconds": "125"},
              "streamingData": {
                "adaptiveFormats": [
                  {"mimeType": "video/mp4; codecs=\"avc1.640028\"", "height": 1080, "url": "https://cdn.example/v1080.mp4"},
                  {"mimeType": "video/mp4; codecs=\"avc1.4d401f\"", "height": 720, "url": "https://cdn.example/v720.mp4"},
                  {"mimeType": "audio/webm; codecs=\"opus\"", "bitrate": 160000, "url": "https://cdn.example/a160.webm"}
                ]
              }
            }
            """.trimIndent()
        )
        val vid = YouTubeStreamEngine.parsePlayerResponse(adaptiveJson, audioOnly = false, userAgent = "TestUA")
        assertNotNull(vid)
        assertEquals("https://cdn.example/v1080.mp4", vid?.videoUrl)
        assertEquals("https://cdn.example/a160.webm", vid?.audioUrl)
        assertEquals("TestUA", vid?.userAgent)
        assertEquals(125_000L, vid?.durationMs)

        val aud = YouTubeStreamEngine.parsePlayerResponse(adaptiveJson, audioOnly = true, userAgent = "TestUA")
        assertNotNull(aud)
        assertNull(aud?.videoUrl)
        assertEquals("https://cdn.example/a160.webm", aud?.audioUrl)

        val hlsOnlyJson = JSONObject("""{"streamingData": {"hlsManifestUrl": "https://cdn.example/live.m3u8"}}""")
        val hls = YouTubeStreamEngine.parsePlayerResponse(hlsOnlyJson, audioOnly = false, userAgent = "iOSUA")
        assertEquals("https://cdn.example/live.m3u8", hls?.hlsManifestUrl)
    }

    @Test
    fun recursivelyExtractsPlaylistItemsAndContinuationToken() {
        val browseJson = JSONObject(
            """
            {
              "contents": [
                {"playlistVideoRenderer": {"videoId": "dQw4w9WgXcQ", "title": {"runs": [{"text": "Track One"}]}, "shortBylineText": {"simpleText": "Artist A"}, "lengthSeconds": "212"}},
                {"continuationItemRenderer": {"continuationEndpoint": {"continuationCommand": {"token": "NEXT_PAGE_TOKEN_42"}}}}
              ]
            }
            """.trimIndent()
        )
        val out = mutableListOf<com.localreel.app.core.model.VideoItem>()
        val seen = mutableSetOf<String>()
        val token = YouTubeStreamEngine.extractPlaylistRenderers(browseJson, out, seen, audioOnly = false)
        assertEquals(1, out.size)
        assertEquals("Track One", out[0].displayName)
        assertEquals(212_000L, out[0].durationMs)
        assertEquals("NEXT_PAGE_TOKEN_42", token)
    }
    @Test
    fun extractsLockupViewModelPlaylistItems() {
        val browseJson = JSONObject(
            """
            {"contents": [{"lockupViewModel": {
              "contentId": "4spsEDVUzdk", "contentType": "LOCKUP_CONTENT_TYPE_VIDEO",
              "contentImage": {"thumbnailViewModel": {"overlays": [
                {"thumbnailBottomOverlayViewModel": {"badges": [
                  {"thumbnailBadgeViewModel": {"text": "1:05"}}
                ]}}
              ]}},
              "metadata": {"lockupMetadataViewModel": {
                "title": {"content": "Episode One"},
                "metadata": {"contentMetadataViewModel": {"metadataRows": [
                  {"metadataParts": [{"text": {"content": "Teppei"}}]}
                ]}}
              }}
            }}]}
            """.trimIndent()
        )
        val out = mutableListOf<com.localreel.app.core.model.VideoItem>()
        YouTubeStreamEngine.extractPlaylistRenderers(browseJson, out, mutableSetOf(), audioOnly = true)
        assertEquals(1, out.size)
        assertEquals("Episode One", out[0].displayName)
        assertEquals("Teppei", out[0].parentName)
        assertEquals(65_000L, out[0].durationMs)
        assertTrue(out[0].path.startsWith("yta://"))
    }
}
