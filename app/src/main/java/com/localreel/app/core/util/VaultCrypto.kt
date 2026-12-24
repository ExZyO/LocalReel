package com.localreel.app.core.util

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Hardware-backed AES-256-CTR streaming encryption for Private Vault files.
 * - Master 256-bit key wrapped by AndroidKeyStore AES-GCM KEK
 * - File format: [8-byte magic "LREELV01"][16-byte random IV][AES-256-CTR ciphertext]
 * - O(1) random-access byte seeking with zero decrypted temp files on disk.
 */
object VaultCrypto {
    val MAGIC = byteArrayOf('L'.code.toByte(), 'R'.code.toByte(), 'E'.code.toByte(), 'E'.code.toByte(), 'L'.code.toByte(), 'V'.code.toByte(), '0'.code.toByte(), '1'.code.toByte())
    const val HEADER_SIZE = 24
    const val VAULT_EXT = ".lrv"
    private const val KEK_ALIAS = "localreel_vault_kek_v1"
    private const val PREFS_NAME = "localreel_vault_sec"
    private const val KEY_WRAPPED = "wrapped_dek"
    private const val KEY_WRAPPED_IV = "wrapped_dek_iv"

    @Volatile private var cachedKey: SecretKey? = null

    fun clearCachedKey() {
        synchronized(this) { cachedKey = null }
    }

    fun getOrCreateMasterKey(context: Context): SecretKey {
        cachedKey?.let { return it }
        synchronized(this) {
            cachedKey?.let { return it }
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val wrappedB64 = prefs.getString(KEY_WRAPPED, null)
            val ivB64 = prefs.getString(KEY_WRAPPED_IV, null)
            val kek = getOrCreateKeyStoreKek()

            val rawKey = if (wrappedB64 != null && ivB64 != null) {
                runCatching {
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, kek, GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP)))
                    cipher.doFinal(Base64.decode(wrappedB64, Base64.NO_WRAP))
                }.getOrNull()
            } else null

            val finalBytes = rawKey ?: ByteArray(32).also { fresh ->
                SecureRandom().nextBytes(fresh)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, kek)
                val enc = cipher.doFinal(fresh)
                prefs.edit()
                    .putString(KEY_WRAPPED, Base64.encodeToString(enc, Base64.NO_WRAP))
                    .putString(KEY_WRAPPED_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                    .apply()
            }
            val spec = SecretKeySpec(finalBytes, "AES")
            finalBytes.fill(0)
            cachedKey = spec
            return spec
        }
    }

    fun isEncryptedFile(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < HEADER_SIZE) return false
        return runCatching {
            FileInputStream(file).use { fis ->
                val head = ByteArray(MAGIC.size)
                fis.read(head) == MAGIC.size && head.contentEquals(MAGIC)
            }
        }.getOrDefault(false)
    }

    fun encryptFile(context: Context, src: File, dst: File): Boolean = runCatching {
        val key = getOrCreateMasterKey(context)
        val iv = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/CTR/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key, IvParameterSpec(iv)) }
        dst.parentFile?.mkdirs()
        FileInputStream(src).use { input ->
            FileOutputStream(dst).use { output ->
                output.write(MAGIC); output.write(iv)
                val inBuf = ByteArray(64 * 1024); val outBuf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(inBuf); if (n <= 0) break
                    val produced = cipher.update(inBuf, 0, n, outBuf, 0)
                    if (produced > 0) output.write(outBuf, 0, produced)
                }
                val fin = cipher.doFinal(); if (fin.isNotEmpty()) output.write(fin)
            }
        }
        true
    }.onFailure { runCatching { dst.delete() } }.getOrDefault(false)

    fun decryptFile(context: Context, src: File, dst: File): Boolean = runCatching {
        if (!isEncryptedFile(src)) return StorageAccess.moveFileSafely(src, dst)
        val key = getOrCreateMasterKey(context)
        dst.parentFile?.mkdirs()
        FileInputStream(src).use { input ->
            val header = ByteArray(HEADER_SIZE)
            if (input.read(header) != HEADER_SIZE) return false
            val cipher = createSeekedDecryptCipher(key, header.copyOfRange(MAGIC.size, HEADER_SIZE), 0L)
            FileOutputStream(dst).use { output ->
                val inBuf = ByteArray(64 * 1024); val outBuf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(inBuf); if (n <= 0) break
                    val produced = cipher.update(inBuf, 0, n, outBuf, 0)
                    if (produced > 0) output.write(outBuf, 0, produced)
                }
                val fin = cipher.doFinal(); if (fin.isNotEmpty()) output.write(fin)
            }
        }
        true
    }.onFailure { runCatching { dst.delete() } }.getOrDefault(false)

    fun createSeekedDecryptCipher(key: SecretKey, baseIv: ByteArray, byteOffset: Long): Cipher {
        val blockOffset = byteOffset / 16L
        val intraBlock = (byteOffset % 16L).toInt()
        val cipher = Cipher.getInstance("AES/CTR/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key, IvParameterSpec(addCounterToIv(baseIv, blockOffset)))
        }
        if (intraBlock > 0) cipher.update(ByteArray(intraBlock))
        return cipher
    }

    fun addCounterToIv(baseIv: ByteArray, blockOffset: Long): ByteArray {
        val out = baseIv.copyOf(16)
        var carry = blockOffset
        var i = 15
        while (i >= 0 && carry > 0L) {
            val sum = (out[i].toInt() and 0xFF) + (carry and 0xFFL)
            out[i] = (sum and 0xFFL).toByte()
            carry = (carry ushr 8) + (sum ushr 8)
            i--
        }
        return out
    }

    private fun getOrCreateKeyStoreKek(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEK_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(KEK_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }
}
