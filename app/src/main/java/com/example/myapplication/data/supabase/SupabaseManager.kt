package com.example.myapplication.data.supabase

import android.util.Log
import com.example.myapplication.BuildConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.serializer.KotlinXSerializer
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.serialization.json.Json
import java.util.concurrent.TimeUnit

object SupabaseManager {
    private const val TAG = "SupabaseManager"
    const val DEFAULT_TURNSTILE_SITE_KEY = "0x4AAAAAAG0QV4EkASUoHG5K"
    const val TURNSTILE_BASE_URL = BuildConfig.TURNSTILE_BASE_URL

    @Volatile
    private var _client: SupabaseClient? = null

    fun getSupabaseUrl(): String = BuildConfig.SUPABASE_URL.trim().trimEnd('/')

    fun getSupabaseAnonKey(): String = BuildConfig.SUPABASE_KEY.trim()

    fun getTurnstileSiteKey(): String =
        BuildConfig.TURNSTILE_SITE_KEY.trim().ifBlank { DEFAULT_TURNSTILE_SITE_KEY }

    fun getTurnstileBaseUrl(): String =
        TURNSTILE_BASE_URL.trim().ifBlank { "https://localhost/" }

    fun isConfigured(): Boolean {
        val url = getSupabaseUrl()
        val key = getSupabaseAnonKey()
        return url.isNotBlank() &&
            key.isNotBlank() &&
            !key.startsWith("your_")
    }

    fun getClient(): SupabaseClient? {
        if (!isConfigured()) {
            Log.w(TAG, "Supabase is not configured; set SUPABASE_KEY in Secrets panel.")
            return null
        }
        return _client ?: synchronized(this) {
            _client ?: try {
                createSupabaseClient(
                    supabaseUrl = getSupabaseUrl(),
                    supabaseKey = getSupabaseAnonKey()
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
                }.also {
                    _client = it
                    Log.d(TAG, "SupabaseClient initialized")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to initialize SupabaseClient", e)
                null
            }
        }
    }
}
