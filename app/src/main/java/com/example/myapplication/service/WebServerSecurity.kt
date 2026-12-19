package com.example.myapplication.service

import com.example.myapplication.data.model.DatabaseMode
import com.example.myapplication.util.generateRandomHex
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.request.header
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Routing
import io.ktor.server.sessions.SessionStorageMemory
import io.ktor.server.sessions.Sessions
import io.ktor.server.sessions.cookie
import io.ktor.server.sessions.get
import io.ktor.server.sessions.sessions
import io.ktor.util.AttributeKey
import java.net.URI
import java.security.SecureRandom

const val WEB_SESSION_COOKIE_NAME = "WEB_SESSION"
const val WEB_SESSION_MAX_AGE_SECONDS = 3600L * 24 * 7
const val WEB_SESSION_ID_BYTES = 32

val ResolvedWebSessionKey = AttributeKey<WebSession>("ResolvedWebSession")

internal data class AuthenticatedApiTokenOwner(
    val userId: String,
    val username: String
)

/**
 * Generates an opaque, cryptographically random session identifier (>= 256 bits entropy).
 */
fun generateOpaqueSessionId(random: SecureRandom = SecureRandom()): String {
    return generateRandomHex(WEB_SESSION_ID_BYTES, random)
}

/**
 * Lightweight, bounded in-memory fixed-window rate limiter keyed by client address.
 */
class InMemoryRateLimiter(
    private val maxAttempts: Int,
    private val windowMs: Long,
    private val maxTrackedKeys: Int = 1024,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private data class Bucket(var count: Int, var windowStartMs: Long)

    private val lock = Any()
    private val buckets = object : LinkedHashMap<String, Bucket>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bucket>?): Boolean {
            return size > maxTrackedKeys
        }
    }

    fun tryAcquire(key: String): Boolean = synchronized(lock) {
        val now = clock()
        val bucket = buckets[key]
        if (bucket == null || now - bucket.windowStartMs >= windowMs) {
            buckets[key] = Bucket(count = 1, windowStartMs = now)
            return true
        }
        if (bucket.count >= maxAttempts) {
            return false
        }
        bucket.count += 1
        return true
    }

    fun reset(key: String) {
        synchronized(lock) {
            buckets.remove(key)
        }
    }
}

private val API_TOKEN_FORBIDDEN_EXACT_OR_PREFIX = listOf(
    "/api/change-password",
    "/api/admin",
    "/api/tokens",
    "/api/database-mode",
    "/api/sync",
    "/api/export"
)

internal fun normalizeSecurityPath(rawPath: String): String {
    val withoutQuery = rawPath.substringBefore('?').substringBefore('#')
    val collapsed = withoutQuery.replace(Regex("/+"), "/")
    val trimmed = if (collapsed.length > 1) collapsed.trimEnd('/') else collapsed
    return trimmed.ifEmpty { "/" }
}

/**
 * Returns true if the requested path must reject local API token authentication (Bearer / X-API-Key).
 */
fun isApiTokenForbiddenPath(rawPath: String): Boolean {
    val normalized = normalizeSecurityPath(rawPath).lowercase()
    return API_TOKEN_FORBIDDEN_EXACT_OR_PREFIX.any { prefix ->
        normalized == prefix || normalized.startsWith("$prefix/")
    }
}

fun isStateChangingHttpMethod(method: HttpMethod): Boolean {
    return method == HttpMethod.Post ||
        method == HttpMethod.Put ||
        method == HttpMethod.Delete ||
        method == HttpMethod.Patch
}

private fun parseHostAndPort(authority: String): Pair<String, Int?>? {
    val clean = authority.trim().lowercase()
    if (clean.isEmpty() || clean.any { it.isWhitespace() } || clean.contains('@') || clean.contains('/')) {
        return null
    }
    return try {
        val uri = URI("http://$clean")
        if (uri.rawUserInfo != null) return null
        val host = uri.host?.lowercase()?.trim('[', ']')?.takeIf { it.isNotEmpty() } ?: return null
        val port = if (uri.port != -1) uri.port else null
        host to port
    } catch (_: Exception) {
        null
    }
}

/**
 * Validates Origin/Referer headers on state-changing browser requests against the server Host header.
 * Returns true when neither Origin nor Referer is present (e.g., non-browser API clients).
 * Rejects opaque "null" origins, malformed URLs, or host/port mismatches.
 * Normalizes both host and effective port (defaulting to 80 for http and 443 for https).
 */
fun isOriginAllowed(
    originHeader: String?,
    refererHeader: String?,
    hostHeader: String?,
    localPort: Int? = null
): Boolean {
    val hasOrigin = originHeader != null && originHeader.trim().isNotEmpty()
    val candidate = if (hasOrigin) {
        originHeader.trim()
    } else {
        refererHeader?.trim()?.takeIf { it.isNotEmpty() } ?: return true
    }

    if (candidate.equals("null", ignoreCase = true)) return false
    val rawHost = hostHeader?.trim()?.takeIf { it.isNotEmpty() } ?: return false

    val parsedUri = try {
        URI(candidate)
    } catch (_: Exception) {
        return false
    }

    val scheme = parsedUri.scheme?.lowercase() ?: return false
    if (scheme != "http" && scheme != "https") return false
    val candidateHost = parsedUri.host?.lowercase()?.trim('[', ']')?.takeIf { it.isNotEmpty() } ?: return false
    val defaultPort = if (scheme == "https") 443 else 80
    val candidatePort = if (parsedUri.port != -1) parsedUri.port else defaultPort

    val (expectedHost, explicitExpectedPort) = parseHostAndPort(rawHost) ?: return false
    if (candidateHost != expectedHost) return false

    val expectedPort = explicitExpectedPort ?: defaultPort
    if (candidatePort == expectedPort) return true

    // If a proxy stripped the port from Host, allow only when Origin matches the listener's actual port.
    return explicitExpectedPort == null && localPort != null && candidatePort == localPort
}

/**
 * Enforces local signup restrictions:
 * - Blocks the reserved "admin" username (case-insensitive).
 * Normal users may register on the embedded LAN server (rate-limited separately).
 */
fun isLocalSignupAllowed(username: String): Pair<Boolean, String?> {
    if (username.trim().equals("admin", ignoreCase = true)) {
        return false to "The username \"admin\" is reserved and cannot be registered via the web interface."
    }
    return true to null
}

/**
 * Installs server-side opaque cookie sessions with HttpOnly and SameSite=Lax.
 * No session fields or Supabase tokens are ever serialized into the client cookie.
 */
fun Application.installWebServerSessions(
    sessionStorage: SessionStorageMemory = SessionStorageMemory(),
    sessionIdGenerator: () -> String = { generateOpaqueSessionId() }
) {
    install(Sessions) {
        cookie<WebSession>(WEB_SESSION_COOKIE_NAME, sessionStorage) {
            cookie.path = "/"
            cookie.maxAgeInSeconds = WEB_SESSION_MAX_AGE_SECONDS
            cookie.httpOnly = true
            cookie.secure = false
            cookie.extensions["SameSite"] = "Lax"
            identity(sessionIdGenerator)
        }
    }
}

/**
 * Installs CSRF Origin/Referer validation, path-based auth enforcement (ignoring query strings),
 * server-side session resolution, and scoped API token checks.
 */
internal fun Application.installWebServerAuthInterceptor(
    authenticateApiToken: suspend (rawToken: String) -> AuthenticatedApiTokenOwner?
) {
    intercept(ApplicationCallPipeline.Plugins) {
        val path = normalizeSecurityPath(call.request.path())

        // CSRF protection: reject cross-origin state-changing API requests.
        if (path.startsWith("/api") && isStateChangingHttpMethod(call.request.httpMethod)) {
            val allowed = isOriginAllowed(
                originHeader = call.request.header(HttpHeaders.Origin),
                refererHeader = call.request.header(HttpHeaders.Referrer),
                hostHeader = call.request.header(HttpHeaders.Host),
                localPort = call.request.local.localPort
            )
            if (!allowed) {
                call.respond(HttpStatusCode.Forbidden, ErrorResponse("Cross-origin request denied."))
                return@intercept finish()
            }
        }

        val isAuthPath = path == "/api/login" ||
            path == "/api/signup" ||
            path == "/api/config" ||
            path == "/api/health" ||
            path == "/login" ||
            path == "/static" ||
            path.startsWith("/static/")

        var session = call.sessions.get<WebSession>()

        if (session == null && path.startsWith("/api") && !isAuthPath) {
            val authHeader = call.request.header(HttpHeaders.Authorization)
            val bearer = authHeader
                ?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }
                ?.substring(7)
                ?.trim()
            val apiKeyHeader = call.request.header("X-API-Key")?.trim()
            val rawToken = bearer ?: apiKeyHeader
            if (!rawToken.isNullOrBlank()) {
                val matched = authenticateApiToken(rawToken)
                if (matched != null) {
                    if (isApiTokenForbiddenPath(path)) {
                        call.respond(
                            HttpStatusCode.Forbidden,
                            ErrorResponse("API tokens are not permitted for this endpoint.")
                        )
                        return@intercept finish()
                    }
                    session = WebSession(
                        userId = matched.userId,
                        databaseMode = DatabaseMode.LOCAL.name,
                        username = matched.username,
                        localUserId = matched.userId,
                        isApiToken = true
                    )
                    call.attributes.put(ResolvedWebSessionKey, session)
                }
            }
        }

        if (session == null && !isAuthPath && path != "/" && path != "/index.html") {
            if (path.startsWith("/api")) {
                call.respond(HttpStatusCode.Unauthorized, ErrorResponse("unauthorized"))
            } else {
                call.respondRedirect("/login")
            }
            return@intercept finish()
        }
    }
}
