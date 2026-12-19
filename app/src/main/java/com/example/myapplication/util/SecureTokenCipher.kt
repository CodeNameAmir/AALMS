package com.example.myapplication.util

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

sealed interface TokenDecryptResult {
    data class Encrypted(val plaintext: String) : TokenDecryptResult
    data class LegacyPlaintext(val plaintext: String) : TokenDecryptResult
    data object Failed : TokenDecryptResult
}

interface TokenCipher {
    fun encrypt(plaintext: String): String
    fun decrypt(stored: String): TokenDecryptResult
}

/**
 * Encrypts sensitive session tokens at rest using a 256-bit AES-GCM key stored in
 * the Android Keystore. Output is prefixed with [PREFIX] and hex-encoded to stay
 * compatible across minSdk 24+ and JVM unit tests without android.util.Base64.
 */
object AndroidKeystoreTokenCipher : TokenCipher {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "logbook_supabase_token_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_LENGTH_BYTES = 12
    private const val GCM_TAG_LENGTH_BITS = 128
    const val PREFIX = "enc_v1:"

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null)
        if (existing is SecretKey) return existing

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    override fun encrypt(plaintext: String): String {
        val key = getOrCreateKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        return PREFIX + bytesToHex(combined)
    }

    override fun decrypt(stored: String): TokenDecryptResult {
        if (!stored.startsWith(PREFIX)) {
            return TokenDecryptResult.LegacyPlaintext(stored)
        }
        return try {
            val payloadHex = stored.removePrefix(PREFIX)
            val combined = hexToBytes(payloadHex)
            if (combined.size <= IV_LENGTH_BYTES) {
                return TokenDecryptResult.Failed
            }
            val iv = combined.copyOfRange(0, IV_LENGTH_BYTES)
            val ciphertext = combined.copyOfRange(IV_LENGTH_BYTES, combined.size)
            val key = getOrCreateKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            val plaintextBytes = cipher.doFinal(ciphertext)
            TokenDecryptResult.Encrypted(String(plaintextBytes, Charsets.UTF_8))
        } catch (_: Exception) {
            TokenDecryptResult.Failed
        }
    }

    internal fun bytesToHex(bytes: ByteArray): String {
        val hexChars = "0123456789abcdef"
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = hexChars[v ushr 4]
            out[i * 2 + 1] = hexChars[v and 0x0F]
        }
        return String(out)
    }

    internal fun hexToBytes(hex: String): ByteArray {
        require(hex.length % 2 == 0) { "Hex string must have even length" }
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val hi = hex[i * 2].digitToInt(16)
            val lo = hex[i * 2 + 1].digitToInt(16)
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }
}

/**
 * Helper to generate cryptographically random bytes encoded as lowercase hex.
 */
internal fun generateRandomHex(numBytes: Int, random: SecureRandom = SecureRandom()): String {
    val bytes = ByteArray(numBytes)
    random.nextBytes(bytes)
    return AndroidKeystoreTokenCipher.bytesToHex(bytes)
}
