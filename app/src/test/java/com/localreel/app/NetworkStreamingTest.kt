package com.localreel.app

import com.localreel.app.feature.network.NetworkMediaClient
import com.localreel.app.feature.network.NetworkProtocol
import com.localreel.app.feature.network.NetworkServer
import com.localreel.app.feature.network.NetworkServerStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkStreamingTest {

    @Test
    fun encodesAndParsesSmbAndWebDavPathsSafely() {
        val smb = NetworkServer(id = "nas01", name = "Home NAS", protocol = NetworkProtocol.SMB, host = "192.168.1.50", share = "Media")
        val encoded = NetworkServerStore.encodePath(smb, "Anime/Season 1/Episode 01 [1080p].mkv")
        assertTrue(NetworkServerStore.isNetworkPath(encoded))
        assertFalse(encoded.contains(" "))

        val parsed = NetworkServerStore.parsePath(encoded)
        assertNotNull(parsed)
        assertEquals(NetworkProtocol.SMB, parsed?.protocol)
        assertEquals("nas01", parsed?.serverId)
        assertEquals("Anime/Season 1/Episode 01 [1080p].mkv", parsed?.relativePath)
        assertNull(NetworkServerStore.parsePath("/storage/emulated/0/video.mp4"))
    }

    @Test
    fun parsesWebDavPropfindXmlAndSkipsSelfAndNonMedia() {
        val server = NetworkServer(
            id = "dav1", name = "Cloud DAV", protocol = NetworkProtocol.WEBDAV,
            host = "https://dav.example.com/remote.php/dav/files/user", username = "alice", password = "secret"
        )
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <D:multistatus xmlns:D="DAV:">
              <D:response>
                <D:href>/remote.php/dav/files/user/Videos/</D:href>
                <D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop></D:propstat>
              </D:response>
              <D:response>
                <D:href>/remote.php/dav/files/user/Videos/Movies/</D:href>
                <D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop></D:propstat>
              </D:response>
              <D:response>
                <D:href>/remote.php/dav/files/user/Videos/My%20Clip.mp4</D:href>
                <D:propstat><D:prop><D:resourcetype/><D:getcontentlength>10485760</D:getcontentlength></D:prop></D:propstat>
              </D:response>
              <D:response>
                <D:href>/remote.php/dav/files/user/Videos/readme.txt</D:href>
                <D:propstat><D:prop><D:resourcetype/><D:getcontentlength>42</D:getcontentlength></D:prop></D:propstat>
              </D:response>
            </D:multistatus>
        """.trimIndent()

        val url = NetworkMediaClient.buildWebDavUrl(server, "Videos")
        assertEquals("https://dav.example.com/remote.php/dav/files/user/Videos", url)
        assertTrue(NetworkMediaClient.buildBasicAuthHeader(server)?.startsWith("Basic ") == true)

        val listing = NetworkMediaClient.parseWebDavPropfind(server, "Videos", "$url/", xml)
        assertEquals(1, listing.folders.size)
        assertEquals("Movies", listing.folders[0].name)
        assertEquals("Videos/Movies", listing.folders[0].relativePath)

        assertEquals(1, listing.videos.size)
        assertEquals("My Clip", listing.videos[0].displayName)
        assertEquals(10_485_760L, listing.videos[0].sizeBytes)
        assertTrue(NetworkServerStore.isNetworkPath(listing.videos[0].path))
    }

    @Test
    fun roundTripsServerJsonSerialization() {
        val list = listOf(
            NetworkServer(id = "s1", name = "NAS", protocol = NetworkProtocol.SMB, host = "192.168.1.2", port = 445, share = "Videos", username = "u", password = "p"),
            NetworkServer(id = "d1", name = "DAV", protocol = NetworkProtocol.WEBDAV, host = "https://example.com/dav")
        )
        val restored = NetworkServerStore.fromJson(NetworkServerStore.toJson(list))
        assertEquals(list, restored)
    }

    @Test
    fun rejectsTraversalSegmentsAndHonorsExplicitWebDavPort() {
        assertNull(NetworkServerStore.parsePath("net://smb/nas01/..%2Fsecret.mkv"))
        assertNull(NetworkServerStore.parsePath("net://webdav/dav1/a/../../etc/passwd"))
        assertNull(NetworkServerStore.parsePath("net://smb/nas01/foo\\bar.mp4"))

        val customPortServer = NetworkServer(
            id = "dav2", name = "Custom Port DAV", protocol = NetworkProtocol.WEBDAV,
            host = "https://nas.local/webdav", port = 8443
        )
        assertEquals("https://nas.local:8443/webdav/Clips", NetworkMediaClient.buildWebDavUrl(customPortServer, "Clips"))
    }
}
