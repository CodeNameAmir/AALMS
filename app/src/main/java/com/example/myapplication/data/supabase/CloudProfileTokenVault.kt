package com.example.myapplication.data.supabase

import com.example.myapplication.data.model.CloudProvider
import com.example.myapplication.util.TokenCipher
import com.example.myapplication.util.TokenDecryptResult

/**
 * Pure-JVM storage contract backing per-provider encrypted cloud session tokens.
 * Implemented by DataStore in UserManager and by an in-memory map in JVM unit tests.
 */
interface ProviderTokenBackingStore {
    suspend fun read(key: String): String?
    suspend fun write(key: String, value: String)
    suspend fun remove(key: String)
}

/**
 * Enforces strict per-provider token key isolation and encryption at rest.
 *
 * `SUPABASE` retains `"supabase_token"` for seamless migration of existing installs.
 * `ARIANET` uses a completely separate `"arianet_token"` entry.
 */
class CloudProfileTokenVault(
    private val backingStore: ProviderTokenBackingStore,
    private val tokenCipher: TokenCipher
) {
    fun storageKeyFor(provider: CloudProvider): String = when (provider) {
        CloudProvider.SUPABASE -> SUPABASE_TOKEN_KEY_NAME
        CloudProvider.ARIANET -> ARIANET_TOKEN_KEY_NAME
    }

    fun encryptForStorage(rawToken: String): String? {
        if (rawToken.isBlank()) return null
        return try {
            tokenCipher.encrypt(rawToken)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun saveToken(provider: CloudProvider, rawToken: String?) {
        val key = storageKeyFor(provider)
        val clean = rawToken?.trim().orEmpty()
        if (clean.isBlank()) {
            backingStore.remove(key)
            return
        }
        val encrypted = encryptForStorage(clean)
        if (encrypted != null) {
            backingStore.write(key, encrypted)
        } else {
            backingStore.remove(key)
        }
    }

    suspend fun readToken(provider: CloudProvider): String? {
        val key = storageKeyFor(provider)
        val stored = backingStore.read(key)?.takeIf { it.isNotBlank() } ?: return null
        return when (val result = tokenCipher.decrypt(stored)) {
            is TokenDecryptResult.Encrypted -> result.plaintext.takeIf { it.isNotBlank() }
            is TokenDecryptResult.LegacyPlaintext -> {
                val plaintext = result.plaintext.takeIf { it.isNotBlank() } ?: return null
                // Migrate legacy plaintext token to encrypted storage under the same provider key.
                val reEncrypted = encryptForStorage(plaintext)
                if (reEncrypted != null) {
                    try {
                        if (backingStore.read(key) == stored) {
                            backingStore.write(key, reEncrypted)
                        }
                    } catch (_: Exception) {
                        // Keep returning decrypted legacy token for this session.
                    }
                }
                plaintext
            }
            is TokenDecryptResult.Failed -> {
                try {
                    backingStore.remove(key)
                } catch (_: Exception) {
                    // ignore
                }
                null
            }
        }
    }

    suspend fun clearToken(provider: CloudProvider) {
        backingStore.remove(storageKeyFor(provider))
    }

    companion object {
        const val SUPABASE_TOKEN_KEY_NAME = "supabase_token"
        const val ARIANET_TOKEN_KEY_NAME = "arianet_token"
    }
}
