package com.example.myapplication.data.model

import java.net.URI
import java.util.Locale

enum class CloudProvider(
    val id: String,
    val label: String,
    val shortLabel: String,
    val publicSignupEnabled: Boolean,
    val turnstileEnabled: Boolean,
    val placeholderUrl: String,
    val placeholderAnonKey: String,
    val adminOnlyNotice: String?
) {
    SUPABASE(
        id = "supabase",
        label = "Supabase (Global)",
        shortLabel = "Supabase",
        publicSignupEnabled = true,
        turnstileEnabled = true,
        placeholderUrl = "https://YOUR_PROJECT_REF.supabase.co",
        placeholderAnonKey = "your_supabase_anon_key",
        adminOnlyNotice = null
    ),
    ARIANET(
        id = "arianet",
        label = "Arianet (Iran)",
        shortLabel = "Arianet",
        publicSignupEnabled = true,
        turnstileEnabled = true,
        placeholderUrl = "https://<project-ref>.baas.arianet.app",
        placeholderAnonKey = "your_arianet_anon_key",
        adminOnlyNotice = null
    );

    companion object {
        val DEFAULT: CloudProvider = SUPABASE

        fun fromKey(raw: String?): CloudProvider {
            val normalized = raw?.trim()?.lowercase(Locale.US).orEmpty()
            return entries.firstOrNull {
                it.id == normalized || it.name.lowercase(Locale.US) == normalized
            } ?: DEFAULT
        }
    }
}

data class CloudProviderConfig(
    val provider: CloudProvider,
    val url: String = "",
    val anonKey: String = ""
) {
    val normalizedUrl: String
        get() = url.trim().trimEnd('/')

    val normalizedAnonKey: String
        get() = anonKey.trim()

    fun isConfigured(): Boolean =
        CloudProviderValidation.isValidHttpsEndpoint(normalizedUrl) &&
            CloudProviderValidation.isValidAnonKey(normalizedAnonKey)
}

object CloudProviderValidation {
    private val PLACEHOLDER_MARKERS = listOf(
        "<project-ref>",
        "your_project_ref",
        "your-project-ref",
        "example.com"
    )

    fun normalizeUrl(raw: String): String = raw.trim().trimEnd('/')

    fun isValidHttpsEndpoint(rawUrl: String): Boolean {
        val trimmed = normalizeUrl(rawUrl)
        if (trimmed.isBlank()) return false
        if (trimmed.any { it.isWhitespace() }) return false
        val lower = trimmed.lowercase(Locale.US)
        if (PLACEHOLDER_MARKERS.any { lower.contains(it) }) return false
        return try {
            val uri = URI(trimmed)
            uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    fun isValidAnonKey(rawKey: String): Boolean {
        val trimmed = rawKey.trim()
        if (trimmed.isBlank()) return false
        if (trimmed.any { it.isWhitespace() }) return false
        val lower = trimmed.lowercase(Locale.US)
        if (lower.startsWith("your_")) return false
        if (lower.contains("<") && lower.contains(">")) return false
        if (looksLikeServiceRoleKey(trimmed)) return false
        return true
    }

    /**
     * Best-effort guard to discourage pasting privileged service_role keys into client settings.
     * Supports both `sb_secret_` prefix and JWT payload role inspection (without signature verification).
     */
    fun looksLikeServiceRoleKey(rawKey: String): Boolean {
        val trimmed = rawKey.trim()
        if (trimmed.startsWith("sb_secret_", ignoreCase = true)) return true
        val parts = trimmed.split('.')
        if (parts.size == 3) {
            return try {
                val decoded = decodeBase64Url(parts[1])
                decoded.contains("\"role\":\"service_role\"", ignoreCase = true) ||
                    decoded.contains("\"role\": \"service_role\"", ignoreCase = true)
            } catch (_: Exception) {
                false
            }
        }
        return false
    }

    private fun decodeBase64Url(input: String): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val normalized = input.replace('-', '+').replace('_', '/').trimEnd('=')
        val out = ArrayList<Byte>((normalized.length * 3) / 4)
        var buffer = 0
        var bitsCollected = 0
        for (ch in normalized) {
            val idx = alphabet.indexOf(ch)
            if (idx < 0) continue
            buffer = (buffer shl 6) or idx
            bitsCollected += 6
            if (bitsCollected >= 8) {
                bitsCollected -= 8
                out.add(((buffer shr bitsCollected) and 0xFF).toByte())
            }
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    fun validateCustomOverride(url: String, anonKey: String): String? {
        val cleanUrl = url.trim()
        val cleanKey = anonKey.trim()
        if (cleanUrl.isBlank() && cleanKey.isBlank()) return null
        if (cleanUrl.isNotBlank() && !isValidHttpsEndpoint(cleanUrl)) {
            return "Endpoint URL must be a valid https:// URL without placeholders or spaces."
        }
        if (cleanKey.isNotBlank()) {
            if (looksLikeServiceRoleKey(cleanKey)) {
                return "Never enter a service_role or secret key in the Android app. Use the public anon key only."
            }
            if (!isValidAnonKey(cleanKey)) {
                return "Public anon key is invalid or still contains a placeholder value."
            }
        }
        return null
    }
}

object CloudAuthPolicy {
    fun shouldMountTurnstile(provider: CloudProvider): Boolean = provider.turnstileEnabled
    fun canShowSignUp(provider: CloudProvider): Boolean = provider.publicSignupEnabled
    fun canShowOtpVerification(provider: CloudProvider): Boolean = provider.publicSignupEnabled
    fun canResendOtp(provider: CloudProvider): Boolean = provider.publicSignupEnabled
}
