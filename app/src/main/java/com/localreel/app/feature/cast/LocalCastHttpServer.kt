package com.localreel.app.feature.cast

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

internal data class ByteRange(val start: Long, val endInclusive: Long) {
    val length: Long get() = (endInclusive - start + 1L).coerceAtLeast(0L)
}

internal data class HostedCastTarget(val token: String, val file: File, val mimeType: String)

/**
 * Lightweight zero-dependency LAN HTTP/1.1 byte-range server for casting local files to Chromecast.
 * - Exposes ONLY a single token-gated file at a time (blocks directory traversal & Private Vault .lrv)
 * - Supports GET, HEAD, OPTIONS (CORS), and RFC 7233 Range (206 Partial Content / 416)
 * - Prefers LAN RFC-1918 IPv4 addresses and skips Tailscale/VPN/tun interfaces
 */
class LocalCastHttpServer {

    private val running = AtomicBoolean(false)
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var boundHostIp: String? = null
    @Volatile private var workerPool: ExecutorService? = null
    @Volatile private var currentTarget: HostedCastTarget? = null

    val boundPort: Int get() = serverSocket?.localPort ?: -1

    @Synchronized
    fun start(bindIp: String? = null): Int {
        val desiredIp = bindIp ?: findLanIpv4Address()
        val existing = serverSocket
        if (running.get() && existing != null && !existing.isClosed && boundHostIp == desiredIp) {
            return existing.localPort
        }
        if (existing != null) stop()
        val bindAddr = desiredIp?.let { runCatching { InetAddress.getByName(it) }.getOrNull() }
        val ss = if (bindAddr != null) ServerSocket(0, 16, bindAddr) else ServerSocket(0)
        ss.reuseAddress = true
        val pool = Executors.newFixedThreadPool(4) { r -> Thread(r, "LocalReel-CastHttp").apply { isDaemon = true } }
        serverSocket = ss; boundHostIp = desiredIp; workerPool = pool; running.set(true)
        Thread({ acceptLoop(ss, pool) }, "LocalReel-CastAccept").apply { isDaemon = true; start() }
        return ss.localPort
    }

    /** Registers a single local file for casting and returns its LAN URL, or null if blocked/unavailable. */
    fun hostFile(file: File, hostIpOverride: String? = null): String? {
        if (!file.exists() || !file.isFile || file.name.endsWith(".lrv", ignoreCase = true)) return null
        val ip = hostIpOverride ?: findLanIpv4Address() ?: return null
        val port = start(ip)
        val token = generateToken()
        currentTarget = HostedCastTarget(token, file, guessCastMimeType(file.name))
        val safeName = URLEncoder.encode(file.name, "UTF-8").replace("+", "%20")
        return "http://$ip:$port/cast/$token/$safeName"
    }

    fun clearHostedFile() { currentTarget = null }

    @Synchronized
    fun stop() {
        running.set(false); currentTarget = null; boundHostIp = null
        runCatching { serverSocket?.close() }; serverSocket = null
        runCatching { workerPool?.shutdownNow() }; workerPool = null
    }

    private fun acceptLoop(ss: ServerSocket, pool: ExecutorService) {
        while (running.get() && !ss.isClosed) {
            val client = try {
                ss.accept()
            } catch (_: Throwable) {
                if (!running.get() || ss.isClosed) break
                continue
            }
            runCatching { pool.execute { handleClient(client) } }.onFailure { runCatching { client.close() } }
        }
    }

    private fun handleClient(socket: Socket) {
        socket.use { sock ->
            sock.soTimeout = 15_000
            val reader = BufferedReader(InputStreamReader(BufferedInputStream(sock.getInputStream()), Charsets.US_ASCII))
            val out = BufferedOutputStream(sock.getOutputStream(), STREAM_BUF_BYTES)

            val requestLine = reader.readLine()?.take(MAX_HEADER_LINE_LEN) ?: return
            val parts = requestLine.trim().split(' ')
            if (parts.size < 2) { writeSimpleResponse(out, 400, "Bad Request"); return }
            val method = parts[0].uppercase(Locale.ROOT)
            val reqPath = parts[1].substringBefore('?')

            val headers = HashMap<String, String>()
            var headerCount = 0
            while (headerCount < MAX_HEADERS) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                if (line.length > MAX_HEADER_LINE_LEN) { writeSimpleResponse(out, 431, "Headers Too Large"); return }
                headerCount++
                val colon = line.indexOf(':')
                if (colon > 0) headers[line.substring(0, colon).trim().lowercase(Locale.ROOT)] = line.substring(colon + 1).trim()
            }

            if (method == "OPTIONS") { writeCorsPreflight(out); return }
            if (method != "GET" && method != "HEAD") { writeSimpleResponse(out, 405, "Method Not Allowed"); return }

            val target = currentTarget
            if (target == null || !reqPath.startsWith("/cast/${target.token}/") || !target.file.exists()) {
                writeSimpleResponse(out, 404, "Not Found"); return
            }

            val fileLen = target.file.length()
            val rangeHeader = headers["range"]
            if (rangeHeader != null) {
                val range = parseByteRange(rangeHeader, fileLen)
                if (range == null) { writeRangeNotSatisfiable(out, fileLen); return }
                writeHeaders(out, 206, "Partial Content", target.mimeType, range.length, "bytes ${range.start}-${range.endInclusive}/$fileLen")
                if (method == "GET") streamFileRange(target.file, range, out)
            } else {
                writeHeaders(out, 200, "OK", target.mimeType, fileLen, null)
                if (method == "GET") streamFileRange(target.file, ByteRange(0L, (fileLen - 1L).coerceAtLeast(0L)), out)
            }
            out.flush()
        }
    }

    private fun streamFileRange(file: File, range: ByteRange, out: OutputStream) {
        if (range.length <= 0L) return
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(range.start)
            val buf = ByteArray(STREAM_BUF_BYTES)
            var remaining = range.length
            while (remaining > 0L && running.get()) {
                val n = raf.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (n <= 0) break
                out.write(buf, 0, n); remaining -= n
            }
        }
    }

    private fun writeHeaders(out: OutputStream, code: Int, reason: String, mime: String, contentLen: Long, contentRange: String?) {
        val sb = StringBuilder(256)
            .append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
            .append("Content-Type: ").append(mime).append("\r\n")
            .append("Content-Length: ").append(contentLen).append("\r\n")
            .append("Accept-Ranges: bytes\r\n")
            .append("Access-Control-Allow-Origin: *\r\n")
            .append("Access-Control-Expose-Headers: Content-Range, Content-Length, Accept-Ranges\r\n")
            .append("Cache-Control: no-store\r\nConnection: close\r\n")
        if (contentRange != null) sb.append("Content-Range: ").append(contentRange).append("\r\n")
        out.write(sb.append("\r\n").toString().toByteArray(Charsets.US_ASCII))
    }

    private fun writeCorsPreflight(out: OutputStream) {
        val resp = "HTTP/1.1 204 No Content\r\nAccess-Control-Allow-Origin: *\r\n" +
            "Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n" +
            "Access-Control-Allow-Headers: Range, Content-Type\r\n" +
            "Access-Control-Expose-Headers: Content-Range, Content-Length, Accept-Ranges\r\nConnection: close\r\n\r\n"
        out.write(resp.toByteArray(Charsets.US_ASCII)); out.flush()
    }

    private fun writeRangeNotSatisfiable(out: OutputStream, totalLen: Long) {
        val resp = "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$totalLen\r\n" +
            "Access-Control-Allow-Origin: *\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        out.write(resp.toByteArray(Charsets.US_ASCII)); out.flush()
    }

    private fun writeSimpleResponse(out: OutputStream, code: Int, reason: String) {
        val resp = "HTTP/1.1 $code $reason\r\nAccess-Control-Allow-Origin: *\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        out.write(resp.toByteArray(Charsets.US_ASCII)); out.flush()
    }

    private fun generateToken(): String {
        val bytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return buildString(32) { for (b in bytes) append("%02x".format(b)) }
    }

    companion object {
        private const val STREAM_BUF_BYTES = 64 * 1024
        private const val MAX_HEADERS = 64
        private const val MAX_HEADER_LINE_LEN = 4096

        internal fun parseByteRange(rangeHeader: String, totalLength: Long): ByteRange? {
            if (totalLength <= 0L) return null
            val trimmed = rangeHeader.trim()
            if (!trimmed.startsWith("bytes=", ignoreCase = true)) return null
            val spec = trimmed.substring(6).substringBefore(',').trim()
            val dash = spec.indexOf('-'); if (dash < 0) return null
            val startStr = spec.substring(0, dash).trim(); val endStr = spec.substring(dash + 1).trim()
            return if (startStr.isEmpty()) {
                val suffix = endStr.toLongOrNull()?.takeIf { it > 0L } ?: return null
                ByteRange((totalLength - suffix).coerceAtLeast(0L), totalLength - 1L)
            } else {
                val start = startStr.toLongOrNull()?.takeIf { it in 0L until totalLength } ?: return null
                val end = if (endStr.isEmpty()) totalLength - 1L
                else endStr.toLongOrNull()?.takeIf { it >= start }?.let { minOf(it, totalLength - 1L) } ?: return null
                ByteRange(start, end)
            }
        }

        fun guessCastMimeType(pathOrName: String): String {
            val clean = pathOrName.substringBefore('?').lowercase(Locale.ROOT)
            return when {
                clean.endsWith(".m3u8") -> "application/x-mpegURL"
                clean.endsWith(".mp4") || clean.endsWith(".m4v") -> "video/mp4"
                clean.endsWith(".mkv") -> "video/x-matroska"
                clean.endsWith(".webm") -> "video/webm"
                clean.endsWith(".mov") -> "video/quicktime"
                clean.endsWith(".ts") || clean.endsWith(".m2ts") -> "video/mp2t"
                clean.endsWith(".mp3") -> "audio/mpeg"
                clean.endsWith(".flac") -> "audio/flac"
                clean.endsWith(".m4a") || clean.endsWith(".m4b") || clean.endsWith(".aac") -> "audio/mp4"
                clean.endsWith(".opus") || clean.endsWith(".ogg") -> "audio/ogg"
                clean.endsWith(".wav") -> "audio/wav"
                else -> "video/mp4"
            }
        }

        fun findLanIpv4Address(): String? = runCatching {
            val candidates = ArrayList<Pair<String, String>>()
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching null
            while (ifaces.hasMoreElements()) {
                val nif = ifaces.nextElement()
                if (!nif.isUp || nif.isLoopback || nif.isVirtual) continue
                val ifName = nif.name.orEmpty().lowercase(Locale.ROOT)
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        addr.hostAddress?.let { candidates += ifName to it }
                    }
                }
            }
            pickBestLanIpv4(candidates)
        }.getOrNull()

        internal fun pickBestLanIpv4(candidates: List<Pair<String, String>>): String? = candidates
            .filter { (ifName, ip) ->
                !ifName.startsWith("tun") && !ifName.startsWith("tap") &&
                    !ifName.startsWith("wg") && !ifName.startsWith("tailscale") && !ip.startsWith("100.")
            }
            .maxByOrNull { (ifName, ip) ->
                val ifBonus = if (ifName.startsWith("wlan") || ifName.startsWith("eth")) 100 else 0
                val subnetBonus = when {
                    ip.startsWith("192.168.") -> 30
                    ip.startsWith("10.") -> 20
                    ip.startsWith("172.") -> 10
                    else -> 0
                }
                ifBonus + subnetBonus
            }?.second
    }
}
