package com.example.myapplication.data.supabase

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SupabaseLogServiceTest {

    private class RecordingHttpTransport(
        private val responder: (url: String, headers: Map<String, String>, body: String) -> HttpResponseData
    ) : SupabaseHttpTransport {
        var lastUrl: String? = null
        var lastHeaders: Map<String, String> = emptyMap()
        var lastBody: String? = null

        override suspend fun postJson(
            url: String,
            headers: Map<String, String>,
            jsonBody: String
        ): HttpResponseData {
            lastUrl = url
            lastHeaders = headers
            lastBody = jsonBody
            return responder(url, headers, jsonBody)
        }
    }

    private val testConfigProvider = object : SupabaseConfigProvider {
        override fun isConfigured(): Boolean = true
        override fun supabaseUrl(): String = "https://example.supabase.co"
        override fun anonKey(): String = "anon-test-key"
    }

    private fun createService(transport: SupabaseHttpTransport): SupabaseLogService {
        return SupabaseLogService(
            httpTransport = transport,
            configProvider = testConfigProvider
        )
    }

    @Test
    fun `formatSupabaseError translates invalid credentials cleanly`() {
        val service = SupabaseLogService()
        val raw = """
            Invalid username or password
            URL: https://example.supabase.co/rest/v1/rpc/lb_login
            Headers: {Authorization=[Bearer secret], apikey=[secret]}
        """.trimIndent()

        val formatted = service.formatSupabaseError(RuntimeException(raw), "lb_login")

        assertTrue(formatted.contains("Invalid username or password"))
        assertFalse(formatted.contains("Headers:"))
        assertFalse(formatted.contains("Authorization="))
        assertFalse(formatted.contains("https://example.supabase.co"))
    }

    @Test
    fun `formatSupabaseError translates RATE_LIMITED`() {
        val service = SupabaseLogService()
        val raw = """
            RATE_LIMITED: Too many attempts
            URL: https://example.supabase.co/rest/v1/rpc/lb_login
            Headers: {apikey=[secret]}
        """.trimIndent()

        val formatted = service.formatSupabaseError(RuntimeException(raw), "lb_login")

        assertTrue(formatted.contains("Too many requests", ignoreCase = true))
        assertFalse(formatted.contains("Headers:"))
        assertFalse(formatted.contains("https://example.supabase.co"))
    }

    @Test
    fun `formatSupabaseError translates PASSWORD_CHANGE_REQUIRED`() {
        val service = SupabaseLogService()
        val raw = """
            PASSWORD_CHANGE_REQUIRED
            URL: https://example.supabase.co/rest/v1/rpc/lb_get_workspace
        """.trimIndent()

        val formatted = service.formatSupabaseError(RuntimeException(raw), "lb_get_workspace")

        assertTrue(formatted.contains("Password change is required", ignoreCase = true))
        assertFalse(formatted.contains("https://example.supabase.co"))
    }

    @Test
    fun `formatSupabaseError translates UNAUTHORIZED session expired`() {
        val service = SupabaseLogService()
        val raw = """
            UNAUTHORIZED: Session expired
            URL: https://example.supabase.co/rest/v1/rpc/lb_get_workspace
            Headers: {apikey=[secret]}
        """.trimIndent()

        val formatted = service.formatSupabaseError(RuntimeException(raw), "lb_get_workspace")

        assertTrue(formatted.contains("Session expired or invalid", ignoreCase = true))
        assertFalse(formatted.contains("Headers:"))
    }

    @Test
    fun `formatSupabaseError translates PGRST202 missing RPC`() {
        val service = SupabaseLogService()
        val raw = """
            Could not find the function public.lb_login(p_password, p_username) in the schema cache
            Code: PGRST202
            URL: https://example.supabase.co/rest/v1/rpc/lb_login
            Headers: {Authorization=[Bearer secret]}
        """.trimIndent()

        val formatted = service.formatSupabaseError(RuntimeException(raw), "lb_login")

        assertTrue(formatted.contains("lb_login"))
        assertTrue(formatted.contains("not found", ignoreCase = true))
        assertFalse(formatted.contains("Headers:"))
        assertFalse(formatted.contains("https://example.supabase.co"))
    }

    @Test
    fun `formatSupabaseError translates 42501 and strips URL and Headers`() {
        val service = SupabaseLogService()
        val raw = """
            permission denied for table users
            Code: 42501
            URL: https://example.supabase.co/rest/v1/users
            Headers: {Authorization=[Bearer secret], apikey=[secret]}
        """.trimIndent()

        val formatted = service.formatSupabaseError(RuntimeException(raw), "lb_login")

        assertTrue(formatted.contains("42501"))
        assertTrue(formatted.contains("lb_login"))
        assertFalse(formatted.contains("Headers:"))
        assertFalse(formatted.contains("Authorization="))
        assertFalse(formatted.contains("https://example.supabase.co"))
    }

    @Test
    fun `formatSupabaseError strips URL and Headers on generic error`() {
        val service = SupabaseLogService()
        val raw = """
            invalid input syntax for type uuid
            URL: https://example.supabase.co/rest/v1/rpc/lb_create_log
            Headers: {Authorization=[Bearer abc]}
        """.trimIndent()

        val formatted = service.formatSupabaseError(RuntimeException(raw), "lb_create_log")

        assertTrue(formatted.contains("invalid input syntax for type uuid"))
        assertFalse(formatted.contains("Headers:"))
        assertFalse(formatted.contains("Authorization="))
    }

    @Test
    fun `formatSupabaseError translates wrapped network and timeout exceptions cleanly`() {
        val service = SupabaseLogService()
        val wrapped = RuntimeException(
            "Request failed\nURL: https://example.supabase.co/rest/v1/rpc/lb_get_workspace",
            java.net.UnknownHostException("Unable to resolve host \"example.supabase.co\"")
        )

        val formatted = service.formatSupabaseError(wrapped, "lb_get_workspace")

        assertTrue(formatted.contains("Cannot reach Supabase server", ignoreCase = true))
        assertFalse(formatted.contains("https://example.supabase.co"))
    }

    @Test
    fun `formatSupabaseError translates unresolved address or timeout messages`() {
        val service = SupabaseLogService()
        val timeout = RuntimeException("ConnectTimeoutException: Connection timed out after 10000 ms")

        val formatted = service.formatSupabaseError(timeout, "lb_me")

        assertTrue(formatted.contains("Cannot reach Supabase server", ignoreCase = true))
    }

    @Test
    fun `formatSupabaseError translates EOFException Not enough data available cleanly`() {
        val service = SupabaseLogService()
        val eof = java.io.EOFException("Not enough data available")

        val formatted = service.formatSupabaseError(eof, "lb_login")

        assertTrue(formatted.contains("Cannot reach Supabase server", ignoreCase = true))
        assertFalse(formatted.contains("Not enough data available", ignoreCase = true))
    }

    @Test
    fun `formatSupabaseError translates duplicate username errors cleanly`() {
        val service = SupabaseLogService()
        val raw = """
            Username already exists
            Code: 23505
            URL: https://example.supabase.co/rest/v1/rpc/lb_register
            Headers: {Authorization=[Bearer secret]}
        """.trimIndent()

        val formatted = service.formatSupabaseError(RuntimeException(raw), "lb_register")

        assertTrue(formatted.contains("already exists", ignoreCase = true))
        assertFalse(formatted.contains("Headers:"))
        assertFalse(formatted.contains("https://example.supabase.co"))
    }

    @Test
    fun `formatSupabaseError translates RATE_LIMITED on lb_register cleanly`() {
        val service = SupabaseLogService()
        val raw = """
            RATE_LIMITED: Too many registration attempts. Please try again later.
            Code: P0001
            URL: https://example.supabase.co/rest/v1/rpc/lb_register
            Headers: {Authorization=[Bearer secret], apikey=[secret]}
        """.trimIndent()

        val formatted = service.formatSupabaseError(RuntimeException(raw), "lb_register")

        assertTrue(formatted.contains("Too many requests", ignoreCase = true))
        assertFalse(formatted.contains("Headers:"))
        assertFalse(formatted.contains("https://example.supabase.co"))
    }

    @Test
    fun `lb_login returns success and sends p_username for email or username`() = runBlocking {
        val transport = RecordingHttpTransport { _, _, _ ->
            HttpResponseData(
                statusCode = 200,
                body = """
                    {
                      "token": "lbs_session_token_123",
                      "user": {
                        "id": "user-uuid-1",
                        "username": "alice",
                        "must_change_password": false
                      }
                    }
                """.trimIndent()
            )
        }
        val service = createService(transport)

        val result = service.login("alice@example.com", "secret123")

        assertTrue(result is SupabaseLoginResult.Success)
        val success = result as SupabaseLoginResult.Success
        assertEquals("lbs_session_token_123", success.sessionToken)
        assertEquals("alice", success.user.username)
        assertEquals("https://example.supabase.co/rest/v1/rpc/lb_login", transport.lastUrl)
        assertEquals("anon-test-key", transport.lastHeaders["apikey"])
        assertEquals("Bearer anon-test-key", transport.lastHeaders["Authorization"])
        val sent = Json.parseToJsonElement(transport.lastBody!!).jsonObject
        assertEquals("alice@example.com", sent["p_username"]?.jsonPrimitive?.content)
        assertEquals("secret123", sent["p_password"]?.jsonPrimitive?.content)
    }

    @Test
    fun `lb_login returning EMAIL_NOT_VERIFIED flags unverified account`() = runBlocking {
        val transport = RecordingHttpTransport { _, _, _ ->
            HttpResponseData(
                statusCode = 400,
                body = """
                    {
                      "code": "P0001",
                      "message": "EMAIL_NOT_VERIFIED: Please verify your email before signing in."
                    }
                """.trimIndent()
            )
        }
        val service = createService(transport)

        val result = service.login("alice@example.com", "secret123")

        assertTrue(result is SupabaseLoginResult.Failure)
        val failure = result as SupabaseLoginResult.Failure
        assertTrue(failure.isEmailNotVerified)
        assertEquals("Please verify your email before signing in.", failure.message)
    }

    @Test
    fun `public-auth signup 201 returns VerificationPending with prefilled email`() = runBlocking {
        val transport = RecordingHttpTransport { _, _, _ ->
            HttpResponseData(
                statusCode = 201,
                body = """
                    {
                      "ok": true,
                      "verification_pending": true,
                      "email": "alice@example.com",
                      "username": "alice",
                      "message": "Account created. Enter the 6-digit code sent to alice@example.com."
                    }
                """.trimIndent()
            )
        }
        val service = createService(transport)

        val result = service.signupWithTurnstile(
            email = "alice@example.com",
            username = "alice",
            passwordPlain = "password123",
            turnstileToken = "cf-token-abc"
        )

        assertTrue(result is SupabaseSignupResult.VerificationPending)
        val pending = result as SupabaseSignupResult.VerificationPending
        assertEquals("alice@example.com", pending.email)
        assertEquals("alice", pending.username)
        assertFalse(pending.isDeliveryFailure)
        assertTrue(pending.message.contains("6-digit code"))
        assertEquals("https://example.supabase.co/functions/v1/public-auth", transport.lastUrl)
        assertEquals("anon-test-key", transport.lastHeaders["apikey"])
        val sent = Json.parseToJsonElement(transport.lastBody!!).jsonObject
        assertEquals("signup", sent["action"]?.jsonPrimitive?.content)
        assertEquals("cf-token-abc", sent["turnstile_token"]?.jsonPrimitive?.content)
    }

    @Test
    fun `public-auth signup 400 CAPTCHA_FAILED returns Failure`() = runBlocking {
        val transport = RecordingHttpTransport { _, _, _ ->
            HttpResponseData(
                statusCode = 400,
                body = """
                    {
                      "ok": false,
                      "code": "CAPTCHA_FAILED",
                      "message": "Turnstile verification failed. Please try again."
                    }
                """.trimIndent()
            )
        }
        val service = createService(transport)

        val result = service.signupWithTurnstile(
            email = "alice@example.com",
            username = "alice",
            passwordPlain = "password123",
            turnstileToken = "bad-token"
        )

        assertTrue(result is SupabaseSignupResult.Failure)
        val failure = result as SupabaseSignupResult.Failure
        assertEquals("CAPTCHA_FAILED", failure.code)
        assertEquals("Turnstile verification failed. Please try again.", failure.message)
    }

    @Test
    fun `public-auth signup 409 EMAIL_PENDING_VERIFICATION returns VerificationPending`() = runBlocking {
        val transport = RecordingHttpTransport { _, _, _ ->
            HttpResponseData(
                statusCode = 409,
                body = """
                    {
                      "ok": false,
                      "code": "EMAIL_PENDING_VERIFICATION",
                      "verification_pending": true,
                      "email": "alice@example.com",
                      "message": "Account already awaits verification. Enter your code or resend."
                    }
                """.trimIndent()
            )
        }
        val service = createService(transport)

        val result = service.signupWithTurnstile(
            email = "alice@example.com",
            username = "alice",
            passwordPlain = "password123",
            turnstileToken = "cf-token-123"
        )

        assertTrue(result is SupabaseSignupResult.VerificationPending)
        val pending = result as SupabaseSignupResult.VerificationPending
        assertEquals("EMAIL_PENDING_VERIFICATION", pending.code)
        assertEquals("alice@example.com", pending.email)
        assertFalse(pending.isDeliveryFailure)
    }

    @Test
    fun `public-auth signup 502 EMAIL_DELIVERY_FAILED returns VerificationPending with delivery failure flag`() = runBlocking {
        val transport = RecordingHttpTransport { _, _, _ ->
            HttpResponseData(
                statusCode = 502,
                body = """
                    {
                      "ok": false,
                      "code": "EMAIL_DELIVERY_FAILED",
                      "verification_pending": true,
                      "email": "alice@example.com",
                      "username": "alice",
                      "message": "Account created, but email delivery failed. Please resend the verification code."
                    }
                """.trimIndent()
            )
        }
        val service = createService(transport)

        val result = service.signupWithTurnstile(
            email = "alice@example.com",
            username = "alice",
            passwordPlain = "password123",
            turnstileToken = "cf-token-123"
        )

        assertTrue(result is SupabaseSignupResult.VerificationPending)
        val pending = result as SupabaseSignupResult.VerificationPending
        assertEquals("EMAIL_DELIVERY_FAILED", pending.code)
        assertTrue(pending.isDeliveryFailure)
        assertEquals("alice@example.com", pending.email)
    }

    @Test
    fun `lb_verify_email returns Success when ok is true`() = runBlocking {
        val transport = RecordingHttpTransport { _, _, _ ->
            HttpResponseData(
                statusCode = 200,
                body = """
                    {
                      "ok": true,
                      "verified": true,
                      "message": "Email verified successfully. You may now sign in."
                    }
                """.trimIndent()
            )
        }
        val service = createService(transport)

        val result = service.verifyEmailOtp("alice@example.com", "123456")

        assertTrue(result is SupabaseVerifyEmailResult.Success)
        val success = result as SupabaseVerifyEmailResult.Success
        assertEquals("Email verified successfully. You may now sign in.", success.message)
        assertEquals("https://example.supabase.co/rest/v1/rpc/lb_verify_email", transport.lastUrl)
        assertEquals("anon-test-key", transport.lastHeaders["apikey"])
        assertEquals("Bearer anon-test-key", transport.lastHeaders["Authorization"])
        val sent = Json.parseToJsonElement(transport.lastBody!!).jsonObject
        assertEquals("alice@example.com", sent["p_email"]?.jsonPrimitive?.content)
        assertEquals("123456", sent["p_code"]?.jsonPrimitive?.content)
    }

    @Test
    fun `lb_verify_email handles INVALID_OTP`() = runBlocking {
        val transport = RecordingHttpTransport { _, _, _ ->
            HttpResponseData(
                statusCode = 200,
                body = """
                    {
                      "ok": false,
                      "code": "INVALID_OTP",
                      "message": "Invalid verification code."
                    }
                """.trimIndent()
            )
        }
        val service = createService(transport)

        val result = service.verifyEmailOtp("alice@example.com", "000000")

        assertTrue(result is SupabaseVerifyEmailResult.Failure)
        val failure = result as SupabaseVerifyEmailResult.Failure
        assertEquals("INVALID_OTP", failure.code)
        assertEquals("Invalid verification code.", failure.message)
    }

    @Test
    fun `lb_verify_email handles OTP_EXPIRED`() = runBlocking {
        val transport = RecordingHttpTransport { _, _, _ ->
            HttpResponseData(
                statusCode = 200,
                body = """
                    {
                      "ok": false,
                      "code": "OTP_EXPIRED",
                      "message": "Verification code has expired. Please request a new one."
                    }
                """.trimIndent()
            )
        }
        val service = createService(transport)

        val result = service.verifyEmailOtp("alice@example.com", "654321")

        assertTrue(result is SupabaseVerifyEmailResult.Failure)
        val failure = result as SupabaseVerifyEmailResult.Failure
        assertEquals("OTP_EXPIRED", failure.code)
        assertTrue(failure.message.contains("expired", ignoreCase = true))
    }

    @Test
    fun `lb_verify_email handles OTP_LOCKED`() = runBlocking {
        val transport = RecordingHttpTransport { _, _, _ ->
            HttpResponseData(
                statusCode = 200,
                body = """
                    {
                      "ok": false,
                      "code": "OTP_LOCKED",
                      "message": "Too many failed verification attempts. Please request a new code."
                    }
                """.trimIndent()
            )
        }
        val service = createService(transport)

        val result = service.verifyEmailOtp("alice@example.com", "111111")

        assertTrue(result is SupabaseVerifyEmailResult.Failure)
        val failure = result as SupabaseVerifyEmailResult.Failure
        assertEquals("OTP_LOCKED", failure.code)
        assertTrue(failure.message.contains("request a new code", ignoreCase = true))
    }

    @Test
    fun `lb_verify_email handles PostgREST RATE_LIMITED error`() = runBlocking {
        val transport = RecordingHttpTransport { _, _, _ ->
            HttpResponseData(
                statusCode = 400,
                body = """
                    {
                      "code": "P0001",
                      "message": "RATE_LIMITED: Too many OTP verification attempts."
                    }
                """.trimIndent()
            )
        }
        val service = createService(transport)

        val result = service.verifyEmailOtp("alice@example.com", "111111")

        assertTrue(result is SupabaseVerifyEmailResult.Failure)
        val failure = result as SupabaseVerifyEmailResult.Failure
        assertEquals("RATE_LIMITED", failure.code)
        assertTrue(failure.message.contains("Too many", ignoreCase = true))
    }

    @Test
    fun `public-auth resend_otp 200 returns Success`() = runBlocking {
        val transport = RecordingHttpTransport { _, _, _ ->
            HttpResponseData(
                statusCode = 200,
                body = """
                    {
                      "ok": true,
                      "message": "If an unverified account exists for that email, a new code has been sent."
                    }
                """.trimIndent()
            )
        }
        val service = createService(transport)

        val result = service.resendVerificationOtp(
            email = "alice@example.com",
            turnstileToken = "cf-resend-token"
        )

        assertTrue(result is SupabaseResendOtpResult.Success)
        val success = result as SupabaseResendOtpResult.Success
        assertTrue(success.message.contains("new code has been sent"))
        assertEquals("https://example.supabase.co/functions/v1/public-auth", transport.lastUrl)
        assertEquals("anon-test-key", transport.lastHeaders["apikey"])
        val sent = Json.parseToJsonElement(transport.lastBody!!).jsonObject
        assertEquals("resend_otp", sent["action"]?.jsonPrimitive?.content)
        assertEquals("alice@example.com", sent["email"]?.jsonPrimitive?.content)
        assertEquals("cf-resend-token", sent["turnstile_token"]?.jsonPrimitive?.content)
    }

    @Test
    fun `public-auth resend_otp 429 OTP_COOLDOWN returns Failure`() = runBlocking {
        val transport = RecordingHttpTransport { _, _, _ ->
            HttpResponseData(
                statusCode = 429,
                body = """
                    {
                      "ok": false,
                      "code": "OTP_COOLDOWN",
                      "message": "Please wait 45 seconds before requesting another code."
                    }
                """.trimIndent()
            )
        }
        val service = createService(transport)

        val result = service.resendVerificationOtp(
            email = "alice@example.com",
            turnstileToken = "cf-resend-token"
        )

        assertTrue(result is SupabaseResendOtpResult.Failure)
        val failure = result as SupabaseResendOtpResult.Failure
        assertEquals("OTP_COOLDOWN", failure.code)
        assertTrue(failure.message.contains("Please wait", ignoreCase = true))
    }
}
