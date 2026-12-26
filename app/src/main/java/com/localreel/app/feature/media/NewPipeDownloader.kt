package com.localreel.app.feature.media

import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * Lightweight HttpURLConnection-backed Downloader for NewPipeExtractor v0.27.1.
 * Avoids OkHttp version mismatches with Coil 3 while supporting multi-value headers,
 * POST payloads, gzip compression, redirects, and ReCaptcha 429 signaling.
 */
object NewPipeDownloader : Downloader() {

    const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

    @Volatile private var initialized = false

    fun ensureInitialized() {
        if (initialized) return
        synchronized(this) {
            if (!initialized) {
                NewPipe.init(this)
                initialized = true
            }
        }
    }

    @Throws(IOException::class, ReCaptchaException::class)
    override fun execute(request: Request): Response {
        val method = request.httpMethod()
        val url = request.url()
        val headers = request.headers()
        val dataToSend = request.dataToSend()

        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 25_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept-Encoding", "gzip")
            for ((key, values) in headers) {
                if (values.isEmpty()) continue
                setRequestProperty(key, values.first())
                for (i in 1 until values.size) addRequestProperty(key, values[i])
            }
            if (dataToSend != null) {
                doOutput = true
                setFixedLengthStreamingMode(dataToSend.size)
            } else if (method.equals("POST", ignoreCase = true) || method.equals("PUT", ignoreCase = true)) {
                doOutput = true
                setFixedLengthStreamingMode(0)
            }
        }

        try {
            if (dataToSend != null && dataToSend.isNotEmpty()) {
                conn.outputStream.use { it.write(dataToSend) }
            }
            val code = conn.responseCode
            if (code == 429) {
                throw ReCaptchaException("reCaptcha Challenge requested", url)
            }
            val rawStream = if (code in 200..399) conn.inputStream else conn.errorStream
            val body = if (rawStream != null) {
                val buffered = java.io.BufferedInputStream(rawStream)
                buffered.mark(2)
                val b0 = buffered.read()
                val b1 = buffered.read()
                buffered.reset()
                if (b0 == -1) {
                    ""
                } else {
                    val isGzip = conn.contentEncoding.equals("gzip", ignoreCase = true) && b0 == 0x1F && b1 == 0x8B
                    val decoded = if (isGzip) GZIPInputStream(buffered) else buffered
                    decoded.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(16 * 1024)
                        var total = 0
                        while (true) {
                            val n = input.read(buf); if (n <= 0) break
                            total += n
                            if (total > 8 * 1024 * 1024) break
                            out.write(buf, 0, n)
                        }
                        out.toString(Charsets.UTF_8.name())
                    }
                }
            } else ""

            // HttpURLConnection includes a null key for the HTTP status line — filter it out.
            val respHeaders = LinkedHashMap<String, List<String>>()
            for ((k, v) in conn.headerFields) {
                if (k != null && v != null) respHeaders[k] = v
            }
            return Response(code, conn.responseMessage.orEmpty(), respHeaders, body, conn.url.toString())
        } finally {
            conn.disconnect()
        }
    }
}
