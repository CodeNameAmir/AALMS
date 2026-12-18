package com.example.myapplication.data.supabase

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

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
}

object BuildConfigSupabaseConfigProvider : SupabaseConfigProvider {
    override fun isConfigured(): Boolean = SupabaseManager.isConfigured()
    override fun supabaseUrl(): String = SupabaseManager.getSupabaseUrl()
    override fun anonKey(): String = SupabaseManager.getSupabaseAnonKey()
}

class KtorSupabaseHttpTransport : SupabaseHttpTransport {
    private val client by lazy {
        HttpClient(CIO) {
            expectSuccess = false
            install(HttpTimeout) {
                requestTimeoutMillis = 20_000
                connectTimeoutMillis = 12_000
                socketTimeoutMillis = 20_000
            }
        }
    }

    override suspend fun postJson(
        url: String,
        headers: Map<String, String>,
        jsonBody: String
    ): HttpResponseData {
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
