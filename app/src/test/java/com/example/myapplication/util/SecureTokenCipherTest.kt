package com.example.myapplication.util

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SecureTokenCipherTest {

    @Test
    fun `bytesToHex and hexToBytes round-trip cleanly`() {
        val original = byteArrayOf(0x00, 0x0f, 0x10, 0x7f, 0x80.toByte(), 0xfe.toByte(), 0xff.toByte())
        val hex = AndroidKeystoreTokenCipher.bytesToHex(original)
        assertEquals("000f107f80feff", hex)
        assertArrayEquals(original, AndroidKeystoreTokenCipher.hexToBytes(hex))
    }

    @Test
    fun `H-3 non-prefixed token is classified as LegacyPlaintext for migration`() {
        val result = AndroidKeystoreTokenCipher.decrypt("lbs_legacy_plaintext_token")
        assertTrue(result is TokenDecryptResult.LegacyPlaintext)
        assertEquals("lbs_legacy_plaintext_token", (result as TokenDecryptResult.LegacyPlaintext).plaintext)
    }

    @Test
    fun `H-3 malformed or truncated encrypted payload returns Failed`() {
        assertTrue(AndroidKeystoreTokenCipher.decrypt("${AndroidKeystoreTokenCipher.PREFIX}abcd") is TokenDecryptResult.Failed)
        assertTrue(AndroidKeystoreTokenCipher.decrypt("${AndroidKeystoreTokenCipher.PREFIX}not-hex!!") is TokenDecryptResult.Failed)
    }

    @Test
    fun `generateRandomHex produces expected length lowercase hex and unique values`() {
        val first = generateRandomHex(32)
        val second = generateRandomHex(32)
        assertEquals(64, first.length)
        assertEquals(64, second.length)
        assertTrue(first.matches(Regex("^[0-9a-f]{64}$")))
        assertNotEquals(first, second)
    }
}
