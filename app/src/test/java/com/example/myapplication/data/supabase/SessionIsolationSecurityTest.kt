package com.example.myapplication.data.supabase

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionIsolationSecurityTest {

    private val testConfigProvider = object : SupabaseConfigProvider {
        override fun isConfigured(): Boolean = true
        override fun supabaseUrl(): String = "https://example.supabase.co"
        override fun anonKey(): String = "anon-test-key"
    }

    private fun createService(
        responder: (url: String, headers: Map<String, String>, body: String) -> HttpResponseData = { _, _, _ ->
            HttpResponseData(statusCode = 200, body = "{}")
        }
    ): SupabaseLogService {
        val transport = object : SupabaseHttpTransport {
            override suspend fun postJson(
                url: String,
                headers: Map<String, String>,
                jsonBody: String
            ): HttpResponseData = responder(url, headers, jsonBody)
        }
        return SupabaseLogService(httpTransport = transport, configProvider = testConfigProvider)
    }

    @Test
    fun `C-2 withIsolatedSessionToken fails closed for null or blank token without fallback`() = runBlocking {
        val service = createService()
        var providerInvoked = false
        service.setSessionToken("lbs_app_owner_token")
        service.setTokenProvider {
            providerInvoked = true
            "lbs_datastore_token"
        }

        for (badToken in listOf(null, "", "   ")) {
            var blockRan = false
            val threw = try {
                service.withIsolatedSessionToken(badToken) {
                    blockRan = true
                }
                false
            } catch (e: IllegalStateException) {
                assertTrue(
                    "Expected UNAUTHORIZED message, got: ${e.message}",
                    e.message?.contains("UNAUTHORIZED", ignoreCase = true) == true
                )
                true
            }
            assertTrue("Expected UNAUTHORIZED exception for token='$badToken'", threw)
            assertFalse("Block must never execute for token='$badToken'", blockRan)
        }

        // withSessionToken delegates to fail-closed isolation as well
        var blockRan = false
        val threwEmpty = try {
            service.withSessionToken("") { blockRan = true }
            false
        } catch (e: IllegalStateException) {
            e.message?.contains("UNAUTHORIZED", ignoreCase = true) == true
        }
        assertTrue(threwEmpty)
        assertFalse(blockRan)
        assertFalse("tokenProvider must never be invoked by fail-closed isolation", providerInvoked)
        assertEquals("lbs_app_owner_token", service.getActiveToken())
    }

    @Test
    fun `C-2 isolated scope uses only supplied token and preserves app singleton token`() = runBlocking {
        val service = createService()
        service.setSessionToken("lbs_app_owner_token")
        service.setTokenProvider { "lbs_datastore_token" }

        val insideToken = service.withIsolatedSessionToken("lbs_web_user_token") {
            service.getActiveToken()
        }

        assertEquals("lbs_web_user_token", insideToken)
        assertEquals("lbs_app_owner_token", service.getActiveToken())
    }

    @Test
    fun `C-2 login with persistToClientSession false does not overwrite singleton token`() = runBlocking {
        val service = createService { _, _, _ ->
            HttpResponseData(
                statusCode = 200,
                body = """
                    {
                      "token": "lbs_web_login_token",
                      "user": {
                        "id": "web-user-1",
                        "username": "webuser",
                        "must_change_password": false
                      }
                    }
                """.trimIndent()
            )
        }
        service.setSessionToken("lbs_app_owner_token")

        val result = service.login(
            username = "webuser",
            passwordPlain = "password123",
            persistToClientSession = false
        )

        assertTrue(result is SupabaseLoginResult.Success)
        assertEquals("lbs_web_login_token", (result as SupabaseLoginResult.Success).sessionToken)
        assertEquals("lbs_app_owner_token", service.getActiveToken())
    }

    @Test
    fun `C-2 logout inside isolated scope does not clear app singleton token`() = runBlocking {
        var capturedUrl: String? = null
        var capturedBody: String? = null
        val service = createService { url, _, body ->
            capturedUrl = url
            capturedBody = body
            HttpResponseData(statusCode = 200, body = """{"ok":true}""")
        }
        service.setSessionToken("lbs_app_owner_token")

        service.withIsolatedSessionToken("lbs_web_user_token") {
            service.logout()
        }

        assertEquals("https://example.supabase.co/rest/v1/rpc/lb_logout", capturedUrl)
        assertTrue("lb_logout must revoke only the isolated web token", capturedBody?.contains("lbs_web_user_token") == true)
        assertFalse("lb_logout must never touch the app owner token", capturedBody?.contains("lbs_app_owner_token") == true)
        assertEquals("lbs_app_owner_token", service.getActiveToken())
    }

    @Test
    fun `withLocalIsolationScope executes block while hiding app singleton token`() = runBlocking {
        val service = createService()
        var providerInvoked = false
        service.setSessionToken("lbs_app_owner_token")
        service.setTokenProvider {
            providerInvoked = true
            "lbs_datastore_token"
        }

        val insideToken = service.withLocalIsolationScope {
            service.getActiveToken()
        }

        assertEquals(null, insideToken)
        assertFalse("tokenProvider must not be invoked inside local isolation scope", providerInvoked)
        assertEquals("lbs_app_owner_token", service.getActiveToken())
    }
}
