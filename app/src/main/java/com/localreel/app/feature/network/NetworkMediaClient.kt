package com.localreel.app.feature.network

import android.util.LruCache
import androidx.compose.runtime.Immutable
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.protocol.commons.EnumWithValue
import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.auth.NtlmAuthenticator
import com.hierynomus.smbj.share.DiskShare
import com.localreel.app.core.model.VideoItem
import com.localreel.app.feature.media.StorageAnalyzer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

@Immutable
data class NetworkFolderEntry(val name: String, val relativePath: String, val lastModified: Long = 0L)

@Immutable
data class NetworkDirectoryListing(
    val currentPath: String,
    val folders: List<NetworkFolderEntry>,
    val videos: List<VideoItem>
)

class WebDavRateLimitException(val retryAfterSec: Int) :
    IllegalStateException("WebDAV HTTP 429: rate limit reached — wait ${retryAfterSec}s and retry")

/**
 * SMB2/SMB3 (via SMBJ 0.15.0 + BouncyCastle) and WebDAV (RFC 4918 PROPFIND via OkHttp) browser.
 */
object NetworkMediaClient {

    private val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "mov", "avi", "m4v", "ts", "m2ts", "3gp", "flv", "wmv", "mpg", "mpeg")
    private val AUDIO_EXTS = setOf("mp3", "flac", "m4a", "m4b", "aac", "opus", "ogg", "wav", "wma", "alac", "aiff", "mka")
    private const val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8"?><D:propfind xmlns:D="DAV:"><D:prop><D:resourcetype/><D:getcontentlength/><D:getlastmodified/></D:prop></D:propfind>"""

    private const val DIR_CACHE_TTL_MS = 60_000L
    private data class CachedListing(val listing: NetworkDirectoryListing, val savedAtMs: Long)
    private val dirCache = LruCache<String, CachedListing>(32)

    fun clearDirCache() { dirCache.evictAll() }

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dispatcher(Dispatcher().apply { maxRequests = 16; maxRequestsPerHost = 6 })
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    internal fun buildSmbConfig(): SmbConfig = SmbConfig.builder()
        .withSecurityProvider(BCSecurityProvider())
        .withAuthenticators(listOf(NtlmAuthenticator.Factory()))
        .withMultiProtocolNegotiate(true)
        .withTimeout(15, TimeUnit.SECONDS)
        .withSoTimeout(30, TimeUnit.SECONDS)
        .build()

    internal fun buildAuthContext(server: NetworkServer): AuthenticationContext = when {
        server.username.isBlank() -> AuthenticationContext.guest()
        else -> AuthenticationContext(server.username, server.password.toCharArray(), server.domain.ifBlank { null })
    }

    fun buildBasicAuthHeader(server: NetworkServer): String? =
        if (server.username.isNotBlank() || server.password.isNotBlank()) {
            Credentials.basic(server.username, server.password, Charsets.UTF_8)
        } else null

    fun buildWebDavUrl(server: NetworkServer, relativePath: String): String {
        val rawBase = server.host.trim().trimEnd('/')
        var base = if (rawBase.startsWith("http://", true) || rawBase.startsWith("https://", true)) rawBase else "https://$rawBase"
        if (server.port > 0) {
            runCatching {
                val parsed = URI(base)
                if (parsed.port <= 0 && !parsed.host.isNullOrBlank()) {
                    base = URI(parsed.scheme, parsed.userInfo, parsed.host, server.port, parsed.path, parsed.query, parsed.fragment)
                        .toString().trimEnd('/')
                }
            }
        }
        val fullRel = listOf(server.basePath, relativePath)
            .flatMap { it.replace('\\', '/').split('/') }
            .filter { it.isNotBlank() && it != "." && it != ".." }
            .joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        return if (fullRel.isEmpty()) "$base/" else "$base/$fullRel"
    }

    suspend fun listDirectory(server: NetworkServer, relativePath: String, forceRefresh: Boolean = false): Result<NetworkDirectoryListing> =
        withContext(Dispatchers.IO) {
            val cacheKey = "${server.id}|${server.protocol}|${relativePath.replace('\\', '/').trim('/')}"
            if (!forceRefresh) {
                dirCache.get(cacheKey)?.takeIf { System.currentTimeMillis() - it.savedAtMs < DIR_CACHE_TTL_MS }?.let {
                    return@withContext Result.success(it.listing)
                }
            }
            runCatching {
                when (server.protocol) {
                    NetworkProtocol.SMB -> listSmbDirectory(server, relativePath)
                    NetworkProtocol.WEBDAV -> listWebDavDirectory(server, relativePath)
                }.also { dirCache.put(cacheKey, CachedListing(it, System.currentTimeMillis())) }
            }
        }

    private fun listSmbDirectory(server: NetworkServer, relativePath: String): NetworkDirectoryListing {
        require(server.share.isNotBlank()) { "SMB share name is required" }
        val cleanRel = relativePath.replace('\\', '/').trim('/')
        val smbDir = listOf(server.basePath, cleanRel).filter { it.isNotBlank() }.joinToString("\\").replace('/', '\\')
        val folders = ArrayList<NetworkFolderEntry>()
        val files = ArrayList<VideoItem>()

        SMBClient(buildSmbConfig()).use { client ->
            val conn = if (server.port > 0) client.connect(server.host, server.port) else client.connect(server.host)
            conn.use { c ->
                c.authenticate(buildAuthContext(server)).use { session ->
                    val share = session.connectShare(server.share) as? DiskShare
                        ?: error("Share '${server.share}' is not a disk share")
                    share.use { ds ->
                        for (entry in ds.list(smbDir)) {
                            val name = entry.fileName.orEmpty()
                            if (name.isBlank() || name == "." || name == ".." || name.startsWith(".")) continue
                            val childRel = if (cleanRel.isEmpty()) name else "$cleanRel/$name"
                            val isDir = EnumWithValue.EnumUtils.isSet(entry.fileAttributes, FileAttributes.FILE_ATTRIBUTE_DIRECTORY)
                            val modMs = runCatching { entry.lastWriteTime.toEpochMillis() }.getOrDefault(0L)
                            if (isDir) {
                                folders += NetworkFolderEntry(name, childRel, modMs)
                            } else if (isSupportedMedia(name)) {
                                files += buildRemoteVideoItem(
                                    server = server,
                                    relativePath = childRel,
                                    fileName = name,
                                    sizeBytes = entry.endOfFile.coerceAtLeast(0L),
                                    lastModified = modMs,
                                    order = files.size
                                )
                            }
                        }
                    }
                }
            }
        }

        return NetworkDirectoryListing(
            currentPath = cleanRel,
            folders = folders.sortedBy { it.name.lowercase(Locale.ROOT) },
            videos = files.sortedBy { it.displayName.lowercase(Locale.ROOT) }
        )
    }

    private fun listWebDavDirectory(server: NetworkServer, relativePath: String): NetworkDirectoryListing {
        val cleanRel = relativePath.replace('\\', '/').trim('/')
        val url = buildWebDavUrl(server, cleanRel).let { if (it.endsWith("/")) it else "$it/" }
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Depth", "1")
            .method("PROPFIND", PROPFIND_BODY.toRequestBody("application/xml; charset=utf-8".toMediaType()))
        buildBasicAuthHeader(server)?.let { reqBuilder.header("Authorization", it) }
        val request = reqBuilder.build()

        var attempt = 0
        while (true) {
            httpClient.newCall(request).execute().use { resp ->
                if (resp.code == 429) {
                    val retrySec = resp.header("Retry-After")?.trim()?.toIntOrNull()?.coerceIn(1, 8) ?: 2
                    if (attempt == 0) {
                        attempt++
                        runCatching { Thread.sleep(retrySec * 1000L) }
                        return@use
                    }
                    throw WebDavRateLimitException(retrySec)
                }
                check(resp.code in 200..299 || resp.code == 207) { "WebDAV HTTP ${resp.code}: ${resp.message}" }
                val body = resp.body
                val xml = if (body != null) {
                    body.byteStream().use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(16 * 1024)
                        var total = 0
                        while (true) {
                            val n = input.read(buf); if (n <= 0) break
                            total += n
                            check(total <= 4 * 1024 * 1024) { "WebDAV directory listing too large" }
                            out.write(buf, 0, n)
                        }
                        out.toString(Charsets.UTF_8.name())
                    }
                } else ""
                return parseWebDavPropfind(server, cleanRel, url, xml)
            }
        }
    }

    internal fun parseWebDavPropfind(
        server: NetworkServer,
        currentRelPath: String,
        requestedUrl: String,
        xml: String
    ): NetworkDirectoryListing {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
        val reqPathNorm = normalizeUrlPath(requestedUrl)

        val folders = ArrayList<NetworkFolderEntry>()
        val files = ArrayList<VideoItem>()
        val responses = doc.getElementsByTagNameNS("*", "response")

        for (i in 0 until responses.length) {
            val el = responses.item(i) as? Element ?: continue
            val href = firstTagText(el, "href")?.trim() ?: continue
            val itemPathNorm = normalizeUrlPath(href)
            if (itemPathNorm == reqPathNorm) continue

            val name = itemPathNorm.substringAfterLast('/')
            if (name.isBlank() || name.startsWith(".")) continue
            val childRel = if (currentRelPath.isEmpty()) name else "$currentRelPath/$name"
            val isDir = href.endsWith("/") || el.getElementsByTagNameNS("*", "collection").length > 0

            val modMs = parseWebDavDate(firstTagText(el, "getlastmodified"))
            if (isDir) {
                folders += NetworkFolderEntry(name, childRel, modMs)
            } else if (isSupportedMedia(name)) {
                val size = firstTagText(el, "getcontentlength")?.trim()?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                files += buildRemoteVideoItem(server, childRel, name, size, modMs, files.size)
            }
        }

        return NetworkDirectoryListing(
            currentPath = currentRelPath,
            folders = folders.sortedBy { it.name.lowercase(Locale.ROOT) },
            videos = files.sortedBy { it.displayName.lowercase(Locale.ROOT) }
        )
    }

    private fun normalizeUrlPath(raw: String): String {
        val pathOnly = runCatching { URI(raw).rawPath ?: raw }.getOrDefault(raw)
        val decoded = runCatching { URLDecoder.decode(pathOnly, "UTF-8") }.getOrDefault(pathOnly)
        return decoded.trimEnd('/').ifEmpty { "/" }
    }

    private fun firstTagText(parent: Element, localName: String): String? {
        val nodes = parent.getElementsByTagNameNS("*", localName)
        return if (nodes.length > 0) nodes.item(0)?.textContent else null
    }

    private fun isSupportedMedia(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in VIDEO_EXTS || ext in AUDIO_EXTS
    }

    internal fun parseWebDavDate(raw: String?): Long {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return 0L
        runCatching { return java.time.ZonedDateTime.parse(trimmed, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
        runCatching { return java.time.Instant.parse(trimmed).toEpochMilli() }
        runCatching { return java.time.OffsetDateTime.parse(trimmed).toInstant().toEpochMilli() }
        return 0L
    }

    internal fun buildRemoteVideoItem(
        server: NetworkServer,
        relativePath: String,
        fileName: String,
        sizeBytes: Long,
        lastModified: Long,
        order: Int
    ): VideoItem {
        val display = fileName.substringBeforeLast('.').ifBlank { fileName }
        val encodedPath = NetworkServerStore.encodePath(server, relativePath)
        val tag = if (server.protocol == NetworkProtocol.SMB) "SMB" else "WebDAV"
        val parentFolder = relativePath.substringBeforeLast('/', "").substringAfterLast('/').ifBlank { server.name }
        val modLabel = if (lastModified > 0L) com.localreel.app.core.util.Formatters.formatDate(lastModified) else tag
        return VideoItem(
            path = encodedPath,
            parentPath = "${server.protocol.scheme}:${server.id}",
            parentName = parentFolder,
            rootPath = "${server.protocol.scheme}:${server.id}",
            name = fileName,
            displayName = display,
            lastModified = lastModified,
            sizeBytes = sizeBytes,
            durationMs = 0L,
            customOrder = order,
            lastPositionMs = 0L,
            playCount = 0,
            lastPlayedAt = 0L,
            rating = 0,
            sizeLabel = if (sizeBytes > 0L) StorageAnalyzer.formatBytes(sizeBytes) else tag,
            durationLabel = "",
            modifiedLabel = modLabel,
            thumbKey = encodedPath,
            isNew = false
        )
    }
}
