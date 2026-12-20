package com.example.myapplication.data.supabase

import com.example.myapplication.data.model.CloudAuthPolicy
import com.example.myapplication.data.model.CloudProvider
import com.example.myapplication.data.model.CloudProviderValidation
import com.example.myapplication.service.ConfigResponse
import com.example.myapplication.service.DatabaseModeResponse
import com.example.myapplication.service.WebSession
import com.example.myapplication.util.TokenCipher
import com.example.myapplication.util.TokenDecryptResult
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudProviderProfileTest {

    private class InMemoryTokenBackingStore : ProviderTokenBackingStore {
        val data = mutableMapOf<String, String>()
        override suspend fun read(key: String): String? = data[key]
        override suspend fun write(key: String, value: String) {
            data[key] = value
        }
        override suspend fun remove(key: String) {
            data.remove(key)
        }
    }

    private class FakePrefixTokenCipher : TokenCipher {
        override fun encrypt(plaintext: String): String = "enc_v1:${plaintext.reversed()}"
        override fun decrypt(stored: String): TokenDecryptResult {
            return if (stored.startsWith("enc_v1:")) {
                TokenDecryptResult.Encrypted(stored.removePrefix("enc_v1:").reversed())
            } else {
                TokenDecryptResult.LegacyPlaintext(stored)
            }
        }
    }

    private data class RecordedRequest(
        val url: String,
        val headers: Map<String, String>,
        val body: String
    )

    private val dualConfigProvider = object : SupabaseConfigProvider {
        override fun isConfigured(): Boolean = true
        override fun supabaseUrl(): String = "https://global-example.supabase.co"
        override fun anonKey(): String = "anon-supabase-public-key"

        override fun isConfigured(provider: CloudProvider): Boolean = true
        override fun supabaseUrl(provider: CloudProvider): String = when (provider) {
            CloudProvider.SUPABASE -> "https://global-example.supabase.co"
            CloudProvider.ARIANET -> "https://iran-example.baas.arianet.app"
        }
        override fun anonKey(provider: CloudProvider): String = when (provider) {
            CloudProvider.SUPABASE -> "anon-supabase-public-key"
            CloudProvider.ARIANET -> "anon-arianet-public-key"
        }
    }

    private fun createService(
        requests: MutableList<RecordedRequest>,
        responder: (RecordedRequest) -> HttpResponseData
    ): SupabaseLogService {
        val transport = object : SupabaseHttpTransport {
            override suspend fun postJson(
                url: String,
                headers: Map<String, String>,
                jsonBody: String
            ): HttpResponseData {
                val rec = RecordedRequest(url, headers, jsonBody)
                requests += rec
                return responder(rec)
            }
        }
        return SupabaseLogService(
            httpTransport = transport,
            configProvider = dualConfigProvider
        )
    }

    @Test
    fun `default provider is Supabase with public signup and Turnstile enabled`() {
        assertEquals(CloudProvider.SUPABASE, CloudProvider.DEFAULT)
        assertTrue(CloudProvider.SUPABASE.publicSignupEnabled)
        assertTrue(CloudProvider.SUPABASE.turnstileEnabled)
        assertTrue(CloudAuthPolicy.shouldMountTurnstile(CloudProvider.SUPABASE))
        assertTrue(CloudAuthPolicy.canShowSignUp(CloudProvider.SUPABASE))
        assertTrue(CloudAuthPolicy.canShowOtpVerification(CloudProvider.SUPABASE))
        assertTrue(CloudAuthPolicy.canResendOtp(CloudProvider.SUPABASE))
        assertEquals(CloudProvider.SUPABASE, CloudProvider.fromKey(null))
        assertEquals(CloudProvider.SUPABASE, CloudProvider.fromKey("unknown_provider"))
    }

    @Test
    fun `Arianet matches Supabase signup, OTP, and Turnstile parity with clean defaults`() {
        assertEquals(CloudProvider.ARIANET, CloudProvider.fromKey("arianet"))
        assertEquals(CloudProvider.ARIANET, CloudProvider.fromKey("ARIANET"))
        assertTrue(CloudProvider.ARIANET.publicSignupEnabled)
        assertTrue(CloudProvider.ARIANET.turnstileEnabled)
        assertTrue(CloudAuthPolicy.shouldMountTurnstile(CloudProvider.ARIANET))
        assertTrue(CloudAuthPolicy.canShowSignUp(CloudProvider.ARIANET))
        assertTrue(CloudAuthPolicy.canShowOtpVerification(CloudProvider.ARIANET))
        assertTrue(CloudAuthPolicy.canResendOtp(CloudProvider.ARIANET))
        assertEquals("https://<project-ref>.baas.arianet.app", CloudProvider.ARIANET.placeholderUrl)
        assertNull(CloudProvider.ARIANET.adminOnlyNotice)
        // Flat 3-way mode selector backs Local + the two cloud providers.
        assertEquals(listOf("supabase", "arianet"), CloudProvider.entries.map { it.id })
    }

    @Test
    fun `validation accepts valid HTTPS endpoints and public anon keys`() {
        assertNull(
            CloudProviderValidation.validateCustomOverride(
                url = "https://demo-project.baas.arianet.app/",
                anonKey = "eyJhbGciOiJIUzI1NiJ9.eyJyb2xlIjoiYW5vbiJ9.signature"
            )
        )
        assertNull(
            CloudProviderValidation.validateCustomOverride(
                url = "",
                anonKey = ""
            )
        )
        assertTrue(
            CloudProviderValidation.isValidAnonKey("sb_publishable_valid_public_key_12345")
        )
    }

    @Test
    fun `validation rejects HTTP URLs, placeholders, sb_secret, and service_role JWTs`() {
        assertNotNull(
            CloudProviderValidation.validateCustomOverride(
                url = "http://insecure.baas.arianet.app",
                anonKey = "eyJhbGciOiJIUzI1NiJ9.eyJyb2xlIjoiYW5vbiJ9.signature"
            )
        )
        assertNotNull(
            CloudProviderValidation.validateCustomOverride(
                url = "https://<project-ref>.baas.arianet.app",
                anonKey = "valid_public_anon_key"
            )
        )
        assertNotNull(
            CloudProviderValidation.validateCustomOverride(
                url = "https://YOUR_PROJECT_REF.supabase.co",
                anonKey = "valid_public_anon_key"
            )
        )
        assertNotNull(
            CloudProviderValidation.validateCustomOverride(
                url = "https://valid.baas.arianet.app",
                anonKey = "your_arianet_anon_key"
            )
        )
        assertNotNull(
            CloudProviderValidation.validateCustomOverride(
                url = "https://valid.baas.arianet.app",
                anonKey = "sb_secret_should_never_be_accepted"
            )
        )
        // Base64URL for {"role":"service_role"} => eyJyb2xlIjoic2VydmljZV9yb2xlIn0
        val serviceRoleJwt = "eyJhbGciOiJIUzI1NiJ9.eyJyb2xlIjoic2VydmljZV9yb2xlIn0.sig"
        assertTrue(CloudProviderValidation.looksLikeServiceRoleKey(serviceRoleJwt))
        assertNotNull(
            CloudProviderValidation.validateCustomOverride(
                url = "https://valid.baas.arianet.app",
                anonKey = serviceRoleJwt
            )
        )
    }

    @Test
    fun `token vault isolates encrypted tokens per provider and migrates legacy plaintext`() = runBlocking {
        val store = InMemoryTokenBackingStore()
        val vault = CloudProfileTokenVault(store, FakePrefixTokenCipher())

        assertEquals("supabase_token", vault.storageKeyFor(CloudProvider.SUPABASE))
        assertEquals("arianet_token", vault.storageKeyFor(CloudProvider.ARIANET))

        vault.saveToken(CloudProvider.SUPABASE, "lbs_supabase_secret_1")
        vault.saveToken(CloudProvider.ARIANET, "lbs_arianet_secret_2")

        // Stored values must be encrypted at rest under distinct keys.
        assertTrue(store.data["supabase_token"]!!.startsWith("enc_v1:"))
        assertTrue(store.data["arianet_token"]!!.startsWith("enc_v1:"))
        assertFalse(store.data["supabase_token"]!!.contains("lbs_supabase_secret_1"))
        assertFalse(store.data["arianet_token"]!!.contains("lbs_arianet_secret_2"))

        // Reads return the exact provider token with zero cross-bleed.
        assertEquals("lbs_supabase_secret_1", vault.readToken(CloudProvider.SUPABASE))
        assertEquals("lbs_arianet_secret_2", vault.readToken(CloudProvider.ARIANET))

        // Clearing one provider must leave the other untouched.
        vault.clearToken(CloudProvider.ARIANET)
        assertNull(vault.readToken(CloudProvider.ARIANET))
        assertEquals("lbs_supabase_secret_1", vault.readToken(CloudProvider.SUPABASE))

        // Legacy plaintext under Supabase key auto-migrates in place without affecting Arianet.
        store.data["supabase_token"] = "lbs_legacy_plain"
        assertEquals("lbs_legacy_plain", vault.readToken(CloudProvider.SUPABASE))
        assertTrue(store.data["supabase_token"]!!.startsWith("enc_v1:"))
        assertNull(store.data["arianet_token"])
    }

    @Test
    fun `login routes cleanly to Arianet lb_login RPC with Arianet anon key`() = runBlocking {
        val requests = mutableListOf<RecordedRequest>()
        val service = createService(requests) {
            HttpResponseData(
                statusCode = 200,
                body = """
                    {
                      "token": "lbs_arianet_login_token",
                      "user": {
                        "id": "arianet-user-1",
                        "username": "operator",
                        "must_change_password": false
                      }
                    }
                """.trimIndent()
            )
        }

        // First verify a non-active provider login never overwrites the active Supabase singleton token.
        service.setActiveProvider(CloudProvider.SUPABASE)
        service.setSessionToken("lbs_existing_supabase")
        val isolatedResult = service.login(
            username = "operator",
            passwordPlain = "strong-pass",
            persistToClientSession = true,
            provider = CloudProvider.ARIANET
        )
        assertTrue(isolatedResult is SupabaseLoginResult.Success)
        assertEquals("lbs_existing_supabase", service.getActiveToken())

        // Now switch active provider to Arianet and verify login persists cleanly.
        service.setActiveProvider(CloudProvider.ARIANET)
        assertNull(service.getActiveToken())
        val result = service.login(
            username = "operator",
            passwordPlain = "strong-pass",
            persistToClientSession = true,
            provider = CloudProvider.ARIANET
        )

        assertTrue(result is SupabaseLoginResult.Success)
        assertEquals(2, requests.size)
        assertEquals("https://iran-example.baas.arianet.app/rest/v1/rpc/lb_login", requests.last().url)
        assertEquals("anon-arianet-public-key", requests.last().headers["apikey"])
        assertEquals("lbs_arianet_login_token", service.getActiveToken())
    }

    @Test
    fun `Arianet signup, verifyEmailOtp, and resendOtp route identically to Supabase endpoints`() = runBlocking {
        val requests = mutableListOf<RecordedRequest>()
        val service = createService(requests) { req ->
            when {
                req.url.endsWith("/functions/v1/public-auth") && req.body.contains("signup") ->
                    HttpResponseData(201, """{"ok":true,"verification_pending":true,"email":"a@example.com","message":"Sent"}""")
                req.url.endsWith("/rest/v1/rpc/lb_verify_email") ->
                    HttpResponseData(200, """{"ok":true,"message":"Verified"}""")
                req.url.endsWith("/functions/v1/public-auth") && req.body.contains("resend_otp") ->
                    HttpResponseData(200, """{"ok":true,"message":"Resent"}""")
                else -> HttpResponseData(404, "{}")
            }
        }
        service.setActiveProvider(CloudProvider.ARIANET)

        val signup = service.signupWithTurnstile(
            email = "a@example.com",
            username = "arianetuser",
            passwordPlain = "secret123",
            turnstileToken = "cf-arianet-token-1"
        )
        assertTrue(signup is SupabaseSignupResult.VerificationPending)

        val verify = service.verifyEmailOtp(email = "a@example.com", code = "123456")
        assertTrue(verify is SupabaseVerifyEmailResult.Success)

        val resend = service.resendVerificationOtp(email = "a@example.com", turnstileToken = "cf-arianet-token-2")
        assertTrue(resend is SupabaseResendOtpResult.Success)

        assertEquals(3, requests.size)
        assertEquals("https://iran-example.baas.arianet.app/functions/v1/public-auth", requests[0].url)
        assertEquals("anon-arianet-public-key", requests[0].headers["apikey"])
        assertEquals("https://iran-example.baas.arianet.app/rest/v1/rpc/lb_verify_email", requests[1].url)
        assertEquals("anon-arianet-public-key", requests[1].headers["apikey"])
        assertEquals("https://iran-example.baas.arianet.app/functions/v1/public-auth", requests[2].url)
        assertEquals("anon-arianet-public-key", requests[2].headers["apikey"])
    }

    @Test
    fun `BuildConfig fallback resolution uses Arianet defaults until overridden and restores on clear`() {
        val buildDefaults = com.example.myapplication.data.model.CloudProviderConfig(
            provider = CloudProvider.ARIANET,
            url = "https://env-default.baas.arianet.app/",
            anonKey = "env-default-anon-key"
        )

        val fromDefault = SupabaseManager.resolveProviderConfig(
            defaults = buildDefaults,
            overrideUrl = null,
            overrideAnonKey = ""
        )
        assertEquals("https://env-default.baas.arianet.app", fromDefault.normalizedUrl)
        assertEquals("env-default-anon-key", fromDefault.normalizedAnonKey)
        assertTrue(fromDefault.isConfigured())

        val partialOverride = SupabaseManager.resolveProviderConfig(
            defaults = buildDefaults,
            overrideUrl = "https://custom.baas.arianet.app/",
            overrideAnonKey = "   "
        )
        assertEquals("https://custom.baas.arianet.app", partialOverride.normalizedUrl)
        assertEquals("env-default-anon-key", partialOverride.normalizedAnonKey)

        // Verify live SupabaseManager override + reset returns to BuildConfig default without error.
        val initialArianetDefault = SupabaseManager.getBuildConfigDefault(CloudProvider.ARIANET)
        try {
            SupabaseManager.updateProviderOverride(
                CloudProvider.ARIANET,
                "https://runtime-override.baas.arianet.app/",
                "runtime-anon-key"
            )
            assertEquals("https://runtime-override.baas.arianet.app", SupabaseManager.getSupabaseUrl(CloudProvider.ARIANET))
            assertEquals("runtime-anon-key", SupabaseManager.getSupabaseAnonKey(CloudProvider.ARIANET))

            SupabaseManager.updateProviderOverride(CloudProvider.ARIANET, "", "")
            assertEquals(initialArianetDefault.normalizedUrl, SupabaseManager.getSupabaseUrl(CloudProvider.ARIANET))
            assertEquals(initialArianetDefault.normalizedAnonKey, SupabaseManager.getSupabaseAnonKey(CloudProvider.ARIANET))
        } finally {
            SupabaseManager.clearAllOverrides()
        }
    }

    @Test
    fun `Supabase regression - signup, verifyEmailOtp, and resendOtp still call expected endpoints`() = runBlocking {
        val requests = mutableListOf<RecordedRequest>()
        val service = createService(requests) { req ->
            when {
                req.url.endsWith("/functions/v1/public-auth") && req.body.contains("signup") ->
                    HttpResponseData(201, """{"ok":true,"verification_pending":true,"email":"u@example.com","message":"Sent"}""")
                req.url.endsWith("/rest/v1/rpc/lb_verify_email") ->
                    HttpResponseData(200, """{"ok":true,"message":"Verified"}""")
                req.url.endsWith("/functions/v1/public-auth") && req.body.contains("resend_otp") ->
                    HttpResponseData(200, """{"ok":true,"message":"Resent"}""")
                else -> HttpResponseData(404, "{}")
            }
        }
        service.setActiveProvider(CloudProvider.SUPABASE)

        val signup = service.signupWithTurnstile("u@example.com", "alice", "secret123", "cf-token-1")
        assertTrue(signup is SupabaseSignupResult.VerificationPending)

        val verify = service.verifyEmailOtp("u@example.com", "654321")
        assertTrue(verify is SupabaseVerifyEmailResult.Success)

        val resend = service.resendVerificationOtp("u@example.com", "cf-token-2")
        assertTrue(resend is SupabaseResendOtpResult.Success)

        assertEquals(3, requests.size)
        assertEquals("https://global-example.supabase.co/functions/v1/public-auth", requests[0].url)
        assertEquals("anon-supabase-public-key", requests[0].headers["apikey"])
        assertEquals("https://global-example.supabase.co/rest/v1/rpc/lb_verify_email", requests[1].url)
        assertEquals("https://global-example.supabase.co/functions/v1/public-auth", requests[2].url)
    }

    @Test
    fun `switching active provider clears in-memory session and isolated scope pins provider and token`() = runBlocking {
        val requests = mutableListOf<RecordedRequest>()
        val service = createService(requests) {
            HttpResponseData(statusCode = 200, body = """{"ok":true}""")
        }
        service.setActiveProvider(CloudProvider.SUPABASE)
        service.setSessionToken("lbs_supabase_active")
        assertEquals("lbs_supabase_active", service.getActiveToken())

        service.setActiveProvider(CloudProvider.ARIANET)
        assertNull("Switching provider must clear transient in-memory token", service.getActiveToken())
        assertEquals(CloudProvider.ARIANET, service.effectiveProvider())

        service.setSessionToken("lbs_arianet_active")
        val insideState = service.withIsolatedSession(CloudProvider.SUPABASE, "lbs_web_supabase_token") {
            service.effectiveProvider() to service.getActiveToken()
        }
        assertEquals(CloudProvider.SUPABASE, insideState.first)
        assertEquals("lbs_web_supabase_token", insideState.second)
        assertEquals(CloudProvider.ARIANET, service.effectiveProvider())
        assertEquals("lbs_arianet_active", service.getActiveToken())
    }

    @Test
    fun `embedded web responses preserve defaults and expose zero secrets or URLs`() {
        val json = Json { encodeDefaults = true }

        val sessionDecoded = json.decodeFromString<WebSession>(
            """{"userId":"u1","databaseMode":"SUPABASE","username":"alice"}"""
        )
        assertEquals(CloudProvider.SUPABASE.name, sessionDecoded.cloudProvider)

        val configKeys = json.parseToJsonElement(
            json.encodeToString(
                ConfigResponse(
                    postgres_connected = true,
                    cloud_provider = CloudProvider.ARIANET.id,
                    cloud_provider_label = CloudProvider.ARIANET.label,
                    public_signup_enabled = true,
                    supabase_configured = true,
                    arianet_configured = true
                )
            )
        ).jsonObject.keys

        assertFalse(configKeys.any { it.contains("key", ignoreCase = true) })
        assertFalse(configKeys.any { it.contains("token", ignoreCase = true) })
        assertFalse(configKeys.any { it.contains("url", ignoreCase = true) })
        assertFalse(configKeys.any { it.contains("secret", ignoreCase = true) })

        val modeKeys = json.parseToJsonElement(
            json.encodeToString(
                DatabaseModeResponse(
                    current_mode = "SUPABASE",
                    is_supabase_configured = true,
                    cloud_provider = CloudProvider.ARIANET.id,
                    cloud_provider_label = CloudProvider.ARIANET.label,
                    public_signup_enabled = true
                )
            )
        ).jsonObject.keys

        assertFalse(modeKeys.any { it.contains("key", ignoreCase = true) })
        assertFalse(modeKeys.any { it.contains("token", ignoreCase = true) })
        assertFalse(modeKeys.any { it.contains("url", ignoreCase = true) })
        assertFalse(modeKeys.any { it.contains("secret", ignoreCase = true) })
    }
}
