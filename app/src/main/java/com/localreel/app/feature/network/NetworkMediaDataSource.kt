package com.localreel.app.feature.network

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File as SmbFile
import java.io.IOException
import java.util.EnumSet

/**
 * Media3 DataSource.Factory that routes:
 * - `net://smb/...`    -> buffered random-access SmbDataSource (SMBJ 0.15.0)
 * - `net://webdav/...` -> Media3 DefaultHttpDataSource with Basic Auth & Range seeking
 * - Everything else    -> delegate (LocalReel's VaultAwareDataSourceFactory)
 */
@OptIn(UnstableApi::class)
class NetworkAwareDataSourceFactory(
    // Provider, not instance: encrypted store (Keystore) is only built when
    // a net:// path is actually opened; local/Vault paths never touch it.
    private val serverStoreProvider: () -> NetworkServerStore,
    private val delegate: DataSource.Factory
) : DataSource.Factory {

    override fun createDataSource(): DataSource = RoutingNetworkDataSource(serverStoreProvider, delegate.createDataSource())
}

@OptIn(UnstableApi::class)
private class RoutingNetworkDataSource(
    private val serverStoreProvider: () -> NetworkServerStore,
    private val localDelegate: DataSource
) : DataSource {

    private var active: DataSource? = null
    private val listeners = ArrayList<TransferListener>(2)

    override fun addTransferListener(transferListener: TransferListener) {
        listeners += transferListener
        localDelegate.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val raw = dataSpec.uri.toString()
        val parsed = NetworkServerStore.parsePath(raw)
        if (parsed == null) {
            active = localDelegate
            return localDelegate.open(dataSpec)
        }
        val server = serverStoreProvider().getById(parsed.serverId)
            ?: throw IOException("Saved network server not found (${parsed.serverId})")

        return when (parsed.protocol) {
            NetworkProtocol.SMB -> {
                val smb = SmbDataSource(server, parsed.relativePath).also { ds ->
                    listeners.forEach { ds.addTransferListener(it) }
                }
                active = smb
                smb.open(dataSpec)
            }
            NetworkProtocol.WEBDAV -> {
                val realUrl = NetworkMediaClient.buildWebDavUrl(server, parsed.relativePath)
                val headers = buildMap {
                    putAll(dataSpec.httpRequestHeaders)
                    NetworkMediaClient.buildBasicAuthHeader(server)?.let { put("Authorization", it) }
                }
                val http = DefaultHttpDataSource.Factory()
                    .setAllowCrossProtocolRedirects(false)
                    .setConnectTimeoutMs(15_000)
                    .setReadTimeoutMs(25_000)
                    .createDataSource()
                    .also { ds -> listeners.forEach { ds.addTransferListener(it) } }
                active = http
                val rewritten = dataSpec.buildUpon()
                    .setUri(Uri.parse(realUrl))
                    .setHttpRequestHeaders(headers)
                    .build()
                http.open(rewritten)
            }
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        active?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

    override fun getUri(): Uri? = active?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = active?.responseHeaders.orEmpty()

    override fun close() {
        val cur = active
        active = null
        cur?.close()
    }
}

/**
 * Seekable SMB2/SMB3 Media3 DataSource with a 256 KB read-ahead buffer so ExoPlayer's
 * small demuxer reads do not pay a network round-trip per packet.
 */
@OptIn(UnstableApi::class)
private class SmbDataSource(
    private val server: NetworkServer,
    private val relativePath: String
) : BaseDataSource(/* isNetwork = */ true) {

    private var client: SMBClient? = null
    private var connection: Connection? = null
    private var session: Session? = null
    private var share: DiskShare? = null
    private var smbFile: SmbFile? = null

    private var uri: Uri? = null
    private var fileSize: Long = 0L
    private var currentPos: Long = 0L
    private var bytesRemaining: Long = C.LENGTH_UNSET.toLong()
    private var opened: Boolean = false

    private val readAheadBuf = ByteArray(READ_AHEAD_BYTES)
    private var bufStartPos: Long = -1L
    private var bufValidLen: Int = 0

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        try {
            val safeSegments = relativePath.replace('\\', '/').split('/').filter { it.isNotBlank() }
            if (safeSegments.any { it == ".." || it == "." }) throw IOException("Invalid SMB path traversal segment")
            val smbRel = listOf(server.basePath, safeSegments.joinToString("\\"))
                .filter { it.isNotBlank() }
                .joinToString("\\")
                .replace('/', '\\')
                .trimStart('\\')

            val c = SMBClient(NetworkMediaClient.buildSmbConfig()).also { client = it }
            val conn = (if (server.port > 0) c.connect(server.host, server.port) else c.connect(server.host)).also { connection = it }
            val sess = conn.authenticate(NetworkMediaClient.buildAuthContext(server)).also { session = it }
            val ds = (sess.connectShare(server.share) as? DiskShare ?: throw IOException("Not a disk share")).also { share = it }
            val f = ds.openFile(
                smbRel,
                EnumSet.of(AccessMask.GENERIC_READ),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN,
                null
            ).also { smbFile = it }

            fileSize = f.fileInformation.standardInformation.endOfFile.coerceAtLeast(0L)
            if (dataSpec.position > fileSize) throw IOException("SMB seek beyond EOF: ${dataSpec.position} > $fileSize")
            currentPos = dataSpec.position
            bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                minOf(dataSpec.length, fileSize - currentPos)
            } else {
                fileSize - currentPos
            }
            bufStartPos = -1L; bufValidLen = 0
            opened = true
            transferStarted(dataSpec)
            return bytesRemaining
        } catch (t: Throwable) {
            close()
            throw (t as? IOException) ?: IOException("SMB open failed: ${t.message}", t)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val file = smbFile ?: return C.RESULT_END_OF_INPUT

        val maxToRead = if (bytesRemaining == C.LENGTH_UNSET.toLong()) length else minOf(length.toLong(), bytesRemaining).toInt()
        if (maxToRead <= 0) return C.RESULT_END_OF_INPUT

        val inBuf = bufValidLen > 0 && currentPos >= bufStartPos && currentPos < bufStartPos + bufValidLen
        if (!inBuf) {
            val chunkTarget = minOf(READ_AHEAD_BYTES.toLong(), (fileSize - currentPos).coerceAtLeast(0L)).toInt()
            if (chunkTarget <= 0) return C.RESULT_END_OF_INPUT
            val got = try {
                file.read(readAheadBuf, currentPos, 0, chunkTarget)
            } catch (t: Throwable) {
                throw IOException("SMB read failed at $currentPos: ${t.message}", t)
            }
            if (got <= 0) return C.RESULT_END_OF_INPUT
            bufStartPos = currentPos
            bufValidLen = got
        }

        val bufOffset = (currentPos - bufStartPos).toInt()
        val copyLen = minOf(maxToRead, bufValidLen - bufOffset)
        System.arraycopy(readAheadBuf, bufOffset, buffer, offset, copyLen)
        currentPos += copyLen
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) bytesRemaining -= copyLen
        bytesTransferred(copyLen)
        return copyLen
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        runCatching { smbFile?.close() }; smbFile = null
        runCatching { share?.close() }; share = null
        runCatching { session?.close() }; session = null
        runCatching { connection?.close() }; connection = null
        runCatching { client?.close() }; client = null
        bufStartPos = -1L; bufValidLen = 0
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    private companion object {
        const val READ_AHEAD_BYTES = 256 * 1024
    }
}
