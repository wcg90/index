package com.index.app.data.preferences

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

interface SecretCipher {
    fun encrypt(plain: String): String
    fun decrypt(stored: String): String
    fun isEncrypted(stored: String): Boolean
}

object SecretCipherFormat {
    const val PREFIX = "enc:v1:"
    const val GCM_TAG_BITS = 128
    const val IV_BYTES = 12
    const val TRANSFORMATION = "AES/GCM/NoPadding"
}

object NoOpSecretCipher : SecretCipher {
    override fun encrypt(plain: String): String = plain
    override fun decrypt(stored: String): String = stored
    override fun isEncrypted(stored: String): Boolean = false
}

/**
 * Pure-JVM AES-GCM implementation using Base64 codec injection so it works cleanly in unit tests
 * without AndroidKeyStore or android.util.Base64 dependencies.
 */
class SoftwareAesGcmCipher(
    keyBytes: ByteArray,
    private val encodeBase64: (ByteArray) -> String = { java.util.Base64.getEncoder().encodeToString(it) },
    private val decodeBase64: (String) -> ByteArray = { java.util.Base64.getDecoder().decode(it) },
) : SecretCipher {

    private val secretKey: SecretKey = SecretKeySpec(keyBytes.copyOf(), "AES")
    private val random = SecureRandom()

    override fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        val iv = ByteArray(SecretCipherFormat.IV_BYTES).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance(SecretCipherFormat.TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(SecretCipherFormat.GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + ciphertext.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)
        return SecretCipherFormat.PREFIX + encodeBase64(combined)
    }

    override fun decrypt(stored: String): String {
        if (stored.isEmpty()) return ""
        if (!stored.startsWith(SecretCipherFormat.PREFIX)) return stored
        return runCatching {
            val payload = decodeBase64(stored.removePrefix(SecretCipherFormat.PREFIX))
            if (payload.size <= 1) return ""
            val ivSize = payload[0].toInt() and 0xFF
            if (ivSize <= 0 || payload.size <= 1 + ivSize) return ""
            val iv = payload.copyOfRange(1, 1 + ivSize)
            val ciphertext = payload.copyOfRange(1 + ivSize, payload.size)
            val cipher = Cipher.getInstance(SecretCipherFormat.TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(SecretCipherFormat.GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrDefault("")
    }

    override fun isEncrypted(stored: String): Boolean = stored.startsWith(SecretCipherFormat.PREFIX)
}

/**
 * Encrypts API keys and tokens using Android Keystore (AES-256/GCM/NoPadding).
 * Lazily initializes the Keystore key on first encrypt/decrypt call so constructing it on the
 * JVM or during early startup never fails.
 */
class AndroidKeystoreSecretCipher(
    private val keyAlias: String = "index_api_secrets_v1",
) : SecretCipher {

    override fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        return runCatching {
            val secretKey = getOrCreateKey()
            val cipher = Cipher.getInstance(SecretCipherFormat.TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(1 + iv.size + ciphertext.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)
            SecretCipherFormat.PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
        }.getOrDefault(plain)
    }

    override fun decrypt(stored: String): String {
        if (stored.isEmpty()) return ""
        if (!stored.startsWith(SecretCipherFormat.PREFIX)) return stored
        return runCatching {
            val secretKey = getExistingKey() ?: return ""
            val payload = Base64.decode(stored.removePrefix(SecretCipherFormat.PREFIX), Base64.NO_WRAP)
            if (payload.size <= 1) return ""
            val ivSize = payload[0].toInt() and 0xFF
            if (ivSize <= 0 || payload.size <= 1 + ivSize) return ""
            val iv = payload.copyOfRange(1, 1 + ivSize)
            val ciphertext = payload.copyOfRange(1 + ivSize, payload.size)
            val cipher = Cipher.getInstance(SecretCipherFormat.TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(SecretCipherFormat.GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrDefault("")
    }

    override fun isEncrypted(stored: String): Boolean = stored.startsWith(SecretCipherFormat.PREFIX)

    private fun getExistingKey(): SecretKey? {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return ks.getKey(keyAlias, null) as? SecretKey
    }

    private fun getOrCreateKey(): SecretKey {
        getExistingKey()?.let { return it }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}
