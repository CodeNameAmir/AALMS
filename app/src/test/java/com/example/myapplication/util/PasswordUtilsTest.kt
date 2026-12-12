package com.example.myapplication.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class PasswordUtilsTest {

    @Test
    fun `hashPassword creates 2a bcrypt hash and checkPassword verifies it`() {
        val hash = PasswordUtils.hashPassword("SecretPass123!")
        assertTrue(hash.startsWith("$2a$"))
        assertTrue(PasswordUtils.checkPassword("SecretPass123!", hash))
        assertFalse(PasswordUtils.checkPassword("WrongPass!", hash))
    }

    @Test
    fun `checkPassword supports 2b and 2y bcrypt prefixes`() {
        val base2a = PasswordUtils.hashPassword("AdminSecret99")
        val hash2b = "$2b$" + base2a.removePrefix("$2a$")
        val hash2y = "$2y$" + base2a.removePrefix("$2a$")

        assertTrue(PasswordUtils.checkPassword("AdminSecret99", hash2b))
        assertTrue(PasswordUtils.checkPassword("AdminSecret99", hash2y))
        assertFalse(PasswordUtils.checkPassword("WrongSecret", hash2b))
        assertFalse(PasswordUtils.checkPassword("WrongSecret", hash2y))
    }

    @Test
    fun `checkPassword verifies pbkdf2_sha256 hashes`() {
        val password = "MyPbkdf2Password"
        val salt = "somesalt"
        val iterations = 10_000
        val spec = PBEKeySpec(password.toCharArray(), salt.toByteArray(Charsets.UTF_8), iterations, 256)
        val derived = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        val encoded = Base64.getEncoder().encodeToString(derived)
        val djangoFormat = "pbkdf2_sha256\$$iterations\$$salt\$$encoded"
        val hexHash = derived.joinToString("") { "%02x".format(it) }
        val werkzeugFormat = "pbkdf2:sha256:$iterations\$$salt\$$hexHash"

        assertTrue(PasswordUtils.checkPassword(password, djangoFormat))
        assertTrue(PasswordUtils.checkPassword(password, werkzeugFormat))
        assertFalse(PasswordUtils.checkPassword("OtherPassword", djangoFormat))
        assertFalse(PasswordUtils.checkPassword("OtherPassword", werkzeugFormat))
    }

    @Test
    fun `checkPassword verifies sha256 hex digest`() {
        val password = "HexPassword42"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(password.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

        assertTrue(PasswordUtils.checkPassword(password, digest))
        assertFalse(PasswordUtils.checkPassword("WrongHex", digest))
    }

    @Test
    fun `isSupportedHashFormat and describeHashPrefix reject invalid or plaintext strings`() {
        assertFalse(PasswordUtils.isSupportedHashFormat("plaintext"))
        assertFalse(PasswordUtils.isSupportedHashFormat(""))
        assertFalse(PasswordUtils.checkPassword("plaintext", "plaintext"))
        assertTrue(PasswordUtils.isSupportedHashFormat("\$2b\$12\$abcdefghijklmnopqrstuv"))
        assertEquals("\$2b\$", PasswordUtils.describeHashPrefix("\$2b\$12\$abcdefghijklmnopqrstuv"))
        assertEquals("empty", PasswordUtils.describeHashPrefix(""))
    }
}
