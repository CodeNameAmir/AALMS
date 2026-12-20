package com.example.myapplication.data.supabase

import android.util.Log
import com.example.myapplication.BuildConfig
import com.example.myapplication.data.model.CloudProvider
import com.example.myapplication.data.model.CloudProviderConfig
import com.example.myapplication.data.model.CloudProviderValidation
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.serializer.KotlinXSerializer
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object SupabaseManager {
    private const val TAG = "SupabaseManager"
    const val DEFAULT_TURNSTILE_SITE_KEY = "0x4AAAAAAG0QV4EkASUoHG5K"
    const val TURNSTILE_BASE_URL = BuildConfig.TURNSTILE_BASE_URL

    private data class CachedClientEntry(
        val url: String,
        val anonKey: String,
        val client: SupabaseClient
    )

    private val clientCache = ConcurrentHashMap<CloudProvider, CachedClientEntry>()
    private val overrides = ConcurrentHashMap<CloudProvider, Pair<String, String>>()

    @Volatile
    private var activeProvider: CloudProvider = CloudProvider.DEFAULT

    fun getActiveProvider(): CloudProvider = activeProvider

    fun setActiveProvider(provider: CloudProvider) {
        activeProvider = provider
    }

    fun getBuildConfigDefault(provider: CloudProvider): CloudProviderConfig {
        return when (provider) {
            CloudProvider.SUPABASE -> CloudProviderConfig(
                provider = CloudProvider.SUPABASE,
                url = BuildConfig.SUPABASE_URL.trim().trimEnd('/'),
                anonKey = BuildConfig.SUPABASE_KEY.trim()
            )
            CloudProvider.ARIANET -> CloudProviderConfig(
                provider = CloudProvider.ARIANET,
                url = BuildConfig.ARIANET_URL.trim().trimEnd('/'),
                anonKey = BuildConfig.ARIANET_ANON_KEY.trim()
            )
        }
    }

    internal fun resolveProviderConfig(
        defaults: CloudProviderConfig,
        overrideUrl: String?,
        overrideAnonKey: String?
    ): CloudProviderConfig {
        val resolvedUrl = overrideUrl?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() }
            ?: defaults.normalizedUrl
        val resolvedKey = overrideAnonKey?.trim()?.takeIf { it.isNotBlank() }
            ?: defaults.normalizedAnonKey
        return CloudProviderConfig(
            provider = defaults.provider,
            url = resolvedUrl,
            anonKey = resolvedKey
        )
    }

    fun updateProviderOverride(provider: CloudProvider, url: String, anonKey: String) {
        val cleanUrl = CloudProviderValidation.normalizeUrl(url)
        val cleanKey = anonKey.trim()
        if (cleanUrl.isBlank() && cleanKey.isBlank()) {
            overrides.remove(provider)
        } else {
            overrides[provider] = cleanUrl to cleanKey
        }
        clientCache.remove(provider)
    }

    fun clearAllOverrides() {
        overrides.clear()
        clientCache.clear()
    }

    fun resetClient(provider: CloudProvider? = null) {
        if (provider == null) {
            clientCache.clear()
        } else {
            clientCache.remove(provider)
        }
    }

    fun getProviderConfig(provider: CloudProvider = activeProvider): CloudProviderConfig {
        val defaults = getBuildConfigDefault(provider)
        val custom = overrides[provider]
        return resolveProviderConfig(
            defaults = defaults,
            overrideUrl = custom?.first,
            overrideAnonKey = custom?.second
        )
    }

    fun getSupabaseUrl(provider: CloudProvider = activeProvider): String =
        getProviderConfig(provider).normalizedUrl

    fun getSupabaseAnonKey(provider: CloudProvider = activeProvider): String =
        getProviderConfig(provider).normalizedAnonKey

    fun getTurnstileSiteKey(provider: CloudProvider = activeProvider): String {
        if (!provider.turnstileEnabled) return ""
        return BuildConfig.TURNSTILE_SITE_KEY.trim().ifBlank { DEFAULT_TURNSTILE_SITE_KEY }
    }

    fun getTurnstileBaseUrl(): String =
        TURNSTILE_BASE_URL.trim().ifBlank { "https://localhost/" }

    fun isConfigured(provider: CloudProvider = activeProvider): Boolean =
        getProviderConfig(provider).isConfigured()

    fun getClient(provider: CloudProvider = activeProvider): SupabaseClient? {
        val config = getProviderConfig(provider)
        if (!config.isConfigured()) {
            try {
                Log.w(TAG, "${provider.shortLabel} cloud profile is not configured.")
            } catch (_: RuntimeException) {
                // Ignore in local JVM tests
            }
            return null
        }

        val existing = clientCache[provider]
        if (existing != null &&
            existing.url == config.normalizedUrl &&
            existing.anonKey == config.normalizedAnonKey
        ) {
            return existing.client
        }

        return synchronized(this) {
            val rechecked = clientCache[provider]
            if (rechecked != null &&
                rechecked.url == config.normalizedUrl &&
                rechecked.anonKey == config.normalizedAnonKey
            ) {
                return@synchronized rechecked.client
            }
            try {
                requireHttpsUrl(config.normalizedUrl)
                val created = createSupabaseClient(
                    supabaseUrl = config.normalizedUrl,
                    supabaseKey = config.normalizedAnonKey
                ) {
                    httpEngine = OkHttp.create {
                        config {
                            retryOnConnectionFailure(true)
                            connectTimeout(15, TimeUnit.SECONDS)
                            readTimeout(30, TimeUnit.SECONDS)
                            writeTimeout(20, TimeUnit.SECONDS)
                        }
                    }
                    defaultSerializer = KotlinXSerializer(
                        Json {
                            ignoreUnknownKeys = true
                            isLenient = false
                            coerceInputValues = true
                            encodeDefaults = true
                        }
                    )
                    install(Postgrest)
                }
                clientCache[provider] = CachedClientEntry(
                    url = config.normalizedUrl,
                    anonKey = config.normalizedAnonKey,
                    client = created
                )
                try {
                    Log.d(TAG, "Cloud client initialized for ${provider.id}")
                } catch (_: RuntimeException) {
                    // Ignore in local JVM tests
                }
                created
            } catch (e: Exception) {
                try {
                    Log.e(TAG, "Failed to initialize cloud client for ${provider.id}", e)
                } catch (_: RuntimeException) {
                    // Ignore in local JVM tests
                }
                null
            }
        }
    }
}
