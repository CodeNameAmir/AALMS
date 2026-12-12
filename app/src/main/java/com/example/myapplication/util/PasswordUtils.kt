package com.example.myapplication.util

import org.mindrot.jbcrypt.BCrypt
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

object PasswordUtils {

    fun hashPassword(passwordPlain: String): String {
        return BCrypt.hashpw(passwordPlain, BCrypt.gensalt())
    }

    fun checkPassword(passwordPlain: String, storedHash: String): Boolean {
        val trimmedHash = storedHash.trim()
        if (trimmedHash.isBlank()) return false

        // jBCrypt 0.4 only accepts $2a$ and $2$. Normalize $2b$ and $2y$ (identical algorithm for UTF-8) to $2a$.
        val normalizedBcrypt = when {
            trimmedHash.startsWith("\$2b\$") -> "\$2a\$" + trimmedHash.substring(4)
            trimmedHash.startsWith("\$2y\$") -> "\$2a\$" + trimmedHash.substring(4)
            else -> trimmedHash
        }

        if (normalizedBcrypt.startsWith("\$2a\$") || normalizedBcrypt.startsWith("\$2\$")) {
            return try {
                BCrypt.checkpw(passwordPlain, normalizedBcrypt)
            } catch (_: Exception) {
                false
            }
        }

        if (trimmedHash.startsWith("pbkdf2_sha256\$") ||
            trimmedHash.startsWith("\$pbkdf2-sha256\$") ||
            trimmedHash.startsWith("pbkdf2:sha256:")
        ) {
            return checkPbkdf2Sha256(passwordPlain, trimmedHash)
        }

        if (trimmedHash.length == 64 && trimmedHash.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            return constantTimeEquals(sha256Hex(passwordPlain), trimmedHash.lowercase())
        }

        return false
    }

    fun isSupportedHashFormat(storedHash: String): Boolean {
        val h = storedHash.trim()
        return h.startsWith("\$2a\$") ||
            h.startsWith("\$2b\$") ||
            h.startsWith("\$2y\$") ||
            h.startsWith("\$2\$") ||
            h.startsWith("pbkdf2_sha256\$") ||
            h.startsWith("\$pbkdf2-sha256\$") ||
            h.startsWith("pbkdf2:sha256:") ||
            (h.length == 64 && h.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' })
    }

    fun describeHashPrefix(storedHash: String): String {
        val h = storedHash.trim()
        return when {
            h.isEmpty() -> "empty"
            h.startsWith("\$") -> {
                val parts = h.split("\$")
                if (parts.size >= 2 && parts[1].isNotEmpty()) "\$${parts[1]}\$" else "unknown"
            }
            else -> h.take(12)
        }
    }

    private fun checkPbkdf2Sha256(passwordPlain: String, storedHash: String): Boolean {
        return try {
            val parts = storedHash.trimStart('\$').split("\$")
            if (parts.size < 4 && !storedHash.startsWith("pbkdf2:sha256:")) return false

            val iterations: Int
            val saltPart: String
            val hashPart: String
            if (storedHash.startsWith("pbkdf2:sha256:")) {
                // Werkzeug format: pbkdf2:sha256:600000$salt$hex
                val colonAndDollar = storedHash.removePrefix("pbkdf2:sha256:").split("\$")
                if (colonAndDollar.size < 3) return false
                iterations = colonAndDollar[0].toIntOrNull() ?: return false
                saltPart = colonAndDollar[1]
                hashPart = colonAndDollar[2]
            } else {
                iterations = parts[1].toIntOrNull() ?: return false
                saltPart = parts[2]
                hashPart = parts[3]
            }

            val expectedBytes = hexToBytes(hashPart)
                ?: try {
                    Base64.getDecoder().decode(hashPart)
                } catch (_: Exception) {
                    return false
                }

            val candidateSalts = buildList {
                add(saltPart.toByteArray(Charsets.UTF_8))
                try {
                    val decoded = Base64.getDecoder().decode(saltPart)
                    if (!decoded.contentEquals(first())) add(decoded)
                } catch (_: Exception) {
                    // Salt is not base64; UTF-8 bytes already added
                }
            }

            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            candidateSalts.any { saltBytes ->
                val spec = PBEKeySpec(passwordPlain.toCharArray(), saltBytes, iterations, expectedBytes.size * 8)
                val actualBytes = factory.generateSecret(spec).encoded
                MessageDigest.isEqual(actualBytes, expectedBytes)
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun hexToBytes(hex: String): ByteArray? {
        if (hex.length % 2 != 0) return null
        return try {
            ByteArray(hex.length / 2) { i ->
                hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
    }
}
