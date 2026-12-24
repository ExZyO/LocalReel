package com.localreel.app

import com.localreel.app.feature.cast.LocalCastHttpServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.HttpURLConnection
import java.net.URL

class CastStreamingTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun servesByteRangesHeadCorsAndBlocksInvalidTokensAndVaultFiles() {
        val payload = ByteArray(1024) { (it % 251).toByte() }
        val mediaFile = tempFolder.newFile("demo_clip.mp4").apply { writeBytes(payload) }
        val vaultFile = tempFolder.newFile("private.lrv").apply { writeBytes(payload) }

        val server = LocalCastHttpServer()
        try {
            assertNull("Encrypted .lrv vault files must never be hosted over LAN", server.hostFile(vaultFile, "127.0.0.1"))

            val urlStr = server.hostFile(mediaFile, "127.0.0.1")
            assertNotNull(urlStr)
            val url = URL(requireNotNull(urlStr))

            // 1. HEAD request: 200 OK, Accept-Ranges, CORS, exact Content-Length
            val headConn = (url.openConnection() as HttpURLConnection).apply { requestMethod = "HEAD" }
            assertEquals(200, headConn.responseCode)
            assertEquals("bytes", headConn.getHeaderField("Accept-Ranges"))
            assertEquals("*", headConn.getHeaderField("Access-Control-Allow-Origin"))
            assertEquals("1024", headConn.getHeaderField("Content-Length"))
            assertEquals("video/mp4", headConn.getHeaderField("Content-Type"))
            headConn.disconnect()

            // 2. Partial byte range GET: 206 Partial Content with exact slice
            val rangeConn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Range", "bytes=100-199")
            }
            assertEquals(206, rangeConn.responseCode)
            assertEquals("bytes 100-199/1024", rangeConn.getHeaderField("Content-Range"))
            assertArrayEquals(payload.copyOfRange(100, 200), rangeConn.inputStream.use { it.readBytes() })
            rangeConn.disconnect()

            // 3. Suffix range GET: last 50 bytes
            val suffixConn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Range", "bytes=-50")
            }
            assertEquals(206, suffixConn.responseCode)
            assertEquals("bytes 974-1023/1024", suffixConn.getHeaderField("Content-Range"))
            assertArrayEquals(payload.copyOfRange(974, 1024), suffixConn.inputStream.use { it.readBytes() })
            suffixConn.disconnect()

            // 4. Out-of-bounds range: 416 Range Not Satisfiable
            val badRange = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Range", "bytes=5000-")
            }
            assertEquals(416, badRange.responseCode)
            badRange.disconnect()

            // 5. Wrong token: 404 Not Found
            val badTokenUrl = URL("http://127.0.0.1:${server.boundPort}/cast/deadbeef/demo_clip.mp4")
            val badTokenConn = (badTokenUrl.openConnection() as HttpURLConnection).apply { requestMethod = "GET" }
            assertEquals(404, badTokenConn.responseCode)
            badTokenConn.disconnect()
        } finally {
            server.stop()
        }
    }

    @Test
    fun selectsLanIpv4OverTailscaleAndMapsCastMimeTypes() {
        val picked = LocalCastHttpServer.pickBestLanIpv4(
            listOf(
                "tun0" to "100.88.12.5",
                "rmnet_data0" to "10.120.4.8",
                "wlan0" to "192.168.1.42"
            )
        )
        assertEquals("192.168.1.42", picked)
        assertNull(LocalCastHttpServer.pickBestLanIpv4(listOf("tun0" to "100.64.0.1")))

        assertEquals("video/mp4", LocalCastHttpServer.guessCastMimeType("movie.mp4"))
        assertEquals("video/x-matroska", LocalCastHttpServer.guessCastMimeType("episode.mkv"))
        assertEquals("audio/flac", LocalCastHttpServer.guessCastMimeType("track.flac"))
        assertEquals("application/x-mpegURL", LocalCastHttpServer.guessCastMimeType("https://cdn.example/live.m3u8?t=1"))
        assertTrue(LocalCastHttpServer.parseByteRange("bytes=0-99", 500L)?.length == 100L)
    }
}
