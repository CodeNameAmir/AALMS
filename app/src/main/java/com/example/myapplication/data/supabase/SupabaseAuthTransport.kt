package com.example.myapplication.data.supabase

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.EOFException
import java.io.IOException
import java.util.concurrent.TimeUnit

data class HttpResponseData(
    val statusCode: Int,
    val body: String
)

interface SupabaseHttpTransport {
    suspend fun postJson(
        url: String,
        headers: Map<String, String>,
        jsonBody: String
    ): HttpResponseData
}

interface SupabaseConfigProvider {
    fun isConfigured(): Boolean
    fun supabaseUrl(): String
    fun anonKey(): String

    fun isConfigured(provider: com.example.myapplication.data.model.CloudProvider): Boolean = isConfigured()
    fun supabaseUrl(provider: com.example.myapplication.data.model.CloudProvider): String = supabaseUrl()
    fun anonKey(provider: com.example.myapplication.data.model.CloudProvider): String = anonKey()
}

object BuildConfigSupabaseConfigProvider : SupabaseConfigProvider {
    override fun isConfigured(): Boolean = SupabaseManager.isConfigured()
    override fun supabaseUrl(): String = SupabaseManager.getSupabaseUrl()
    override fun anonKey(): String = SupabaseManager.getSupabaseAnonKey()

    override fun isConfigured(provider: com.example.myapplication.data.model.CloudProvider): Boolean =
        SupabaseManager.isConfigured(provider)

    override fun supabaseUrl(provider: com.example.myapplication.data.model.CloudProvider): String =
        SupabaseManager.getSupabaseUrl(provider)

    override fun anonKey(provider: com.example.myapplication.data.model.CloudProvider): String =
        SupabaseManager.getSupabaseAnonKey(provider)
}

class KtorSupabaseHttpTransport : SupabaseHttpTransport {
    private val client by lazy {
        HttpClient(OkHttp) {
            expectSuccess = false
            engine {
                config {
                    retryOnConnectionFailure(true)
                    connectTimeout(15, TimeUnit.SECONDS)
                    readTimeout(25, TimeUnit.SECONDS)
                    writeTimeout(20, TimeUnit.SECONDS)
                }
            }
            install(HttpTimeout) {
                requestTimeoutMillis = 25_000
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = 25_000
            }
        }
    }

    override suspend fun postJson(
        url: String,
        headers: Map<String, String>,
        jsonBody: String
    ): HttpResponseData {
        requireHttpsUrl(url)
        var lastException: Exception? = null
        repeat(2) { attempt ->
            try {
                val response = client.post(url) {
                    contentType(ContentType.Application.Json)
                    headers.forEach { (key, value) ->
                        if (!key.equals("Content-Type", ignoreCase = true)) {
                            header(key, value)
                        }
                    }
                    setBody(jsonBody)
                }
                return HttpResponseData(
                    statusCode = response.status.value,
                    body = response.bodyAsText()
                )
            } catch (e: Exception) {
                lastException = e
                val isTransientEof = e is EOFException ||
                    e is IOException ||
                    (e.message?.contains("Not enough data available", ignoreCase = true) == true)
                if (!isTransientEof || attempt == 1) {
                    throw e
                }
            }
        }
        throw lastException ?: IOException("Request failed")
    }
}

internal fun requireHttpsUrl(url: String) {
    val parsed = try {
        java.net.URI(url.trim())
    } catch (_: Exception) {
        throw SecurityException("Refusing invalid Supabase request URL")
    }
    val scheme = parsed.scheme
    val host = parsed.host
    if (!scheme.equals("https", ignoreCase = true) || host.isNullOrBlank()) {
        throw SecurityException("Refusing non-HTTPS Supabase request URL")
    }
}

sealed class SupabaseSignupResult {
    data class VerificationPending(
        val email: String,
        val username: String,
        val message: String,
        val isDeliveryFailure: Boolean = false,
        val code: String? = null
    ) : SupabaseSignupResult()

    data class Failure(
        val message: String,
        val code: String? = null
    ) : SupabaseSignupResult()
}

sealed class SupabaseVerifyEmailResult {
    data class Success(val message: String) : SupabaseVerifyEmailResult()
    data class Failure(
        val message: String,
        val code: String? = null
    ) : SupabaseVerifyEmailResult()
}

sealed class SupabaseResendOtpResult {
    data class Success(val message: String) : SupabaseResendOtpResult()
    data class Failure(
        val message: String,
        val code: String? = null
    ) : SupabaseResendOtpResult()
}

@Serializable
data class PublicAuthResponseDto(
    @SerialName("ok") val ok: Boolean? = null,
    @SerialName("verification_pending") val verificationPending: Boolean = false,
    @SerialName("email") val email: String? = null,
    @SerialName("username") val username: String? = null,
    @SerialName("code") val code: String? = null,
    @SerialName("message") val message: String? = null,
    @SerialName("error") val error: String? = null
)

@Serializable
data class LbVerifyEmailResponseDto(
    @SerialName("ok") val ok: Boolean = false,
    @SerialName("verified") val verified: Boolean = false,
    @SerialName("code") val code: String? = null,
    @SerialName("message") val message: String? = null
)

@Serializable
data class PostgrestErrorDto(
    @SerialName("code") val code: String? = null,
    @SerialName("message") val message: String? = null,
    @SerialName("details") val details: String? = null,
    @SerialName("hint") val hint: String? = null
)

internal fun safeLogError(tag: String, message: String, throwable: Throwable? = null) {
    try {
        if (throwable != null) {
            android.util.Log.e(tag, message, throwable)
        } else {
            android.util.Log.e(tag, message)
        }
    } catch (_: Throwable) {
        // Ignore in local JVM unit tests where android.util.Log is not mocked.
    }
}
