package com.localreel.app

import com.localreel.app.core.util.VaultCrypto
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class VaultCryptoTest {

    @Test
    fun counterCarryAcrossByteBoundaryIsExact() {
        val baseIv = ByteArray(16) { 0 }.apply { this[15] = 0xFE.toByte() }
        val plusTwo = VaultCrypto.addCounterToIv(baseIv, 2L)
        assertEqualsByte(0x01, plusTwo[14])
        assertEqualsByte(0x00, plusTwo[15])
    }

    @Test
    fun ctrRandomAccessSeekMatchesSequentialEncryption() {
        val keyBytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val key = SecretKeySpec(keyBytes, "AES")
        val iv = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val plain = ByteArray(4096) { i -> (i * 31 + 7).toByte() }

        val encCipher = Cipher.getInstance("AES/CTR/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key, IvParameterSpec(iv))
        }
        val encrypted = encCipher.doFinal(plain)

        for (offset in listOf(0, 7, 16, 23, 513, 2048, 4090)) {
            val decCipher = VaultCrypto.createSeekedDecryptCipher(key, iv, offset.toLong())
            val slice = encrypted.copyOfRange(offset, encrypted.size)
            val decrypted = decCipher.doFinal(slice)
            assertArrayEquals("Mismatch at seek offset $offset", plain.copyOfRange(offset, plain.size), decrypted)
        }
    }

    private fun assertEqualsByte(expected: Int, actual: Byte) {
        org.junit.Assert.assertEquals(expected.toByte(), actual)
    }
}
