package com.example.myapplication.data.supabase

import android.util.Log
import com.example.myapplication.BuildConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.serializer.KotlinXSerializer
import kotlinx.serialization.json.Json

object SupabaseManager {
    private const val TAG = "SupabaseManager"

    @Volatile
    private var _client: SupabaseClient? = null

    fun isConfigured(): Boolean {
        val url = BuildConfig.SUPABASE_URL.trim()
        val key = BuildConfig.SUPABASE_KEY.trim()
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
                    supabaseUrl = BuildConfig.SUPABASE_URL.trim(),
                    supabaseKey = BuildConfig.SUPABASE_KEY.trim()
                ) {
                    defaultSerializer = KotlinXSerializer(
                        Json {
                            ignoreUnknownKeys = true
                            isLenient = true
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
