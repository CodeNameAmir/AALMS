package com.example.myapplication.service

import com.example.myapplication.data.model.DatabaseMode
import com.example.myapplication.data.supabase.HttpResponseData
import com.example.myapplication.data.supabase.SupabaseConfigProvider
import com.example.myapplication.data.supabase.SupabaseHttpTransport
import com.example.myapplication.data.supabase.SupabaseLogService
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.routing
import io.ktor.server.sessions.SessionStorageMemory
import io.ktor.server.sessions.get
import io.ktor.server.sessions.sessions
import io.ktor.server.sessions.set
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.ServerSocket
import java.net.Socket

class WebServerSecurityTest {

    private var port: Int = 0
    private var server: io.ktor.server.engine.EmbeddedServer<*, *>? = null
    private lateinit var supabaseLogService: SupabaseLogService

    private data class HttpReply(
        val code: Int,
        val body: String,
        val setCookie: String?,
        val location: String?
    )

    @Before
    fun setUp() {
        supabaseLogService = SupabaseLogService(
            httpTransport = object : SupabaseHttpTransport {
                override suspend fun postJson(
                    url: String,
                    headers: Map<String, String>,
                    jsonBody: String
                ): HttpResponseData = HttpResponseData(200, "{}")
            },
            configProvider = object : SupabaseConfigProvider {
                override fun isConfigured(): Boolean = true
                override fun supabaseUrl(): String = "https://example.supabase.co"
                override fun anonKey(): String = "anon-test-key"
            }
        )
        supabaseLogService.setSessionToken("lbs_phone_owner_singleton")

        port = ServerSocket(0).use { it.localPort }
        val storage = SessionStorageMemory()
        val instance = embeddedServer(CIO, port = port, host = "127.0.0.1") {
            install(ContentNegotiation) {
                json(Json {
                    ignoreUnknownKeys = true
                    isLenient = false
                    encodeDefaults = true
                })
            }
            installWebServerSessions(sessionStorage = storage)
            installWebServerAuthInterceptor { rawToken ->
                if (rawToken == "valid-local-api-token") {
                    AuthenticatedApiTokenOwner(userId = "local-u1", username = "bob")
                } else {
                    null
                }
            }
            routing {

                post("/api/login") {
                    val params = call.receive<Map<String, String>>()
                    if (params["db_type"] == "local") {
                        call.sessions.set(
                            WebSession(
                                userId = "local-lan-user",
                                databaseMode = DatabaseMode.LOCAL.name,
                                username = "alice",
                                supabaseToken = "",
                                localUserId = "local-lan-user"
                            )
                        )
                    } else {
                        call.sessions.set(
                            WebSession(
                                userId = "supa-u1",
                                databaseMode = DatabaseMode.SUPABASE.name,
                                username = "admin",
                                supabaseToken = "lbs_super_secret_token_value",
                                localUserId = null
                            )
                        )
                    }
                    call.respond(HttpStatusCode.OK, mapOf("ok" to true))
                }

                get("/api/config") {
                    call.respond(HttpStatusCode.OK, mapOf("ok" to true))
                }

                get("/dashboard") {
                    call.respondText("dashboard")
                }

                get("/api/logs") {
                    call.respond(HttpStatusCode.OK, mapOf("logs" to emptyList<String>()))
                }

                post("/api/logs") {
                    val session = call.sessions.get<WebSession>()
                        ?: call.attributes.getOrNull(ResolvedWebSessionKey)
                        ?: return@post call.respond(HttpStatusCode.Unauthorized, ErrorResponse("unauthorized"))
                    val mode = DatabaseMode.valueOf(session.databaseMode)
                    val req = call.receive<LogCreateRequest>()
                    val activeToken = if (mode == DatabaseMode.SUPABASE) {
                        supabaseLogService.withIsolatedSessionToken(session.supabaseToken) {
                            supabaseLogService.getActiveToken()
                        }
                    } else {
                        supabaseLogService.withLocalIsolationScope {
                            supabaseLogService.getActiveToken()
                        }
                    }
                    call.respond(
                        HttpStatusCode.Created,
                        mapOf(
                            "mode" to mode.name,
                            "message" to req.message,
                            "active_token" to (activeToken ?: "none")
                        )
                    )
                }

                post("/api/webhook") {
                    val session = call.sessions.get<WebSession>()
                        ?: call.attributes.getOrNull(ResolvedWebSessionKey)
                    call.respond(
                        HttpStatusCode.OK,
                        mapOf("isApiToken" to (session?.isApiToken == true).toString())
                    )
                }

                put("/api/logs/1") {
                    call.respond(HttpStatusCode.OK, mapOf("ok" to true))
                }

                delete("/api/logs/1") {
                    call.respond(HttpStatusCode.OK, mapOf("ok" to true))
                }

                patch("/api/logs/1") {
                    call.respond(HttpStatusCode.OK, mapOf("ok" to true))
                }

                post("/api/change-password") {
                    call.respond(HttpStatusCode.OK, mapOf("ok" to true))
                }

                get("/api/admin/users") {
                    call.respond(HttpStatusCode.OK, mapOf("users" to emptyList<String>()))
                }

                get("/api/tokens") {
                    call.respond(HttpStatusCode.OK, mapOf("tokens" to emptyList<String>()))
                }

                delete("/api/tokens/abc") {
                    call.respond(HttpStatusCode.OK, mapOf("ok" to true))
                }

                post("/api/database-mode") {
                    call.respond(HttpStatusCode.OK, mapOf("ok" to true))
                }

                post("/api/sync") {
                    call.respond(HttpStatusCode.OK, mapOf("ok" to true))
                }

                get("/api/export") {
                    call.respondText("csv-data")
                }
            }
        }
        instance.start(wait = false)
        server = instance
        waitForServerReady()
    }

    @After
    fun tearDown() {
        server?.stop(gracePeriodMillis = 100, timeoutMillis = 500)
        server = null
    }

    private fun waitForServerReady() {
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            try {
                val reply = request("GET", "/api/config")
                if (reply.code == 200) return
            } catch (_: Exception) {
                Thread.sleep(25)
            }
        }
        throw AssertionError("Test Ktor server failed to start on port $port")
    }

    private fun request(
        method: String,
        path: String,
        headers: Map<String, String> = emptyMap(),
        body: String? = null
    ): HttpReply {
        val bodyBytes = body?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
        val reqHeaders = LinkedHashMap<String, String>()
        reqHeaders["Host"] = "127.0.0.1:$port"
        reqHeaders["Connection"] = "close"
        headers.forEach { (k, v) -> reqHeaders[k] = v }
        if (body != null) {
            reqHeaders.putIfAbsent("Content-Type", "application/json")
            reqHeaders["Content-Length"] = bodyBytes.size.toString()
        }

        val rawRequest = buildString {
            append("$method $path HTTP/1.1\r\n")
            reqHeaders.forEach { (k, v) -> append("$k: $v\r\n") }
            append("\r\n")
        }

        val reply = Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 3_000
            val out = socket.getOutputStream()
            out.write(rawRequest.toByteArray(Charsets.ISO_8859_1))
            if (bodyBytes.isNotEmpty()) {
                out.write(bodyBytes)
            }
            out.flush()

            val input = socket.getInputStream()
            val headerBuffer = java.io.ByteArrayOutputStream()
            var state = 0
            while (true) {
                val b = input.read()
                if (b == -1) break
                headerBuffer.write(b)
                state = when {
                    state == 0 && b == '\r'.code -> 1
                    state == 1 && b == '\n'.code -> 2
                    state == 2 && b == '\r'.code -> 3
                    state == 3 && b == '\n'.code -> 4
                    b == '\r'.code -> 1
                    else -> 0
                }
                if (state == 4) break
            }

            val headerSection = headerBuffer.toString(Charsets.ISO_8859_1.name()).trimEnd('\r', '\n')
            val lines = headerSection.split("\r\n")
            val statusCode = lines.first().split(" ")[1].toInt()
            val setCookies = mutableListOf<String>()
            var location: String? = null
            var contentLength = -1
            for (line in lines.drop(1)) {
                val idx = line.indexOf(':')
                if (idx <= 0) continue
                val name = line.substring(0, idx).trim()
                val value = line.substring(idx + 1).trim()
                when {
                    name.equals("Set-Cookie", ignoreCase = true) -> setCookies.add(value)
                    name.equals("Location", ignoreCase = true) -> location = value
                    name.equals("Content-Length", ignoreCase = true) -> contentLength = value.toIntOrNull() ?: -1
                }
            }

            val respBodyBytes = if (contentLength >= 0) {
                val buf = ByteArray(contentLength)
                var offset = 0
                while (offset < contentLength) {
                    val read = input.read(buf, offset, contentLength - offset)
                    if (read == -1) break
                    offset += read
                }
                buf.copyOf(offset)
            } else {
                ByteArray(0)
            }

            HttpReply(
                code = statusCode,
                body = String(respBodyBytes, Charsets.UTF_8),
                setCookie = setCookies.takeIf { it.isNotEmpty() }?.joinToString("; "),
                location = location
            )
        }
        return reply
    }

    private fun extractSessionCookiePair(setCookie: String): String {
        return setCookie.substringBefore(";").trim()
    }

    @Test
    fun `C-1 login sets opaque HttpOnly SameSite Lax cookie without session payload`() {
        val reply = request("POST", "/api/login", body = "{}")
        assertEquals(200, reply.code)
        val setCookie = reply.setCookie
        assertNotNull(setCookie)
        val header = setCookie!!
        assertTrue("Cookie must be HttpOnly: $header", header.contains("HttpOnly", ignoreCase = true))
        assertTrue("Cookie must have SameSite=Lax: $header", header.contains("SameSite=Lax", ignoreCase = true))

        val value = extractSessionCookiePair(header).substringAfter("=")
        assertEquals("Opaque 32-byte hex session ID expected", 64, value.length)
        assertTrue("Session ID must be lowercase hex: $value", value.matches(Regex("^[0-9a-f]{64}$")))
        assertFalse(header.contains("lbs_super_secret_token_value"))
        assertFalse(header.contains("supabaseToken"))
        assertFalse(header.contains("admin"))
    }

    @Test
    fun `C-1 forged raw JSON session cookie is rejected on API and HTML routes`() {
        val forged = """WEB_SESSION={"userId":"admin","username":"admin","databaseMode":"LOCAL"}"""
        val apiReply = request("GET", "/api/logs", headers = mapOf(HttpHeaders.Cookie to forged))
        assertEquals(401, apiReply.code)

        val htmlReply = request("GET", "/dashboard", headers = mapOf(HttpHeaders.Cookie to forged))
        assertEquals(302, htmlReply.code)
        assertEquals("/login", htmlReply.location)
    }

    @Test
    fun `H-5 CSRF rejects cross-origin state-changing API requests and allows same-origin`() {
        val login = request("POST", "/api/login", body = "{}")
        val cookie = extractSessionCookiePair(login.setCookie!!)

        // Mismatched Origin across POST, PUT, DELETE, PATCH
        assertEquals(
            403,
            request(
                "POST",
                "/api/webhook",
                headers = mapOf(HttpHeaders.Cookie to cookie, HttpHeaders.Origin to "https://evil.example"),
                body = "{}"
            ).code
        )
        assertEquals(
            403,
            request(
                "PUT",
                "/api/logs/1",
                headers = mapOf(HttpHeaders.Cookie to cookie, HttpHeaders.Origin to "http://127.0.0.1:${port + 1}"),
                body = "{}"
            ).code
        )
        assertEquals(
            403,
            request(
                "DELETE",
                "/api/logs/1",
                headers = mapOf(HttpHeaders.Cookie to cookie, HttpHeaders.Origin to "null")
            ).code
        )
        assertEquals(
            403,
            request(
                "PATCH",
                "/api/logs/1",
                headers = mapOf(HttpHeaders.Cookie to cookie, HttpHeaders.Referrer to "https://attacker.test/form"),
                body = "{}"
            ).code
        )

        // Same-origin succeeds
        assertEquals(
            200,
            request(
                "POST",
                "/api/webhook",
                headers = mapOf(
                    HttpHeaders.Cookie to cookie,
                    HttpHeaders.Origin to "http://127.0.0.1:$port"
                ),
                body = "{}"
            ).code
        )

        // Non-browser API call without Origin/Referer succeeds
        assertEquals(
            200,
            request(
                "POST",
                "/api/webhook",
                headers = mapOf(HttpHeaders.Cookie to cookie),
                body = "{}"
            ).code
        )
    }

    @Test
    fun `H-4 local API tokens are allowed on log endpoints and forbidden on sensitive routes`() {
        val bearer = mapOf(HttpHeaders.Authorization to "Bearer valid-local-api-token")
        val apiKey = mapOf("X-API-Key" to "valid-local-api-token")

        // Allowed endpoints
        assertEquals(200, request("POST", "/api/webhook", headers = bearer, body = "{}").code)
        assertEquals(200, request("GET", "/api/logs", headers = apiKey).code)

        // Forbidden sensitive endpoints (both Bearer and X-API-Key)
        val forbidden = listOf(
            "POST" to "/api/change-password",
            "GET" to "/api/admin/users",
            "GET" to "/api/tokens",
            "DELETE" to "/api/tokens/abc",
            "POST" to "/api/database-mode",
            "POST" to "/api/sync",
            "GET" to "/api/export",
            "GET" to "/api/export/?format=csv"
        )
        for ((method, path) in forbidden) {
            val body = if (method == "POST") "{}" else null
            assertEquals("Bearer should be 403 on $method $path", 403, request(method, path, headers = bearer, body = body).code)
            assertEquals("X-API-Key should be 403 on $method $path", 403, request(method, path, headers = apiKey, body = body).code)
        }
    }

    @Test
    fun `I-1c path normalization ignores query strings for auth and token scoping`() {
        // Public endpoint with query string remains accessible
        assertEquals(200, request("GET", "/api/config?x=/login").code)

        // Protected endpoint cannot bypass auth by appending ?x=/login or ?x=/api/config
        assertEquals(401, request("GET", "/api/logs?x=/login").code)
        assertEquals(401, request("GET", "/api/logs?x=/api/config").code)
    }

    @Test
    fun `H-1 InMemoryRateLimiter enforces threshold, resets, and recovers after window`() {
        var now = 1_000L
        val limiter = InMemoryRateLimiter(maxAttempts = 3, windowMs = 60_000L, clock = { now })

        assertTrue(limiter.tryAcquire("127.0.0.1"))
        assertTrue(limiter.tryAcquire("127.0.0.1"))
        assertTrue(limiter.tryAcquire("127.0.0.1"))
        assertFalse(limiter.tryAcquire("127.0.0.1"))

        // Other IP unaffected
        assertTrue(limiter.tryAcquire("10.0.0.2"))

        // Reset restores access immediately
        limiter.reset("127.0.0.1")
        assertTrue(limiter.tryAcquire("127.0.0.1"))
        assertTrue(limiter.tryAcquire("127.0.0.1"))
        assertTrue(limiter.tryAcquire("127.0.0.1"))
        assertFalse(limiter.tryAcquire("127.0.0.1"))

        // Advancing past window restores access
        now += 60_000L
        assertTrue(limiter.tryAcquire("127.0.0.1"))
    }

    @Test
    fun `H-1 isLocalSignupAllowed blocks reserved admin username and allows regular users on LAN`() {
        assertFalse(isLocalSignupAllowed(username = "admin").first)
        assertFalse(isLocalSignupAllowed(username = "ADMIN").first)
        assertFalse(isLocalSignupAllowed(username = " Admin ").first)

        assertTrue(isLocalSignupAllowed(username = "alice").first)
        assertTrue(isLocalSignupAllowed(username = "lan_user_42").first)
    }

    @Test
    fun `LAN same-origin CSRF validation accepts matching LAN host and port and rejects mismatches`() {
        // Exact LAN host and port
        assertTrue(
            isOriginAllowed(
                originHeader = "http://192.168.1.112:8080",
                refererHeader = null,
                hostHeader = "192.168.1.112:8080",
                localPort = 8080
            )
        )
        // Referer fallback when Origin is absent
        assertTrue(
            isOriginAllowed(
                originHeader = null,
                refererHeader = "http://192.168.1.112:8080/index.html",
                hostHeader = "192.168.1.112:8080",
                localPort = 8080
            )
        )
        // Default port normalization (http -> 80, https -> 443)
        assertTrue(
            isOriginAllowed(
                originHeader = "http://192.168.1.112",
                refererHeader = null,
                hostHeader = "192.168.1.112:80"
            )
        )
        assertTrue(
            isOriginAllowed(
                originHeader = "https://192.168.1.112",
                refererHeader = null,
                hostHeader = "192.168.1.112:443"
            )
        )
        // Proxy-stripped port in Host allowed only if Origin port matches actual listener port
        assertTrue(
            isOriginAllowed(
                originHeader = "http://192.168.1.112:8080",
                refererHeader = null,
                hostHeader = "192.168.1.112",
                localPort = 8080
            )
        )
        // Rejections
        assertFalse(
            isOriginAllowed(
                originHeader = "http://evil.example",
                refererHeader = null,
                hostHeader = "192.168.1.112:8080",
                localPort = 8080
            )
        )
        assertFalse(
            isOriginAllowed(
                originHeader = "http://192.168.1.112:9090",
                refererHeader = null,
                hostHeader = "192.168.1.112:8080",
                localPort = 8080
            )
        )
        assertFalse(
            isOriginAllowed(
                originHeader = "http://192.168.1.112:9090",
                refererHeader = null,
                hostHeader = "192.168.1.112",
                localPort = 8080
            )
        )
        assertFalse(
            isOriginAllowed(
                originHeader = "http://evil.example",
                refererHeader = "http://192.168.1.112:8080/",
                hostHeader = "192.168.1.112:8080",
                localPort = 8080
            )
        )
        assertFalse(
            isOriginAllowed(
                originHeader = "http://192.168.1.112:8080",
                refererHeader = null,
                hostHeader = "evil.example@192.168.1.112:8080",
                localPort = 8080
            )
        )
    }

    @Test
    fun `POST api logs succeeds on LAN for Local SQLite and isolated Supabase sessions and rejects cross-origin`() {
        val lanHost = "192.168.1.112:$port"
        val lanOrigin = "http://$lanHost"
        val payload = """{"message":"Hello from LAN","category_id":"cat-1","pinned":true,"tags":["lan"]}"""

        // 1. Local SQLite LAN session succeeds and cannot see app singleton Supabase token
        val localLogin = request(
            "POST",
            "/api/login",
            headers = mapOf(HttpHeaders.Host to lanHost, HttpHeaders.Origin to lanOrigin),
            body = """{"db_type":"local"}"""
        )
        assertEquals(200, localLogin.code)
        val localCookie = extractSessionCookiePair(localLogin.setCookie!!)
        val localCreate = request(
            "POST",
            "/api/logs",
            headers = mapOf(
                HttpHeaders.Host to lanHost,
                HttpHeaders.Origin to lanOrigin,
                HttpHeaders.Cookie to localCookie
            ),
            body = payload
        )
        assertEquals("Local LAN POST /api/logs must succeed: ${localCreate.body}", 201, localCreate.code)
        assertTrue(localCreate.body.contains(""""mode":"LOCAL""""))
        assertTrue(localCreate.body.contains(""""active_token":"none""""))
        assertFalse(localCreate.body.contains("lbs_phone_owner_singleton"))

        // 2. Isolated Supabase LAN session succeeds using only its own token
        val supaLogin = request("POST", "/api/login", headers = mapOf(HttpHeaders.Host to lanHost), body = "{}")
        assertEquals(200, supaLogin.code)
        val supaCookie = extractSessionCookiePair(supaLogin.setCookie!!)
        val supaCreate = request(
            "POST",
            "/api/logs",
            headers = mapOf(
                HttpHeaders.Host to lanHost,
                HttpHeaders.Origin to lanOrigin,
                HttpHeaders.Cookie to supaCookie
            ),
            body = payload
        )
        assertEquals("Supabase LAN POST /api/logs must succeed: ${supaCreate.body}", 201, supaCreate.code)
        assertTrue(supaCreate.body.contains(""""mode":"SUPABASE""""))
        assertTrue(supaCreate.body.contains(""""active_token":"lbs_super_secret_token_value""""))
        assertFalse(supaCreate.body.contains("lbs_phone_owner_singleton"))

        // 3. Cross-origin POST /api/logs is rejected with 403 Forbidden
        val crossOrigin = request(
            "POST",
            "/api/logs",
            headers = mapOf(
                HttpHeaders.Host to lanHost,
                HttpHeaders.Origin to "http://evil.example",
                HttpHeaders.Cookie to localCookie
            ),
            body = payload
        )
        assertEquals(403, crossOrigin.code)
    }

    @Test
    fun `LogServerService defaults to binding all LAN interfaces`() {
        assertEquals("0.0.0.0", LogServerService.BIND_ALL_INTERFACES)
        assertEquals(LogServerService.BIND_ALL_INTERFACES, LogServerService.activeHost)
        assertEquals(LogServerService.BIND_ALL_INTERFACES, LogServerService.activeHostFlow.value)
    }
}
