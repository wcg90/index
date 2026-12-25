package com.index.app

import com.index.app.data.preferences.SecretCipherFormat
import com.index.app.data.preferences.SoftwareAesGcmCipher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretCipherTest {

    private val testKey = ByteArray(32) { (it * 7 + 3).toByte() }
    private val cipher = SoftwareAesGcmCipher(testKey)

    @Test
    fun encryptsAndDecryptsRoundTripWithPrefix() {
        val secret = "eyJhbGciOiJIUzI1NiJ9.tmdb_secret_token_value"
        val encrypted = cipher.encrypt(secret)

        assertTrue(cipher.isEncrypted(encrypted))
        assertTrue(encrypted.startsWith(SecretCipherFormat.PREFIX))
        assertNotEquals(secret, encrypted)
        assertEquals(secret, cipher.decrypt(encrypted))
    }

    @Test
    fun usesRandomizedIvPerEncryption() {
        val secret = "same-secret-key"
        val first = cipher.encrypt(secret)
        val second = cipher.encrypt(secret)

        assertNotEquals(first, second)
        assertEquals(secret, cipher.decrypt(first))
        assertEquals(secret, cipher.decrypt(second))
    }

    @Test
    fun passesThroughPlaintextAndEmptyStrings() {
        assertEquals("", cipher.encrypt(""))
        assertEquals("", cipher.decrypt(""))
        assertFalse(cipher.isEncrypted("plaintext-legacy-key"))
        assertEquals("plaintext-legacy-key", cipher.decrypt("plaintext-legacy-key"))
    }

    @Test
    fun returnsEmptyStringGracefullyOnCorruptedCiphertext() {
        assertEquals("", cipher.decrypt("${SecretCipherFormat.PREFIX}!!!not-base64!!!"))
        val encrypted = cipher.encrypt("top-secret")
        val wrongKeyCipher = SoftwareAesGcmCipher(ByteArray(32) { 0x42 })
        assertEquals("", wrongKeyCipher.decrypt(encrypted))
    }
}
