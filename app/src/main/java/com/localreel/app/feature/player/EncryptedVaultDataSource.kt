package com.localreel.app.feature.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import com.localreel.app.core.util.VaultCrypto
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import javax.crypto.Cipher

@OptIn(UnstableApi::class)
class EncryptedVaultDataSource(private val context: Context) : BaseDataSource(false) {

    private var raf: RandomAccessFile? = null
    private var cipher: Cipher? = null
    private var currentUri: Uri? = null
    private var bytesRemaining: Long = 0L
    private var opened: Boolean = false
    private var scratch = ByteArray(16 * 1024)

    override fun open(dataSpec: DataSpec): Long {
        if (!VaultCrypto.isVaultUnlocked) throw IOException("Private Vault is locked")
        currentUri = dataSpec.uri
        transferInitializing(dataSpec)
        val path = dataSpec.uri.path ?: throw IOException("Missing vault file path")
        val file = File(path)
        if (!file.exists()) throw IOException("Vault file not found")

        val handle = RandomAccessFile(file, "r")
        raf = handle
        try {
            val header = ByteArray(VaultCrypto.HEADER_SIZE)
            if (handle.read(header) != VaultCrypto.HEADER_SIZE || !header.copyOf(8).contentEquals(VaultCrypto.MAGIC)) {
                throw IOException("Invalid encrypted vault header")
            }
            val iv = header.copyOfRange(8, VaultCrypto.HEADER_SIZE)
            val plainLength = (file.length() - VaultCrypto.HEADER_SIZE).coerceAtLeast(0L)
            val startPos = dataSpec.position
            if (startPos > plainLength) throw EOFException()

            handle.seek(VaultCrypto.HEADER_SIZE + startPos)
            cipher = VaultCrypto.createSeekedDecryptCipher(VaultCrypto.getOrCreateMasterKey(context), iv, startPos)
            bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) minOf(dataSpec.length, plainLength - startPos) else plainLength - startPos
            opened = true
            transferStarted(dataSpec)
            return bytesRemaining
        } catch (t: Throwable) {
            close()
            if (t is IOException) throw t else throw IOException("Failed to open encrypted vault file", t)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining <= 0L) return C.RESULT_END_OF_INPUT
        val handle = raf ?: return C.RESULT_END_OF_INPUT
        val c = cipher ?: return C.RESULT_END_OF_INPUT
        val toRead = minOf(length.toLong(), bytesRemaining, 64 * 1024L).toInt()
        if (scratch.size < toRead) scratch = ByteArray(toRead)
        val read = handle.read(scratch, 0, toRead)
        if (read <= 0) return C.RESULT_END_OF_INPUT
        val dec = c.update(scratch, 0, read, buffer, offset)
        bytesRemaining -= read
        bytesTransferred(dec)
        return dec
    }

    override fun getUri(): Uri? = currentUri

    override fun close() {
        currentUri = null; cipher = null
        runCatching { raf?.close() }; raf = null
        if (opened) { opened = false; transferEnded() }
    }
}

@OptIn(UnstableApi::class)
class VaultAwareDataSourceFactory(private val context: Context) : DataSource.Factory {
    private val defaultFactory = DefaultDataSource.Factory(context.applicationContext)
    override fun createDataSource(): DataSource = RoutingDataSource(context.applicationContext, defaultFactory.createDataSource())

    private class RoutingDataSource(private val context: Context, private val fallback: DataSource) : DataSource {
        private var delegate: DataSource = fallback
        private val listeners = ArrayList<TransferListener>(2)
        override fun addTransferListener(transferListener: TransferListener) { listeners += transferListener; fallback.addTransferListener(transferListener) }
        override fun open(dataSpec: DataSpec): Long {
            val isEnc = dataSpec.uri.scheme == "file" && dataSpec.uri.path?.endsWith(VaultCrypto.VAULT_EXT, ignoreCase = true) == true
            delegate = if (isEnc) EncryptedVaultDataSource(context).also { enc -> listeners.forEach { enc.addTransferListener(it) } } else fallback
            return delegate.open(dataSpec)
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = delegate.read(buffer, offset, length)
        override fun getUri(): Uri? = delegate.uri
        override fun close() = delegate.close()
    }
}
