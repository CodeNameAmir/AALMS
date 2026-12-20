package com.example.myapplication.data.supabase

import android.util.Log
import com.example.myapplication.data.CategoryCount
import com.example.myapplication.data.DayCount
import com.example.myapplication.data.LogWithCategory
import com.example.myapplication.data.TagCount
import com.example.myapplication.data.model.Category
import com.example.myapplication.data.model.CloudProvider
import com.example.myapplication.data.model.ExternalLogEntry
import com.example.myapplication.data.model.LogEntry
import com.example.myapplication.data.model.Tag
import com.example.myapplication.data.model.User
import com.example.myapplication.util.ExistingLogFingerprint
import com.example.myapplication.util.ImportExportUtils
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

sealed class SupabaseLoginResult {
    data class Success(val user: User, val sessionToken: String) : SupabaseLoginResult()
    data class Failure(
        val message: String,
        val isEmailNotVerified: Boolean = false
    ) : SupabaseLoginResult()
}

sealed class SupabaseConnectionStatus {
    data object Idle : SupabaseConnectionStatus()
    data object Checking : SupabaseConnectionStatus()
    data class Connected(val username: String? = null) : SupabaseConnectionStatus()
    data class Disconnected(val message: String) : SupabaseConnectionStatus()
    data class SessionRequired(val message: String) : SupabaseConnectionStatus()
    data class NotConfigured(val message: String) : SupabaseConnectionStatus()
}

data class SupabasePasswordChangeResult(
    val success: Boolean,
    val newToken: String? = null,
    val errorMessage: String? = null
)

@Serializable
data class LbUserDto(
    @SerialName("id") val id: String,
    @SerialName("username") val username: String,
    @SerialName("must_change_password") val mustChangePassword: Boolean = false
)

@Serializable
data class LbLoginResponse(
    @SerialName("token") val token: String,
    @SerialName("user") val user: LbUserDto
)

@Serializable
data class LbChangePasswordResponse(
    @SerialName("ok") val ok: Boolean = false,
    @SerialName("token") val token: String? = null,
    @SerialName("user") val user: LbUserDto? = null
)

data class SupabaseDeleteAccountResult(
    val success: Boolean,
    val errorMessage: String? = null
)

@Serializable
data class LbDeleteAccountResponse(
    @SerialName("ok") val ok: Boolean = false,
    @SerialName("code") val code: String? = null,
    @SerialName("message") val message: String? = null
)

@Serializable
data class LbCategoryDto(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("color") val color: String = "#3b82f6",
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("log_count") val logCount: Int = 0
)

@Serializable
data class LbTagDto(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("color") val color: String = "#64748b",
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("usage_count") val usageCount: Int = 0
)

@Serializable
data class LbLogTagItemDto(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("color") val color: String = "#64748b"
)

@Serializable
data class LbLogDto(
    @SerialName("id") val id: String,
    @SerialName("message") val message: String,
    @SerialName("category_id") val categoryId: String? = null,
    @SerialName("category_name") val categoryName: String? = null,
    @SerialName("category_color") val categoryColor: String? = null,
    @SerialName("tags") val tags: List<LbLogTagItemDto> = emptyList(),
    @SerialName("pinned") val pinned: Boolean = false,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
)

@Serializable
data class LbCategoryStatDto(
    @SerialName("category_id") val categoryId: String,
    @SerialName("category_name") val categoryName: String,
    @SerialName("category_color") val categoryColor: String = "#64748b",
    @SerialName("count") val count: Int = 0
)

@Serializable
data class LbTagStatDto(
    @SerialName("tag_id") val tagId: String,
    @SerialName("tag_name") val tagName: String,
    @SerialName("tag_color") val tagColor: String = "#64748b",
    @SerialName("count") val count: Int = 0
)

@Serializable
data class LbDayStatDto(
    @SerialName("day") val day: String,
    @SerialName("count") val count: Int = 0
)

@Serializable
data class LbStatsDto(
    @SerialName("total_logs") val totalLogs: Int = 0,
    @SerialName("pinned_logs") val pinnedLogs: Int = 0,
    @SerialName("total_categories") val totalCategories: Int = 0,
    @SerialName("total_tags") val totalTags: Int = 0,
    @SerialName("by_category") val byCategory: List<LbCategoryStatDto> = emptyList(),
    @SerialName("by_tag") val byTag: List<LbTagStatDto> = emptyList(),
    @SerialName("by_day") val byDay: List<LbDayStatDto> = emptyList()
)

@Serializable
data class LbWorkspaceResponse(
    @SerialName("categories") val categories: List<LbCategoryDto> = emptyList(),
    @SerialName("tags") val tags: List<LbTagDto> = emptyList(),
    @SerialName("logs") val logs: List<LbLogDto> = emptyList(),
    @SerialName("total_count") val totalCount: Int = 0,
    @SerialName("page") val page: Int = 1,
    @SerialName("page_size") val pageSize: Int = 20,
    @SerialName("stats") val stats: LbStatsDto = LbStatsDto()
)

@Serializable
data class LbImportResponse(
    @SerialName("imported") val imported: Int = 0,
    @SerialName("skipped") val skipped: Int = 0,
    @SerialName("failed") val failed: Int = 0,
    @SerialName("errors") val errors: List<String> = emptyList()
)

data class SupabaseImportPreviewItem(
    val message: String,
    val categoryName: String?,
    val tags: List<String>
)

data class SupabaseImportDetailedResult(
    val imported: Int,
    val skipped: Int,
    val failed: Int,
    val categories: List<String>,
    val tags: List<String>,
    val preview: List<SupabaseImportPreviewItem>,
    val errors: List<String>
)

@Serializable
data class LbApiTokenDto(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("token_prefix") val tokenPrefix: String,
    @SerialName("last_used_at") val lastUsedAt: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("raw_token") val rawToken: String? = null
)

class SupabaseLogService(
    private val httpTransport: SupabaseHttpTransport = KtorSupabaseHttpTransport(),
    private val configProvider: SupabaseConfigProvider = BuildConfigSupabaseConfigProvider
) {
    private val tag = "SupabaseLogService"
    private val authJson = Json {
        ignoreUnknownKeys = true
        isLenient = false
        coerceInputValues = true
    }
    private val refreshSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 16)
    private val workspaceMutex = Mutex()

    private val _workspaceError = MutableStateFlow<String?>(null)
    val workspaceError: StateFlow<String?> = _workspaceError.asStateFlow()

    private val _connectionStatus = MutableStateFlow<SupabaseConnectionStatus>(SupabaseConnectionStatus.Idle)
    val connectionStatus: StateFlow<SupabaseConnectionStatus> = _connectionStatus.asStateFlow()

    private val _activeProvider = MutableStateFlow(CloudProvider.DEFAULT)
    val activeProvider: StateFlow<CloudProvider> = _activeProvider.asStateFlow()

    @Volatile
    private var sessionToken: String? = null

    @Volatile
    private var tokenProvider: (suspend (CloudProvider) -> String?)? = null

    @Volatile
    private var tokenUpdatedListener: (suspend (CloudProvider, String) -> Unit)? = null

    @Volatile
    private var sessionExpiredListener: (suspend (CloudProvider) -> Unit)? = null

    @Volatile
    private var networkAvailabilityProvider: (() -> Boolean)? = null

    private val coroutineToken = ThreadLocal<String?>()
    private val coroutineProvider = ThreadLocal<CloudProvider?>()
    private val inIsolatedScope = ThreadLocal<Boolean>()

    private data class CachedWorkspace(
        val provider: CloudProvider,
        val token: String,
        val userId: String,
        val snapshot: LbWorkspaceResponse,
        val fetchedAtMs: Long
    )

    @Volatile
    private var cachedWorkspace: CachedWorkspace? = null

    fun setTokenProvider(provider: suspend () -> String?) {
        tokenProvider = { _ -> provider() }
    }

    fun setScopedTokenProvider(provider: suspend (CloudProvider) -> String?) {
        tokenProvider = provider
    }

    fun setTokenUpdatedListener(listener: suspend (String) -> Unit) {
        tokenUpdatedListener = { _, token -> listener(token) }
    }

    fun setScopedTokenUpdatedListener(listener: suspend (CloudProvider, String) -> Unit) {
        tokenUpdatedListener = listener
    }

    fun setSessionExpiredListener(listener: suspend () -> Unit) {
        sessionExpiredListener = { _ -> listener() }
    }

    fun setScopedSessionExpiredListener(listener: suspend (CloudProvider) -> Unit) {
        sessionExpiredListener = listener
    }

    fun setNetworkAvailabilityProvider(provider: () -> Boolean) {
        networkAvailabilityProvider = provider
    }

    fun effectiveProvider(): CloudProvider {
        if (inIsolatedScope.get() == true) {
            coroutineProvider.get()?.let { return it }
        }
        return coroutineProvider.get() ?: _activeProvider.value
    }

    fun setActiveProvider(provider: CloudProvider) {
        val changed = _activeProvider.value != provider
        _activeProvider.value = provider
        if (changed) {
            sessionToken = null
            cachedWorkspace = null
            _workspaceError.value = null
            _connectionStatus.value = SupabaseConnectionStatus.Idle
            refreshSignal.tryEmit(Unit)
        }
    }

    fun clearActiveInMemorySession() {
        sessionToken = null
        cachedWorkspace = null
        _workspaceError.value = null
        _connectionStatus.value = SupabaseConnectionStatus.Idle
    }

    fun clearWorkspaceError() {
        _workspaceError.value = null
    }

    fun reportOffline(message: String? = null) {
        val resolved = message ?: "No internet connection. Cannot reach ${effectiveProvider().shortLabel} server."
        _workspaceError.value = resolved
        _connectionStatus.value = SupabaseConnectionStatus.Disconnected(resolved)
    }

    fun triggerRefresh() {
        cachedWorkspace = null
        refreshSignal.tryEmit(Unit)
    }

    suspend fun refreshWorkspaceNow(userId: String, forceEmit: Boolean = true): String? {
        val previousSnapshot = cachedWorkspace?.snapshot
        val fetched = fetchWorkspaceSnapshotInternal(userId, forceRefresh = true, throwOnError = false)
            ?: return _workspaceError.value ?: "Cannot reach ${effectiveProvider().shortLabel} server."
        if (forceEmit || previousSnapshot != fetched) {
            refreshSignal.tryEmit(Unit)
        }
        return null
    }

    fun setSessionToken(token: String?) {
        val clean = token?.takeIf { it.isNotBlank() }
        if (sessionToken != clean) {
            cachedWorkspace = null
        }
        sessionToken = clean
    }

    /**
     * Runs [block] bound strictly to [provider] and [token] without reading from or mutating
     * the Android app's singleton active provider, session token, or DataStore tokenProvider.
     * Fails closed immediately with an UNAUTHORIZED exception if [token] is null or blank.
     */
    suspend fun <T> withIsolatedSession(
        provider: CloudProvider,
        token: String?,
        block: suspend () -> T
    ): T {
        val clean = token?.trim()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("UNAUTHORIZED: Missing or invalid session token.")
        return withContext(
            coroutineToken.asContextElement(value = clean) +
                coroutineProvider.asContextElement(value = provider) +
                inIsolatedScope.asContextElement(value = true)
        ) {
            block()
        }
    }

    /**
     * Runs [block] bound strictly to [token] without reading from or mutating
     * the Android app's singleton session token or DataStore tokenProvider.
     * Fails closed immediately with an UNAUTHORIZED exception if [token] is null or blank.
     */
    suspend fun <T> withIsolatedSessionToken(token: String?, block: suspend () -> T): T {
        return withIsolatedSession(_activeProvider.value, token, block)
    }

    /**
     * Runs [block] inside an isolated empty session scope so Local SQLite web routes
     * succeed normally while remaining unable to read the Android app's singleton
     * cloud session token or DataStore tokenProvider.
     */
    suspend fun <T> withLocalIsolationScope(block: suspend () -> T): T {
        return withContext(
            coroutineToken.asContextElement(value = null) +
                coroutineProvider.asContextElement(value = null) +
                inIsolatedScope.asContextElement(value = true)
        ) {
            block()
        }
    }

    suspend fun <T> withSessionToken(token: String?, block: suspend () -> T): T {
        return withIsolatedSessionToken(token, block)
    }

    suspend fun getActiveToken(): String? {
        if (inIsolatedScope.get() == true) {
            return coroutineToken.get()?.takeIf { it.isNotBlank() }
        }
        coroutineToken.get()?.takeIf { it.isNotBlank() }?.let { return it }
        sessionToken?.takeIf { it.isNotBlank() }?.let { return it }
        val provider = effectiveProvider()
        val loaded = try {
            tokenProvider?.invoke(provider)?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
        if (loaded != null && effectiveProvider() == provider) {
            sessionToken = loaded
        }
        return loaded
    }

    suspend fun hasActiveSession(): Boolean = !getActiveToken().isNullOrBlank()

    private suspend fun requireToken(): String {
        return getActiveToken()
            ?: throw IllegalStateException("CMS session expired or missing. Please sign in again.")
    }

    private fun invalidateCacheAndRefresh() {
        cachedWorkspace = null
        refreshSignal.tryEmit(Unit)
    }

    private fun toIsoUtc(millis: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return sdf.format(Date(millis))
    }

    private fun parseIsoOrNow(value: String?): Long = ImportExportUtils.parseTimestamp(value)

    private fun isSessionUnauthorizedError(raw: String): Boolean {
        return raw.contains("UNAUTHORIZED: Session expired", ignoreCase = true) ||
            raw.contains("UNAUTHORIZED: Missing or invalid session token", ignoreCase = true) ||
            raw.contains("UNAUTHORIZED: Account not found", ignoreCase = true)
    }

    private suspend fun handleSessionUnauthorizedIfNeeded(e: Exception, provider: CloudProvider = effectiveProvider()) {
        val raw = e.localizedMessage ?: e.message ?: ""
        if (isSessionUnauthorizedError(raw) && inIsolatedScope.get() != true && coroutineToken.get().isNullOrBlank()) {
            sessionToken = null
            cachedWorkspace = null
            try {
                sessionExpiredListener?.invoke(provider)
            } catch (_: Exception) {
                // ignore
            }
        }
    }

    internal fun formatSupabaseError(e: Exception, contextHint: String = "rpc"): String {
        val causes = generateSequence<Throwable>(e) { it.cause }.take(8).toList()
        val combinedMessages = causes.mapNotNull { it.localizedMessage ?: it.message }.joinToString(" | ")
        val classNames = causes.joinToString(" ") { it.javaClass.simpleName }

        val raw = (e.localizedMessage ?: e.message ?: e.javaClass.simpleName).trim()
        val firstSection = raw
            .substringBefore("\nURL:")
            .substringBefore("\nHeaders:")
            .trim()

        val isNetworkError = listOf(
            "UnknownHostException",
            "UnresolvedAddressException",
            "ConnectException",
            "SocketTimeoutException",
            "SocketException",
            "NoRouteToHostException",
            "HttpRequestTimeoutException",
            "ConnectTimeoutException",
            "ClosedChannelException",
            "SSLException",
            "EOFException",
            "StreamResetException"
        ).any { marker ->
            classNames.contains(marker, ignoreCase = true) ||
                combinedMessages.contains(marker, ignoreCase = true)
        } || listOf(
            "Unable to resolve host",
            "Failed to connect",
            "Connection refused",
            "Network is unreachable",
            "No address associated with hostname",
            "Software caused connection abort",
            "Connection reset",
            "Not enough data available",
            "unexpected end of stream",
            "timed out"
        ).any { marker ->
            combinedMessages.contains(marker, ignoreCase = true)
        }

        return when {
            raw.contains("EMAIL_NOT_VERIFIED", ignoreCase = true) -> {
                val detail = firstSection.substringAfter("EMAIL_NOT_VERIFIED", "").trimStart(':', ' ').trim()
                detail.ifBlank {
                    "Your email address is not verified yet. Please verify your email before signing in."
                }
            }
            raw.contains("Invalid username or password", ignoreCase = true) ->
                "Invalid username or password."
            raw.contains("already exists", ignoreCase = true) || raw.contains("23505") ->
                "Username already exists. Please choose another username."
            raw.contains("RATE_LIMITED", ignoreCase = true) ->
                "Too many requests. Please try again later."
            raw.contains("PASSWORD_CHANGE_REQUIRED", ignoreCase = true) ->
                "Password change is required before accessing workspace data."
            isSessionUnauthorizedError(raw) ->
                "Session expired or invalid. Please sign in again."
            raw.contains("PGRST202") || raw.contains("Could not find the function", ignoreCase = true) ->
                "Required CMS RPC function '$contextHint' was not found on ${effectiveProvider().shortLabel}."
            raw.contains("42501") || raw.contains("permission denied", ignoreCase = true) ->
                "Permission denied (42501) on '$contextHint'. Direct table access is disabled; ensure the CMS RPC functions are deployed and granted to anon."
            isNetworkError ->
                "Cannot reach ${effectiveProvider().shortLabel} server. Check your internet connection."
            else -> firstSection.ifBlank { "${effectiveProvider().shortLabel} error (${e.javaClass.simpleName})" }
        }
    }

    suspend fun testConnection(hasInternet: Boolean? = null): SupabaseConnectionStatus {
        val provider = effectiveProvider()
        val isolated = inIsolatedScope.get() == true
        if (!isolated) _connectionStatus.value = SupabaseConnectionStatus.Checking
        val client = SupabaseManager.getClient(provider)
        if (client == null) {
            val msg = "${provider.label} is not configured."
            val status = SupabaseConnectionStatus.NotConfigured(msg)
            if (!isolated) {
                _connectionStatus.value = status
                _workspaceError.value = msg
            }
            return status
        }

        val internetOk = hasInternet ?: (networkAvailabilityProvider?.invoke() ?: true)
        if (!internetOk) {
            val msg = "No internet connection. Cannot reach ${provider.shortLabel} server."
            val status = SupabaseConnectionStatus.Disconnected(msg)
            if (!isolated) {
                _connectionStatus.value = status
                _workspaceError.value = msg
            }
            return status
        }

        val token = getActiveToken()
        if (token.isNullOrBlank()) {
            val msg = "No active ${provider.shortLabel} session. Sign in with ${provider.shortLabel} to connect."
            val status = SupabaseConnectionStatus.SessionRequired(msg)
            if (!isolated) {
                _connectionStatus.value = status
                _workspaceError.value = msg
            }
            return status
        }

        return try {
            val dto = client.postgrest.rpc(
                function = "lb_me",
                parameters = buildJsonObject { put("p_token", token) }
            ).decodeAs<LbUserDto>()
            if (!isolated) _workspaceError.value = null
            val status = SupabaseConnectionStatus.Connected(dto.username)
            if (!isolated) _connectionStatus.value = status
            status
        } catch (e: Exception) {
            Log.e(tag, "testConnection (lb_me) failed", e)
            val raw = e.localizedMessage ?: e.message ?: ""
            val msg = formatSupabaseError(e, "lb_me")
            handleSessionUnauthorizedIfNeeded(e)
            val status = if (isSessionUnauthorizedError(raw) || !hasActiveSession()) {
                SupabaseConnectionStatus.SessionRequired(msg)
            } else {
                SupabaseConnectionStatus.Disconnected(msg)
            }
            if (!isolated) {
                _connectionStatus.value = status
                _workspaceError.value = msg
            }
            status
        }
    }

    // --- Auth & Session RPCs ---

    private fun rpcAuthHeaders(anonKey: String): Map<String, String> = mapOf(
        "apikey" to anonKey,
        "Authorization" to "Bearer $anonKey",
        "Content-Type" to "application/json",
        "Accept" to "application/json"
    )

    private fun edgeFunctionHeaders(anonKey: String): Map<String, String> = mapOf(
        "apikey" to anonKey,
        "Content-Type" to "application/json"
    )

    private fun extractPostgrestErrorMessage(body: String): String {
        val parsed = try {
            authJson.decodeFromString<PostgrestErrorDto>(body)
        } catch (_: Exception) {
            null
        }
        val msg = parsed?.message?.trim()?.takeIf { it.isNotBlank() }
        if (msg != null) return msg
        return listOfNotNull(parsed?.details, parsed?.hint, parsed?.code)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .ifBlank { body.trim() }
    }

    private fun isValidEmailSyntax(email: String): Boolean {
        return email.matches(Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"))
    }

    private fun mapPublicAuthErrorMessage(code: String?, serverMessage: String?, serverError: String?): String {
        val cleanServerMsg = serverMessage?.trim()?.takeIf { it.isNotBlank() }
            ?: serverError?.trim()?.takeIf { it.isNotBlank() }
        if (cleanServerMsg != null) return cleanServerMsg
        return when (code?.uppercase(Locale.US)) {
            "CAPTCHA_FAILED" -> "Security check failed. Please complete the Turnstile challenge again."
            "EMAIL_TAKEN" -> "An account with this email already exists."
            "USERNAME_TAKEN" -> "This username is already taken. Please choose another."
            "EMAIL_PENDING_VERIFICATION" -> "This email already has a pending verification. Enter your verification code or resend a new one."
            "EMAIL_DELIVERY_FAILED" -> "Account created, but we could not send the verification email. Please try resending the code."
            "INVALID_USERNAME" -> "Please enter a valid username (2–64 characters)."
            "INVALID_EMAIL" -> "Please enter a valid email address."
            "INVALID_PASSWORD" -> "Password must be between 6 and 128 characters."
            "OTP_COOLDOWN" -> "Please wait before requesting another verification code."
            "RATE_LIMITED" -> "Too many requests. Please try again later."
            else -> "Authentication request failed. Please try again."
        }
    }

    suspend fun login(
        username: String,
        passwordPlain: String,
        persistToClientSession: Boolean = true,
        provider: CloudProvider = effectiveProvider()
    ): SupabaseLoginResult {
        if (!configProvider.isConfigured(provider)) {
            return SupabaseLoginResult.Failure("${provider.label} is not configured.")
        }
        if (networkAvailabilityProvider?.invoke() == false) {
            return SupabaseLoginResult.Failure("No internet connection. Cannot reach ${provider.shortLabel} server.")
        }
        val cleanUsername = username.trim()
        if (cleanUsername.isBlank() || passwordPlain.isBlank()) {
            return SupabaseLoginResult.Failure("Username or email and password are required.")
        }
        return try {
            val baseUrl = configProvider.supabaseUrl(provider).trimEnd('/')
            val anonKey = configProvider.anonKey(provider)
            val payload = buildJsonObject {
                put("p_username", cleanUsername)
                put("p_password", passwordPlain)
            }.toString()

            val httpResponse = httpTransport.postJson(
                url = "$baseUrl/rest/v1/rpc/lb_login",
                headers = rpcAuthHeaders(anonKey),
                jsonBody = payload
            )

            if (httpResponse.statusCode in 200..299) {
                val response = authJson.decodeFromString<LbLoginResponse>(httpResponse.body)
                if (persistToClientSession && inIsolatedScope.get() != true && provider == _activeProvider.value) {
                    setSessionToken(response.token)
                }
                SupabaseLoginResult.Success(
                    user = User(
                        id = response.user.id,
                        username = response.user.username,
                        passwordHash = "",
                        createdAt = System.currentTimeMillis(),
                        mustChangePassword = response.user.mustChangePassword
                    ),
                    sessionToken = response.token
                )
            } else {
                val errorText = extractPostgrestErrorMessage(httpResponse.body)
                if (errorText.contains("EMAIL_NOT_VERIFIED", ignoreCase = true)) {
                    val detail = errorText
                        .substringAfter("EMAIL_NOT_VERIFIED", "")
                        .trimStart(':', ' ')
                        .trim()
                    val cleanMsg = detail.ifBlank {
                        "Your email address is not verified yet. Please verify your email to sign in."
                    }
                    SupabaseLoginResult.Failure(
                        message = cleanMsg,
                        isEmailNotVerified = true
                    )
                } else {
                    SupabaseLoginResult.Failure(
                        message = formatSupabaseError(RuntimeException(errorText), "lb_login"),
                        isEmailNotVerified = false
                    )
                }
            }
        } catch (e: Exception) {
            safeLogError(tag, "lb_login failed", e)
            val raw = e.localizedMessage ?: e.message ?: ""
            val isUnverified = raw.contains("EMAIL_NOT_VERIFIED", ignoreCase = true)
            SupabaseLoginResult.Failure(
                message = formatSupabaseError(e, "lb_login"),
                isEmailNotVerified = isUnverified
            )
        }
    }

    suspend fun signupWithTurnstile(
        email: String,
        username: String,
        passwordPlain: String,
        turnstileToken: String,
        provider: CloudProvider = effectiveProvider()
    ): SupabaseSignupResult {
        if (!configProvider.isConfigured(provider)) {
            return SupabaseSignupResult.Failure("${provider.label} is not configured.")
        }
        if (networkAvailabilityProvider?.invoke() == false) {
            return SupabaseSignupResult.Failure("No internet connection. Cannot reach ${provider.shortLabel} server.")
        }
        val cleanEmail = email.trim()
        val cleanUsername = username.trim()
        val cleanToken = turnstileToken.trim()
        if (!isValidEmailSyntax(cleanEmail)) {
            return SupabaseSignupResult.Failure("Please enter a valid email address.", code = "INVALID_EMAIL")
        }
        if (cleanUsername.length < 2 || cleanUsername.length > 64) {
            return SupabaseSignupResult.Failure("Username must be between 2 and 64 characters.", code = "INVALID_USERNAME")
        }
        if (passwordPlain.length < 6 || passwordPlain.length > 128) {
            return SupabaseSignupResult.Failure("Password must be between 6 and 128 characters.", code = "INVALID_PASSWORD")
        }
        if (cleanToken.isBlank()) {
            return SupabaseSignupResult.Failure("Please complete the security check before submitting.", code = "CAPTCHA_FAILED")
        }

        return try {
            val baseUrl = configProvider.supabaseUrl(provider).trimEnd('/')
            val anonKey = configProvider.anonKey(provider)
            val payload = buildJsonObject {
                put("action", "signup")
                put("username", cleanUsername)
                put("email", cleanEmail)
                put("password", passwordPlain)
                put("turnstile_token", cleanToken)
            }.toString()

            val httpResponse = httpTransport.postJson(
                url = "$baseUrl/functions/v1/public-auth",
                headers = edgeFunctionHeaders(anonKey),
                jsonBody = payload
            )

            val dto = try {
                authJson.decodeFromString<PublicAuthResponseDto>(httpResponse.body)
            } catch (_: Exception) {
                null
            }
            val code = dto?.code?.trim()?.takeIf { it.isNotBlank() }

            when {
                httpResponse.statusCode in 200..299 && (dto?.ok == true || dto?.verificationPending == true) -> {
                    SupabaseSignupResult.VerificationPending(
                        email = dto.email?.trim()?.takeIf { it.isNotBlank() } ?: cleanEmail,
                        username = dto.username?.trim()?.takeIf { it.isNotBlank() } ?: cleanUsername,
                        message = dto.message?.trim()?.takeIf { it.isNotBlank() }
                            ?: "Verification code sent to $cleanEmail.",
                        isDeliveryFailure = false,
                        code = code
                    )
                }
                (httpResponse.statusCode == 409 && code.equals("EMAIL_PENDING_VERIFICATION", ignoreCase = true)) ||
                    (httpResponse.statusCode == 409 && dto?.verificationPending == true) -> {
                    SupabaseSignupResult.VerificationPending(
                        email = dto?.email?.trim()?.takeIf { it.isNotBlank() } ?: cleanEmail,
                        username = dto?.username?.trim()?.takeIf { it.isNotBlank() } ?: cleanUsername,
                        message = mapPublicAuthErrorMessage(code, dto?.message, dto?.error),
                        isDeliveryFailure = false,
                        code = code ?: "EMAIL_PENDING_VERIFICATION"
                    )
                }
                (httpResponse.statusCode == 502 && code.equals("EMAIL_DELIVERY_FAILED", ignoreCase = true)) ||
                    (httpResponse.statusCode == 502 && dto?.verificationPending == true) -> {
                    SupabaseSignupResult.VerificationPending(
                        email = dto?.email?.trim()?.takeIf { it.isNotBlank() } ?: cleanEmail,
                        username = dto?.username?.trim()?.takeIf { it.isNotBlank() } ?: cleanUsername,
                        message = mapPublicAuthErrorMessage(code, dto?.message, dto?.error),
                        isDeliveryFailure = true,
                        code = code ?: "EMAIL_DELIVERY_FAILED"
                    )
                }
                else -> {
                    val message = if (dto != null) {
                        mapPublicAuthErrorMessage(code, dto.message, dto.error)
                    } else {
                        formatSupabaseError(RuntimeException(httpResponse.body), "public-auth")
                    }
                    SupabaseSignupResult.Failure(message = message, code = code)
                }
            }
        } catch (e: Exception) {
            safeLogError(tag, "public-auth signup failed", e)
            SupabaseSignupResult.Failure(formatSupabaseError(e, "public-auth"))
        }
    }

    suspend fun verifyEmailOtp(
        email: String,
        code: String,
        provider: CloudProvider = effectiveProvider()
    ): SupabaseVerifyEmailResult {
        if (!configProvider.isConfigured(provider)) {
            return SupabaseVerifyEmailResult.Failure("${provider.label} is not configured.")
        }
        if (networkAvailabilityProvider?.invoke() == false) {
            return SupabaseVerifyEmailResult.Failure("No internet connection. Cannot reach ${provider.shortLabel} server.")
        }
        val cleanEmail = email.trim()
        val cleanCode = code.trim()
        if (!isValidEmailSyntax(cleanEmail)) {
            return SupabaseVerifyEmailResult.Failure("Please enter a valid email address.")
        }
        if (cleanCode.length != 6 || !cleanCode.all { it.isDigit() }) {
            return SupabaseVerifyEmailResult.Failure("Please enter the 6-digit verification code.")
        }

        return try {
            val baseUrl = configProvider.supabaseUrl(provider).trimEnd('/')
            val anonKey = configProvider.anonKey(provider)
            val payload = buildJsonObject {
                put("p_email", cleanEmail)
                put("p_code", cleanCode)
            }.toString()

            val httpResponse = httpTransport.postJson(
                url = "$baseUrl/rest/v1/rpc/lb_verify_email",
                headers = rpcAuthHeaders(anonKey),
                jsonBody = payload
            )

            if (httpResponse.statusCode in 200..299) {
                val dto = authJson.decodeFromString<LbVerifyEmailResponseDto>(httpResponse.body)
                if (dto.ok) {
                    SupabaseVerifyEmailResult.Success(
                        message = dto.message?.trim()?.takeIf { it.isNotBlank() }
                            ?: "Email verified! You can now sign in."
                    )
                } else {
                    val failureCode = dto.code?.trim()?.takeIf { it.isNotBlank() }
                    val fallback = when (failureCode?.uppercase(Locale.US)) {
                        "INVALID_OTP" -> "Invalid verification code. Please check the 6-digit code and try again."
                        "OTP_EXPIRED" -> "Verification code has expired. Please request a new code."
                        "OTP_LOCKED" -> "Too many incorrect attempts. Please request a new verification code."
                        else -> "Verification failed. Please check your code and try again."
                    }
                    SupabaseVerifyEmailResult.Failure(
                        message = dto.message?.trim()?.takeIf { it.isNotBlank() } ?: fallback,
                        code = failureCode
                    )
                }
            } else {
                val errorText = extractPostgrestErrorMessage(httpResponse.body)
                if (errorText.contains("RATE_LIMITED", ignoreCase = true)) {
                    SupabaseVerifyEmailResult.Failure(
                        message = "Too many verification attempts. Please try again later.",
                        code = "RATE_LIMITED"
                    )
                } else {
                    SupabaseVerifyEmailResult.Failure(
                        message = formatSupabaseError(RuntimeException(errorText), "lb_verify_email")
                    )
                }
            }
        } catch (e: Exception) {
            safeLogError(tag, "lb_verify_email failed", e)
            val raw = e.localizedMessage ?: e.message ?: ""
            val codeTag = if (raw.contains("RATE_LIMITED", ignoreCase = true)) "RATE_LIMITED" else null
            SupabaseVerifyEmailResult.Failure(
                message = formatSupabaseError(e, "lb_verify_email"),
                code = codeTag
            )
        }
    }

    suspend fun resendVerificationOtp(
        email: String,
        turnstileToken: String,
        provider: CloudProvider = effectiveProvider()
    ): SupabaseResendOtpResult {
        if (!configProvider.isConfigured(provider)) {
            return SupabaseResendOtpResult.Failure("${provider.label} is not configured.")
        }
        if (networkAvailabilityProvider?.invoke() == false) {
            return SupabaseResendOtpResult.Failure("No internet connection. Cannot reach ${provider.shortLabel} server.")
        }
        val cleanEmail = email.trim()
        val cleanToken = turnstileToken.trim()
        if (!isValidEmailSyntax(cleanEmail)) {
            return SupabaseResendOtpResult.Failure("Please enter a valid email address.", code = "INVALID_EMAIL")
        }
        if (cleanToken.isBlank()) {
            return SupabaseResendOtpResult.Failure("Please complete the security check before resending.", code = "CAPTCHA_FAILED")
        }

        return try {
            val baseUrl = configProvider.supabaseUrl(provider).trimEnd('/')
            val anonKey = configProvider.anonKey(provider)
            val payload = buildJsonObject {
                put("action", "resend_otp")
                put("email", cleanEmail)
                put("turnstile_token", cleanToken)
            }.toString()

            val httpResponse = httpTransport.postJson(
                url = "$baseUrl/functions/v1/public-auth",
                headers = edgeFunctionHeaders(anonKey),
                jsonBody = payload
            )

            val dto = try {
                authJson.decodeFromString<PublicAuthResponseDto>(httpResponse.body)
            } catch (_: Exception) {
                null
            }
            val code = dto?.code?.trim()?.takeIf { it.isNotBlank() }

            if (httpResponse.statusCode in 200..299 && dto?.ok != false) {
                SupabaseResendOtpResult.Success(
                    message = dto?.message?.trim()?.takeIf { it.isNotBlank() }
                        ?: "If an unverified account exists for this email, a new verification code has been sent."
                )
            } else {
                val message = if (dto != null) {
                    mapPublicAuthErrorMessage(code, dto.message, dto.error)
                } else {
                    formatSupabaseError(RuntimeException(httpResponse.body), "public-auth")
                }
                SupabaseResendOtpResult.Failure(message = message, code = code)
            }
        } catch (e: Exception) {
            safeLogError(tag, "public-auth resend_otp failed", e)
            SupabaseResendOtpResult.Failure(formatSupabaseError(e, "public-auth"))
        }
    }

    suspend fun fetchMe(): User? {
        val provider = effectiveProvider()
        val client = SupabaseManager.getClient(provider) ?: return null
        val token = getActiveToken() ?: return null
        return try {
            val dto = client.postgrest.rpc(
                function = "lb_me",
                parameters = buildJsonObject { put("p_token", token) }
            ).decodeAs<LbUserDto>()
            User(
                id = dto.id,
                username = dto.username,
                passwordHash = "",
                createdAt = System.currentTimeMillis(),
                mustChangePassword = dto.mustChangePassword
            )
        } catch (e: Exception) {
            Log.e(tag, "lb_me failed", e)
            handleSessionUnauthorizedIfNeeded(e, provider)
            null
        }
    }

    suspend fun logout(provider: CloudProvider = effectiveProvider()) {
        val token = getActiveToken()
        val isolated = inIsolatedScope.get() == true
        if (!isolated) {
            sessionToken = null
            cachedWorkspace = null
        }
        if (configProvider.isConfigured(provider) && !token.isNullOrBlank()) {
            try {
                val baseUrl = configProvider.supabaseUrl(provider).trimEnd('/')
                val anonKey = configProvider.anonKey(provider)
                val payload = buildJsonObject {
                    put("p_token", token)
                }.toString()
                httpTransport.postJson(
                    url = "$baseUrl/rest/v1/rpc/lb_logout",
                    headers = rpcAuthHeaders(anonKey),
                    jsonBody = payload
                )
            } catch (e: Exception) {
                try {
                    Log.w(tag, "lb_logout failed", e)
                } catch (_: RuntimeException) {
                    // Android Log is not mocked in plain JVM unit tests.
                }
            }
        }
    }

    suspend fun changePassword(currentPassword: String, newPassword: String): SupabasePasswordChangeResult {
        val provider = effectiveProvider()
        val client = SupabaseManager.getClient(provider)
            ?: return SupabasePasswordChangeResult(false, errorMessage = "${provider.label} is not configured.")
        val token = getActiveToken()
            ?: return SupabasePasswordChangeResult(false, errorMessage = "Session expired. Please sign in again.")
        if (newPassword.length < 6 || newPassword.length > 128) {
            return SupabasePasswordChangeResult(false, errorMessage = "New password must be between 6 and 128 characters.")
        }
        return try {
            val res = client.postgrest.rpc(
                function = "lb_change_password",
                parameters = buildJsonObject {
                    put("p_token", token)
                    put("p_current_password", currentPassword)
                    put("p_new_password", newPassword)
                }
            ).decodeAs<LbChangePasswordResponse>()

            if (res.ok && !res.token.isNullOrBlank()) {
                if (inIsolatedScope.get() != true && coroutineToken.get().isNullOrBlank()) {
                    setSessionToken(res.token)
                    tokenUpdatedListener?.invoke(provider, res.token)
                    refreshSignal.tryEmit(Unit)
                }
                SupabasePasswordChangeResult(success = true, newToken = res.token)
            } else {
                SupabasePasswordChangeResult(false, errorMessage = "Failed to update password.")
            }
        } catch (e: Exception) {
            Log.e(tag, "lb_change_password failed", e)
            handleSessionUnauthorizedIfNeeded(e, provider)
            SupabasePasswordChangeResult(false, errorMessage = formatSupabaseError(e, "lb_change_password"))
        }
    }

    suspend fun deleteAccount(
        currentPassword: String,
        provider: CloudProvider = effectiveProvider()
    ): SupabaseDeleteAccountResult {
        if (!configProvider.isConfigured(provider)) {
            return SupabaseDeleteAccountResult(false, errorMessage = "${provider.label} is not configured.")
        }
        if (networkAvailabilityProvider?.invoke() == false) {
            return SupabaseDeleteAccountResult(false, errorMessage = "No internet connection. Cannot reach ${provider.shortLabel} server.")
        }
        val token = getActiveToken()
            ?: return SupabaseDeleteAccountResult(false, errorMessage = "Session expired. Please sign in again.")
        if (currentPassword.isBlank()) {
            return SupabaseDeleteAccountResult(false, errorMessage = "Enter your current password to confirm deletion.")
        }
        return try {
            val baseUrl = configProvider.supabaseUrl(provider).trimEnd('/')
            val anonKey = configProvider.anonKey(provider)
            val payload = buildJsonObject {
                put("p_token", token)
                put("p_current_password", currentPassword)
            }.toString()
            val response = httpTransport.postJson(
                url = "$baseUrl/rest/v1/rpc/lb_delete_account",
                headers = rpcAuthHeaders(anonKey),
                jsonBody = payload
            )
            when {
                response.statusCode in 200..299 -> {
                    val decoded = runCatching {
                        authJson.decodeFromString<LbDeleteAccountResponse>(response.body)
                    }.getOrNull()
                    if (decoded?.ok == true) {
                        val isolated = inIsolatedScope.get() == true
                        if (!isolated) {
                            sessionToken = null
                            cachedWorkspace = null
                        }
                        SupabaseDeleteAccountResult(success = true)
                    } else {
                        val errMsg = decoded?.message?.takeIf { it.isNotBlank() }
                            ?: "Could not verify password. Account was not deleted."
                        SupabaseDeleteAccountResult(false, errorMessage = errMsg)
                    }
                }
                response.statusCode == 404 -> {
                    SupabaseDeleteAccountResult(
                        false,
                        errorMessage = "Cloud account deletion is not enabled on the server yet. Run the latest account deletion migration in Supabase."
                    )
                }
                else -> {
                    val errDto = runCatching {
                        authJson.decodeFromString<PostgrestErrorDto>(response.body)
                    }.getOrNull()
                    if (errDto?.message?.contains("UNAUTHORIZED", ignoreCase = true) == true) {
                        if (inIsolatedScope.get() != true && coroutineToken.get().isNullOrBlank()) {
                            sessionToken = null
                            cachedWorkspace = null
                            sessionExpiredListener?.invoke(provider)
                        }
                        SupabaseDeleteAccountResult(false, errorMessage = "Session expired. Please sign in again.")
                    } else {
                        SupabaseDeleteAccountResult(
                            false,
                            errorMessage = errDto?.message?.takeIf { it.isNotBlank() }
                                ?: "Failed to delete cloud account (HTTP ${response.statusCode})."
                        )
                    }
                }
            }
        } catch (e: Exception) {
            safeLogError(tag, "lb_delete_account failed", e)
            SupabaseDeleteAccountResult(false, errorMessage = formatSupabaseError(e, "lb_delete_account"))
        }
    }

    // Admin user listing & creation are intentionally NOT exposed in the CMS RPC API.
    suspend fun fetchUsers(): List<User> = emptyList()

    suspend fun createUserByAdmin(
        @Suppress("UNUSED_PARAMETER") username: String,
        @Suppress("UNUSED_PARAMETER") passwordPlain: String,
        @Suppress("UNUSED_PARAMETER") mustChangePassword: Boolean = true
    ): Pair<User?, String?> {
        return Pair(
            null,
            "User creation is not exposed by the CMS RPC API. Accounts must be created by the administrator directly in Supabase."
        )
    }

    suspend fun seedDefaultCategoriesAndTags(@Suppress("UNUSED_PARAMETER") userId: String) {
        // Production CMS accounts manage their own categories and tags; do not auto-seed.
    }

    // --- Workspace Loading (lb_get_workspace) ---

    suspend fun ensureWorkspaceReachable(userId: String, forceRefresh: Boolean = false): LbWorkspaceResponse {
        return fetchWorkspaceSnapshotInternal(userId, forceRefresh = forceRefresh, throwOnError = true)
            ?: throw IllegalStateException(_workspaceError.value ?: "Cannot reach Supabase server.")
    }

    private suspend fun fetchWorkspaceSnapshot(
        userId: String,
        forceRefresh: Boolean = false
    ): LbWorkspaceResponse? = fetchWorkspaceSnapshotInternal(userId, forceRefresh, throwOnError = false)

    private suspend fun fetchWorkspaceSnapshotInternal(
        userId: String,
        forceRefresh: Boolean = false,
        throwOnError: Boolean = false
    ): LbWorkspaceResponse? {
        val provider = effectiveProvider()
        val client = SupabaseManager.getClient(provider)
        if (client == null) {
            val msg = "${provider.label} is not configured."
            _workspaceError.value = msg
            _connectionStatus.value = SupabaseConnectionStatus.NotConfigured(msg)
            if (throwOnError) throw IllegalStateException(msg)
            return null
        }

        if (networkAvailabilityProvider?.invoke() == false) {
            val msg = "No internet connection. Cannot reach ${provider.shortLabel} server."
            cachedWorkspace = null
            _workspaceError.value = msg
            _connectionStatus.value = SupabaseConnectionStatus.Disconnected(msg)
            if (throwOnError) throw IllegalStateException(msg)
            return null
        }

        val token = getActiveToken()
        val isolated = inIsolatedScope.get() == true
        if (token.isNullOrBlank()) {
            val msg = "No active ${provider.shortLabel} session. Sign in with ${provider.shortLabel} to load cloud logs."
            if (!isolated) {
                _workspaceError.value = msg
                _connectionStatus.value = SupabaseConnectionStatus.SessionRequired(msg)
            }
            if (throwOnError) throw IllegalStateException(msg)
            return null
        }

        val now = System.currentTimeMillis()
        if (!forceRefresh && !isolated) {
            cachedWorkspace?.let { cached ->
                if (cached.provider == provider && cached.token == token && (now - cached.fetchedAtMs) < 5000L) {
                    _workspaceError.value = null
                    return cached.snapshot
                }
            }
        }

        return workspaceMutex.withLock {
            if (networkAvailabilityProvider?.invoke() == false) {
                val msg = "No internet connection. Cannot reach ${provider.shortLabel} server."
                if (!isolated) {
                    cachedWorkspace = null
                    _workspaceError.value = msg
                    _connectionStatus.value = SupabaseConnectionStatus.Disconnected(msg)
                }
                if (throwOnError) throw IllegalStateException(msg)
                return@withLock null
            }

            val recheckNow = System.currentTimeMillis()
            if (!forceRefresh && !isolated) {
                cachedWorkspace?.let { cached ->
                    if (cached.provider == provider && cached.token == token && (recheckNow - cached.fetchedAtMs) < 5000L) {
                        _workspaceError.value = null
                        return@withLock cached.snapshot
                    }
                }
            }

            try {
                val pageSize = 100
                val firstPage = callWorkspaceRpc(client, token, page = 1, pageSize = pageSize)
                val allLogs = firstPage.logs.toMutableList()
                val totalCount = firstPage.totalCount
                var page = 2
                val maxPages = 50
                while (allLogs.size < totalCount && page <= maxPages) {
                    val nextPage = callWorkspaceRpc(client, token, page = page, pageSize = pageSize)
                    if (nextPage.logs.isEmpty()) break
                    allLogs.addAll(nextPage.logs)
                    page++
                }
                val combined = firstPage.copy(logs = allLogs.distinctBy { it.id })
                if (!isolated) {
                    cachedWorkspace = CachedWorkspace(
                        provider = provider,
                        token = token,
                        userId = userId,
                        snapshot = combined,
                        fetchedAtMs = System.currentTimeMillis()
                    )
                    _workspaceError.value = null
                    val currentConn = _connectionStatus.value
                    if (currentConn !is SupabaseConnectionStatus.Connected) {
                        _connectionStatus.value = SupabaseConnectionStatus.Connected(null)
                    }
                }
                combined
            } catch (e: Exception) {
                Log.e(tag, "lb_get_workspace failed", e)
                val raw = e.localizedMessage ?: e.message ?: ""
                val msg = formatSupabaseError(e, "lb_get_workspace")
                handleSessionUnauthorizedIfNeeded(e)
                if (!isolated) {
                    _workspaceError.value = msg
                    _connectionStatus.value = if (isSessionUnauthorizedError(raw) || !hasActiveSession()) {
                        SupabaseConnectionStatus.SessionRequired(msg)
                    } else {
                        SupabaseConnectionStatus.Disconnected(msg)
                    }
                }
                if (throwOnError) throw IllegalStateException(msg, e)
                null
            }
        }
    }

    private suspend fun callWorkspaceRpc(
        client: io.github.jan.supabase.SupabaseClient,
        token: String,
        page: Int,
        pageSize: Int
    ): LbWorkspaceResponse {
        return client.postgrest.rpc(
            function = "lb_get_workspace",
            parameters = buildJsonObject {
                put("p_token", token)
                put("p_page", page)
                put("p_page_size", pageSize)
            }
        ).decodeAs<LbWorkspaceResponse>()
    }

    // --- Categories ---

    suspend fun fetchCategories(userId: String): List<Category> {
        val ws = fetchWorkspaceSnapshot(userId) ?: return emptyList()
        return ws.categories.map {
            Category(
                id = it.id,
                userId = userId,
                name = it.name,
                color = it.color,
                createdAt = parseIsoOrNow(it.createdAt)
            )
        }.sortedBy { it.name.lowercase() }
    }

    fun getAllCategories(userId: String): Flow<List<Category>> = flow {
        emit(fetchCategories(userId))
        refreshSignal.collect {
            emit(fetchCategories(userId))
        }
    }

    suspend fun insertCategory(category: Category): String {
        val client = SupabaseManager.getClient(effectiveProvider()) ?: return category.id
        val token = requireToken()
        val dto = client.postgrest.rpc(
            function = "lb_create_category",
            parameters = buildJsonObject {
                put("p_token", token)
                put("p_name", category.name.trim())
                put("p_color", category.color.ifBlank { "#3b82f6" })
            }
        ).decodeAs<LbCategoryDto>()
        invalidateCacheAndRefresh()
        return dto.id
    }

    suspend fun updateCategory(category: Category) {
        val client = SupabaseManager.getClient(effectiveProvider()) ?: return
        val token = requireToken()
        client.postgrest.rpc(
            function = "lb_update_category",
            parameters = buildJsonObject {
                put("p_token", token)
                put("p_id", category.id)
                put("p_name", category.name.trim())
                put("p_color", category.color.ifBlank { "#3b82f6" })
            }
        )
        invalidateCacheAndRefresh()
    }

    suspend fun deleteCategory(category: Category) {
        val client = SupabaseManager.getClient(effectiveProvider()) ?: return
        val token = requireToken()
        client.postgrest.rpc(
            function = "lb_delete_category",
            parameters = buildJsonObject {
                put("p_token", token)
                put("p_id", category.id)
            }
        )
        invalidateCacheAndRefresh()
    }

    suspend fun getCategoryById(id: String, userId: String = ""): Category? {
        val ws = fetchWorkspaceSnapshot(userId) ?: return null
        return ws.categories.firstOrNull { it.id == id }?.let {
            Category(
                id = it.id,
                userId = userId,
                name = it.name,
                color = it.color,
                createdAt = parseIsoOrNow(it.createdAt)
            )
        }
    }

    // --- Tags ---

    suspend fun fetchTags(userId: String): List<Tag> {
        val ws = fetchWorkspaceSnapshot(userId) ?: return emptyList()
        return ws.tags.map {
            Tag(
                id = it.id,
                userId = userId,
                name = it.name,
                color = it.color,
                createdAt = parseIsoOrNow(it.createdAt)
            )
        }.sortedBy { it.name.lowercase() }
    }

    fun getAllTags(userId: String): Flow<List<Tag>> = flow {
        emit(fetchTags(userId))
        refreshSignal.collect {
            emit(fetchTags(userId))
        }
    }

    suspend fun insertTag(tagEntity: Tag): String {
        val client = SupabaseManager.getClient(effectiveProvider()) ?: return tagEntity.id
        val token = requireToken()
        val dto = client.postgrest.rpc(
            function = "lb_create_or_get_tag",
            parameters = buildJsonObject {
                put("p_token", token)
                put("p_name", tagEntity.name.trim())
                val color = tagEntity.color.trim()
                if (color.isNotEmpty()) put("p_color", color) else put("p_color", JsonNull)
            }
        ).decodeAs<LbTagDto>()
        invalidateCacheAndRefresh()
        return dto.id
    }

    suspend fun updateTag(tagEntity: Tag) {
        val client = SupabaseManager.getClient(effectiveProvider()) ?: return
        val token = requireToken()
        client.postgrest.rpc(
            function = "lb_update_tag",
            parameters = buildJsonObject {
                put("p_token", token)
                put("p_id", tagEntity.id)
                put("p_name", tagEntity.name.trim())
                put("p_color", tagEntity.color.ifBlank { "#64748b" })
            }
        )
        invalidateCacheAndRefresh()
    }

    suspend fun deleteTag(tagEntity: Tag) {
        val client = SupabaseManager.getClient(effectiveProvider()) ?: return
        val token = requireToken()
        client.postgrest.rpc(
            function = "lb_delete_tag",
            parameters = buildJsonObject {
                put("p_token", token)
                put("p_id", tagEntity.id)
            }
        )
        invalidateCacheAndRefresh()
    }

    // --- Logs ---

    private fun LbLogDto.toLogWithCategory(userId: String): LogWithCategory {
        val resolvedCatName = categoryName?.takeIf { !categoryId.isNullOrBlank() && !it.equals("Uncategorized", ignoreCase = true) }
        val resolvedCatColor = if (!categoryId.isNullOrBlank()) categoryColor else null
        return LogWithCategory(
            log = LogEntry(
                id = id,
                userId = userId,
                message = message,
                categoryId = categoryId,
                pinned = pinned,
                attachmentName = null,
                attachmentPath = null,
                attachmentSize = null,
                createdAt = parseIsoOrNow(createdAt),
                updatedAt = parseIsoOrNow(updatedAt)
            ),
            categoryName = resolvedCatName,
            categoryColor = resolvedCatColor,
            tags = tags.map { t ->
                Tag(
                    id = t.id,
                    userId = userId,
                    name = t.name,
                    color = t.color
                )
            }
        )
    }

    suspend fun fetchAllLogsWithDetails(userId: String): List<LogWithCategory> {
        val ws = fetchWorkspaceSnapshot(userId) ?: return emptyList()
        return ws.logs.map { it.toLogWithCategory(userId) }
    }

    fun getFilteredLogs(
        userId: String,
        search: String,
        tagId: String,
        categoryId: String,
        pinned: Boolean = false,
        hasFile: Boolean = false,
        startDate: Long = 0,
        endDate: Long = 0
    ): Flow<List<LogWithCategory>> {
        fun filterList(items: List<LogWithCategory>): List<LogWithCategory> {
            val cleanTagQuery = search.trim().removePrefix("#")
            return items.filter { item ->
                val matchesSearch = search.isBlank() ||
                    item.log.message.contains(search, ignoreCase = true) ||
                    (item.categoryName?.contains(search, ignoreCase = true) == true) ||
                    item.tags.any {
                        it.name.contains(cleanTagQuery, ignoreCase = true) ||
                            "#${it.name}".contains(search, ignoreCase = true)
                    }
                val matchesTag = tagId.isBlank() || item.tags.any { it.id == tagId }
                val matchesCat = categoryId.isBlank() ||
                    (categoryId == "__uncategorized__" && item.log.categoryId.isNullOrBlank()) ||
                    item.log.categoryId == categoryId
                val matchesPinned = !pinned || item.log.pinned
                val matchesFile = !hasFile || !item.log.attachmentPath.isNullOrBlank()
                val matchesStart = startDate == 0L || item.log.createdAt >= startDate
                val matchesEnd = endDate == 0L || item.log.createdAt <= endDate

                matchesSearch && matchesTag && matchesCat && matchesPinned && matchesFile && matchesStart && matchesEnd
            }.sortedWith(
                compareByDescending<LogWithCategory> { it.log.pinned }
                    .thenByDescending { it.log.createdAt }
            )
        }

        return flow {
            emit(filterList(fetchAllLogsWithDetails(userId)))
            refreshSignal.collect {
                emit(filterList(fetchAllLogsWithDetails(userId)))
            }
        }
    }

    private suspend fun resolveTagNames(userId: String, tagIds: List<String>): List<String> {
        if (tagIds.isEmpty()) return emptyList()
        val cached = cachedWorkspace?.snapshot?.tags?.associateBy({ it.id }, { it.name }) ?: emptyMap()
        val missingAny = tagIds.any { !cached.containsKey(it) }
        val tagMap = if (missingAny) {
            fetchWorkspaceSnapshot(userId, forceRefresh = true)?.tags?.associateBy({ it.id }, { it.name }) ?: cached
        } else {
            cached
        }
        return tagIds.mapNotNull { idOrName ->
            val trimmed = idOrName.trim()
            if (trimmed.isEmpty()) null else (tagMap[trimmed] ?: trimmed)
        }.distinct()
    }

    suspend fun insertLog(log: LogEntry, tagIds: List<String> = emptyList()): String {
        val client = SupabaseManager.getClient(effectiveProvider()) ?: return log.id
        val token = requireToken()
        val tagNames = resolveTagNames(log.userId, tagIds)
        val created = client.postgrest.rpc(
            function = "lb_create_log",
            parameters = buildJsonObject {
                put("p_token", token)
                put("p_message", log.message.trim())
                val catId = log.categoryId?.takeIf { it.isNotBlank() }
                if (catId != null) put("p_category_id", catId) else put("p_category_id", JsonNull)
                putJsonArray("p_tags") {
                    tagNames.forEach { add(it) }
                }
                put("p_pinned", log.pinned)
                put("p_created_at", toIsoUtc(log.createdAt))
            }
        ).decodeAs<LbLogDto>()
        invalidateCacheAndRefresh()
        return created.id
    }

    suspend fun updateLog(log: LogEntry, tagIds: List<String>? = null, refreshAfter: Boolean = true) {
        val client = SupabaseManager.getClient(effectiveProvider()) ?: return
        val token = requireToken()
        val catId = log.categoryId?.takeIf { it.isNotBlank() }
        val tagNames = tagIds?.let { resolveTagNames(log.userId, it) }
        client.postgrest.rpc(
            function = "lb_update_log",
            parameters = buildJsonObject {
                put("p_token", token)
                put("p_id", log.id)
                put("p_message", log.message.trim())
                if (catId != null) {
                    put("p_category_id", catId)
                    put("p_clear_category", false)
                } else {
                    put("p_category_id", JsonNull)
                    put("p_clear_category", true)
                }
                if (tagNames != null) {
                    putJsonArray("p_tags") {
                        tagNames.forEach { add(it) }
                    }
                } else {
                    put("p_tags", JsonNull)
                }
                put("p_pinned", log.pinned)
            }
        )
        if (refreshAfter) invalidateCacheAndRefresh()
    }

    suspend fun deleteLogById(
        id: String,
        @Suppress("UNUSED_PARAMETER") userId: String,
        refreshAfter: Boolean = true
    ) {
        val client = SupabaseManager.getClient(effectiveProvider()) ?: return
        val token = requireToken()
        client.postgrest.rpc(
            function = "lb_delete_log",
            parameters = buildJsonObject {
                put("p_token", token)
                put("p_id", id)
            }
        )
        if (refreshAfter) invalidateCacheAndRefresh()
    }

    fun refreshWorkspaceCache() {
        invalidateCacheAndRefresh()
    }

    suspend fun getLogById(id: String, userId: String): LogEntry? {
        return fetchAllLogsWithDetails(userId).firstOrNull { it.log.id == id }?.log
    }

    suspend fun getTagsForLog(logId: String, userId: String): List<Tag> {
        return fetchAllLogsWithDetails(userId).firstOrNull { it.log.id == logId }?.tags ?: emptyList()
    }

    suspend fun togglePin(id: String, @Suppress("UNUSED_PARAMETER") userId: String) {
        val client = SupabaseManager.getClient(effectiveProvider()) ?: return
        val token = requireToken()
        client.postgrest.rpc(
            function = "lb_toggle_pin",
            parameters = buildJsonObject {
                put("p_token", token)
                put("p_id", id)
            }
        )
        invalidateCacheAndRefresh()
    }

    suspend fun importLogsToCms(records: List<ExternalLogEntry>): LbImportResponse {
        val detailed = importLogsToCmsDetailed(records)
        return LbImportResponse(
            imported = detailed.imported,
            skipped = detailed.skipped,
            failed = detailed.failed,
            errors = detailed.errors
        )
    }

    suspend fun importLogsToCmsDetailed(records: List<ExternalLogEntry>): SupabaseImportDetailedResult {
        val client = SupabaseManager.getClient(effectiveProvider())
            ?: throw IllegalStateException("${effectiveProvider().label} is not configured.")
        val token = requireToken()
        if (records.isEmpty()) {
            return SupabaseImportDetailedResult(
                imported = 0,
                skipped = 0,
                failed = 0,
                categories = emptyList(),
                tags = emptyList(),
                preview = emptyList(),
                errors = emptyList()
            )
        }

        val workspace = try {
            fetchWorkspaceSnapshot("", forceRefresh = true)
        } catch (_: Exception) {
            null
        }
        val categoryNamesById = workspace?.categories?.associate { it.id to it.name } ?: emptyMap()
        val existingFingerprints = workspace?.logs?.map { dto ->
            ExistingLogFingerprint(
                id = dto.id,
                message = dto.message,
                categoryName = dto.categoryName ?: dto.categoryId?.let { categoryNamesById[it] },
                tagNames = dto.tags.map { it.name },
                createdAtMillis = parseIsoOrNow(dto.createdAt)
            )
        } ?: emptyList()

        val partition = ImportExportUtils.partitionImportRecords(records, existingFingerprints)
        val candidateRecords = partition.toImport

        var totalImported = 0
        var totalSkipped = partition.skippedCount
        var totalFailed = partition.invalidCount
        val errors = partition.errors.toMutableList()
        val usedCategories = linkedSetOf<String>()
        val usedTags = linkedSetOf<String>()
        val preview = mutableListOf<SupabaseImportPreviewItem>()

        val preImportCategoryNames = workspace?.categories
            ?.map { it.name.trim().lowercase() }
            ?.toSet() ?: emptySet()
        val preImportTagNames = workspace?.tags
            ?.map { it.name.trim().lowercase() }
            ?.toSet() ?: emptySet()

        if (candidateRecords.isNotEmpty()) {
            val desiredCategoryColors = linkedMapOf<String, String>()
            val desiredTagColors = linkedMapOf<String, String>()
            for (entry in candidateRecords) {
                val catName = entry.categoryName
                    ?.takeIf { it.isNotBlank() && !it.equals("Uncategorized", ignoreCase = true) }
                    ?: entry.categoryId?.let { categoryNamesById[it] }
                val catColor = entry.categoryColor?.trim()?.takeIf { it.isNotEmpty() }
                if (!catName.isNullOrBlank() && catColor != null) {
                    desiredCategoryColors.putIfAbsent(catName.trim().lowercase(), catColor)
                }
                entry.tagColors.forEach { (rawTagName, rawColor) ->
                    val cleanName = rawTagName.trim().removePrefix("#").trim().lowercase()
                    val cleanColor = rawColor.trim()
                    if (cleanName.isNotEmpty() && cleanColor.isNotEmpty()) {
                        desiredTagColors.putIfAbsent(cleanName, cleanColor)
                    }
                }
            }

            candidateRecords.chunked(500).forEach { chunk ->
                val payload: JsonArray = buildJsonArray {
                    chunk.forEach { entry ->
                        add(
                            buildJsonObject {
                                put("message", entry.message)
                                val catName = entry.categoryName
                                    ?.takeIf { it.isNotBlank() && !it.equals("Uncategorized", ignoreCase = true) }
                                    ?: entry.categoryId?.let { categoryNamesById[it] }
                                if (catName != null) put("category", catName) else put("category", JsonNull)
                                putJsonArray("tags") {
                                    entry.tags.forEach { add(it) }
                                }
                                put("pinned", entry.pinned)
                                val createdIso = ImportExportUtils.parseTimestampOrNull(entry.createdAt)?.let { toIsoUtc(it) }
                                    ?: entry.createdAt?.takeIf { it.isNotBlank() }
                                if (createdIso != null) put("created_at", createdIso)
                            }
                        )
                    }
                }
                val res = client.postgrest.rpc(
                    function = "lb_import_logs",
                    parameters = buildJsonObject {
                        put("p_token", token)
                        put("p_records", payload)
                    }
                ).decodeAs<LbImportResponse>()
                totalImported += res.imported
                totalSkipped += res.skipped
                totalFailed += res.failed
                errors.addAll(res.errors)
            }

            if (totalImported > 0 && (desiredCategoryColors.isNotEmpty() || desiredTagColors.isNotEmpty())) {
                runCatching {
                    val refreshed = fetchWorkspaceSnapshot("", forceRefresh = true)
                    refreshed?.categories?.forEach { catDto ->
                        val key = catDto.name.trim().lowercase()
                        val desiredColor = desiredCategoryColors[key]
                        if (desiredColor != null && key !in preImportCategoryNames && !catDto.color.equals(desiredColor, ignoreCase = true)) {
                            runCatching {
                                updateCategory(Category(id = catDto.id, userId = "", name = catDto.name, color = desiredColor))
                            }
                        }
                    }
                    refreshed?.tags?.forEach { tagDto ->
                        val key = tagDto.name.trim().lowercase()
                        val desiredColor = desiredTagColors[key]
                        if (desiredColor != null && key !in preImportTagNames && !tagDto.color.equals(desiredColor, ignoreCase = true)) {
                            runCatching {
                                updateTag(Tag(id = tagDto.id, userId = "", name = tagDto.name, color = desiredColor))
                            }
                        }
                    }
                }
            }

            for (entry in candidateRecords) {
                val catName = entry.categoryName?.takeIf { it.isNotBlank() }
                    ?: entry.categoryId?.let { categoryNamesById[it] }
                if (!catName.isNullOrBlank()) {
                    usedCategories.add(catName)
                }
                val cleanTags = entry.tags.map { it.trim().removePrefix("#").trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                usedTags.addAll(cleanTags)
                if (preview.size < 50) {
                    preview.add(
                        SupabaseImportPreviewItem(
                            message = entry.message,
                            categoryName = catName,
                            tags = cleanTags
                        )
                    )
                }
            }
            invalidateCacheAndRefresh()
        }

        return SupabaseImportDetailedResult(
            imported = totalImported,
            skipped = totalSkipped,
            failed = totalFailed,
            categories = usedCategories.toList(),
            tags = usedTags.toList(),
            preview = preview,
            errors = errors
        )
    }

    suspend fun exportLogsFromCms(): List<LogWithCategory> {
        val client = SupabaseManager.getClient(effectiveProvider()) ?: return emptyList()
        val token = requireToken()
        val items = client.postgrest.rpc(
            function = "lb_export_logs",
            parameters = buildJsonObject { put("p_token", token) }
        ).decodeAs<List<LbLogDto>>()
        return items.map { it.toLogWithCategory("") }
    }

    // --- API Tokens RPCs ---

    suspend fun listApiTokens(): List<LbApiTokenDto> {
        val client = SupabaseManager.getClient(effectiveProvider()) ?: return emptyList()
        val token = getActiveToken() ?: return emptyList()
        return try {
            client.postgrest.rpc(
                function = "lb_list_api_tokens",
                parameters = buildJsonObject { put("p_token", token) }
            ).decodeAs<List<LbApiTokenDto>>()
        } catch (e: Exception) {
            Log.e(tag, "lb_list_api_tokens failed", e)
            handleSessionUnauthorizedIfNeeded(e)
            emptyList()
        }
    }

    suspend fun createApiToken(name: String): LbApiTokenDto? {
        val client = SupabaseManager.getClient(effectiveProvider()) ?: return null
        val token = requireToken()
        return client.postgrest.rpc(
            function = "lb_create_api_token",
            parameters = buildJsonObject {
                put("p_token", token)
                put("p_name", name.trim())
            }
        ).decodeAs<LbApiTokenDto>()
    }

    suspend fun deleteApiToken(id: String): Boolean {
        val client = SupabaseManager.getClient(effectiveProvider()) ?: return false
        val token = requireToken()
        return client.postgrest.rpc(
            function = "lb_delete_api_token",
            parameters = buildJsonObject {
                put("p_token", token)
                put("p_id", id)
            }
        ).decodeAs<Boolean>()
    }

    // --- Stats (from lb_get_workspace) ---

    fun getTotalLogCount(userId: String): Flow<Int> = flow {
        emit(fetchWorkspaceSnapshot(userId)?.stats?.totalLogs ?: 0)
        refreshSignal.collect {
            emit(fetchWorkspaceSnapshot(userId)?.stats?.totalLogs ?: 0)
        }
    }

    fun getLogCountsByTag(userId: String): Flow<List<TagCount>> = flow {
        suspend fun load(): List<TagCount> {
            val stats = fetchWorkspaceSnapshot(userId)?.stats ?: return emptyList()
            return stats.byTag.map {
                TagCount(
                    tagId = it.tagId,
                    tagName = it.tagName,
                    tagColor = it.tagColor,
                    count = it.count
                )
            }
        }
        emit(load())
        refreshSignal.collect { emit(load()) }
    }

    fun getLogCountsByCategory(userId: String): Flow<List<CategoryCount>> = flow {
        suspend fun load(): List<CategoryCount> {
            val stats = fetchWorkspaceSnapshot(userId)?.stats ?: return emptyList()
            return stats.byCategory.map {
                CategoryCount(
                    categoryId = if (it.categoryId == "__uncategorized__") "" else it.categoryId,
                    categoryName = it.categoryName,
                    categoryColor = it.categoryColor,
                    count = it.count
                )
            }
        }
        emit(load())
        refreshSignal.collect { emit(load()) }
    }

    fun getLogCountsByDay(userId: String): Flow<List<DayCount>> = flow {
        suspend fun load(): List<DayCount> {
            val stats = fetchWorkspaceSnapshot(userId)?.stats ?: return emptyList()
            return stats.byDay
                .filter { it.count > 0 }
                .map { DayCount(day = it.day, count = it.count) }
                .sortedByDescending { it.day }
        }
        emit(load())
        refreshSignal.collect { emit(load()) }
    }
}
