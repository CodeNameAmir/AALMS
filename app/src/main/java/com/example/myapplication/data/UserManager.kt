package com.example.myapplication.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.myapplication.data.model.Category
import com.example.myapplication.data.model.CloudProvider
import com.example.myapplication.data.model.CloudProviderConfig
import com.example.myapplication.data.model.CloudProviderValidation
import com.example.myapplication.data.model.DatabaseMode
import com.example.myapplication.data.model.Tag
import com.example.myapplication.data.model.User
import com.example.myapplication.data.supabase.CloudProfileTokenVault
import com.example.myapplication.data.supabase.ProviderTokenBackingStore
import com.example.myapplication.data.supabase.SupabaseLogService
import com.example.myapplication.data.supabase.SupabaseLoginResult
import com.example.myapplication.data.supabase.SupabaseManager
import com.example.myapplication.data.supabase.SupabaseResendOtpResult
import com.example.myapplication.data.supabase.SupabaseSignupResult
import com.example.myapplication.data.supabase.SupabaseVerifyEmailResult
import com.example.myapplication.util.AndroidKeystoreTokenCipher
import com.example.myapplication.util.FileUtils
import com.example.myapplication.util.NetworkUtils
import com.example.myapplication.util.PasswordUtils
import com.example.myapplication.util.TokenCipher
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

private val Context.dataStore by preferencesDataStore(name = "user_prefs")

sealed class UserLoginOutcome {
    data object Success : UserLoginOutcome()
    data class EmailNotVerified(val message: String, val prefillEmail: String?) : UserLoginOutcome()
    data class Failure(val message: String) : UserLoginOutcome()
}

@Serializable
data class LocalApiToken(
    val id: String,
    val userId: String,
    val name: String,
    val tokenPrefix: String,
    val tokenHash: String,
    val createdAt: String,
    val lastUsedAt: String? = null
)

class UserManager(
    private val context: Context,
    private val logDao: LogDao,
    private val supabaseLogService: SupabaseLogService,
    private val databaseManager: DatabaseManager,
    private val tokenCipher: TokenCipher = AndroidKeystoreTokenCipher
) {
    private val USER_ID_KEY = stringPreferencesKey("user_id")
    private val USERNAME_KEY = stringPreferencesKey("username")
    private val LOCAL_USER_ID_KEY = stringPreferencesKey("local_user_id")
    private val LOCAL_USERNAME_KEY = stringPreferencesKey("local_username")
    private val LOCAL_MUST_CHANGE_PASSWORD_KEY = booleanPreferencesKey("local_must_change_password")
    private val SUPABASE_USER_ID_KEY = stringPreferencesKey("supabase_user_id")
    private val SUPABASE_USERNAME_KEY = stringPreferencesKey("supabase_username")
    private val SUPABASE_MUST_CHANGE_PASSWORD_KEY = booleanPreferencesKey("supabase_must_change_password")
    private val ARIANET_USER_ID_KEY = stringPreferencesKey("arianet_user_id")
    private val ARIANET_USERNAME_KEY = stringPreferencesKey("arianet_username")
    private val ARIANET_MUST_CHANGE_PASSWORD_KEY = booleanPreferencesKey("arianet_must_change_password")
    private val DATABASE_MODE_KEY = stringPreferencesKey("database_mode")
    private val CLOUD_PROVIDER_KEY = stringPreferencesKey("cloud_provider")
    private val MUST_CHANGE_PASSWORD_KEY = booleanPreferencesKey("must_change_password")
    private val SUPABASE_TOKEN_KEY = stringPreferencesKey(CloudProfileTokenVault.SUPABASE_TOKEN_KEY_NAME)
    private val ARIANET_TOKEN_KEY = stringPreferencesKey(CloudProfileTokenVault.ARIANET_TOKEN_KEY_NAME)
    private val SUPABASE_URL_OVERRIDE_KEY = stringPreferencesKey("supabase_url_override")
    private val SUPABASE_ANON_KEY_OVERRIDE_KEY = stringPreferencesKey("supabase_anon_key_override")
    private val ARIANET_URL_OVERRIDE_KEY = stringPreferencesKey("arianet_url_override")
    private val ARIANET_ANON_KEY_OVERRIDE_KEY = stringPreferencesKey("arianet_anon_key_override")
    private val SERVER_PORT_KEY = intPreferencesKey("server_port")
    private val ACCENT_KEY = stringPreferencesKey("obsidian_accent")
    private val LOCAL_API_TOKENS_KEY = stringPreferencesKey("local_api_tokens")
    private val tokenJson = Json { ignoreUnknownKeys = true }

    private val tokenVault = CloudProfileTokenVault(
        backingStore = object : ProviderTokenBackingStore {
            override suspend fun read(key: String): String? =
                context.dataStore.data.first()[stringPreferencesKey(key)]

            override suspend fun write(key: String, value: String) {
                context.dataStore.edit { prefs -> prefs[stringPreferencesKey(key)] = value }
            }

            override suspend fun remove(key: String) {
                context.dataStore.edit { prefs -> prefs.remove(stringPreferencesKey(key)) }
            }
        },
        tokenCipher = tokenCipher
    )

    companion object {
        const val DEFAULT_SERVER_PORT = 8080
        const val MIN_SERVER_PORT = 1024
        const val MAX_SERVER_PORT = 65535
    }

    private fun tokenKeyFor(provider: CloudProvider) = when (provider) {
        CloudProvider.SUPABASE -> SUPABASE_TOKEN_KEY
        CloudProvider.ARIANET -> ARIANET_TOKEN_KEY
    }

    private fun userIdKeyFor(provider: CloudProvider) = when (provider) {
        CloudProvider.SUPABASE -> SUPABASE_USER_ID_KEY
        CloudProvider.ARIANET -> ARIANET_USER_ID_KEY
    }

    private fun usernameKeyFor(provider: CloudProvider) = when (provider) {
        CloudProvider.SUPABASE -> SUPABASE_USERNAME_KEY
        CloudProvider.ARIANET -> ARIANET_USERNAME_KEY
    }

    private fun mustChangePasswordKeyFor(provider: CloudProvider) = when (provider) {
        CloudProvider.SUPABASE -> SUPABASE_MUST_CHANGE_PASSWORD_KEY
        CloudProvider.ARIANET -> ARIANET_MUST_CHANGE_PASSWORD_KEY
    }

    private fun urlOverrideKeyFor(provider: CloudProvider) = when (provider) {
        CloudProvider.SUPABASE -> SUPABASE_URL_OVERRIDE_KEY
        CloudProvider.ARIANET -> ARIANET_URL_OVERRIDE_KEY
    }

    private fun anonKeyOverrideKeyFor(provider: CloudProvider) = when (provider) {
        CloudProvider.SUPABASE -> SUPABASE_ANON_KEY_OVERRIDE_KEY
        CloudProvider.ARIANET -> ARIANET_ANON_KEY_OVERRIDE_KEY
    }

    init {
        supabaseLogService.setScopedTokenProvider { provider ->
            tokenVault.readToken(provider)
        }
        supabaseLogService.setScopedTokenUpdatedListener { provider, newToken ->
            val encrypted = tokenVault.encryptForStorage(newToken)
            val key = tokenKeyFor(provider)
            context.dataStore.edit { prefs ->
                if (encrypted != null) {
                    prefs[key] = encrypted
                } else {
                    prefs.remove(key)
                }
                prefs[mustChangePasswordKeyFor(provider)] = false
                if (parseMode(prefs[DATABASE_MODE_KEY]) == DatabaseMode.SUPABASE &&
                    parseProvider(prefs[CLOUD_PROVIDER_KEY]) == provider
                ) {
                    prefs[MUST_CHANGE_PASSWORD_KEY] = false
                }
            }
        }
        supabaseLogService.setNetworkAvailabilityProvider {
            isInternetAvailable()
        }
        supabaseLogService.setScopedSessionExpiredListener { expiredProvider ->
            context.dataStore.edit { prefs ->
                prefs.remove(tokenKeyFor(expiredProvider))
                prefs.remove(userIdKeyFor(expiredProvider))
                prefs.remove(usernameKeyFor(expiredProvider))
                prefs.remove(mustChangePasswordKeyFor(expiredProvider))
                val activeMode = parseMode(prefs[DATABASE_MODE_KEY])
                val activeProvider = parseProvider(prefs[CLOUD_PROVIDER_KEY])
                if (activeMode == DatabaseMode.SUPABASE && activeProvider == expiredProvider) {
                    prefs.remove(USER_ID_KEY)
                    prefs.remove(USERNAME_KEY)
                    prefs.remove(MUST_CHANGE_PASSWORD_KEY)
                }
            }
        }
    }

    fun isInternetAvailable(): Boolean = NetworkUtils.isInternetAvailable(context)

    private fun parseMode(modeStr: String?): DatabaseMode {
        return try {
            if (modeStr.isNullOrBlank()) DatabaseMode.LOCAL else DatabaseMode.valueOf(modeStr)
        } catch (_: Exception) {
            DatabaseMode.LOCAL
        }
    }

    private fun parseProvider(providerStr: String?): CloudProvider =
        CloudProvider.fromKey(providerStr)

    val cloudProvider: Flow<CloudProvider> = context.dataStore.data.map { prefs ->
        parseProvider(prefs[CLOUD_PROVIDER_KEY])
    }

    val cloudProviderOverrides: Flow<Map<CloudProvider, CloudProviderConfig>> =
        context.dataStore.data.map { prefs ->
            CloudProvider.entries.associateWith { provider ->
                CloudProviderConfig(
                    provider = provider,
                    url = prefs[urlOverrideKeyFor(provider)].orEmpty(),
                    anonKey = prefs[anonKeyOverrideKeyFor(provider)].orEmpty()
                )
            }
        }

    val cloudProviderConfigs: Flow<Map<CloudProvider, CloudProviderConfig>> =
        cloudProviderOverrides.map { overrideMap ->
            CloudProvider.entries.associateWith { provider ->
                val custom = overrideMap[provider]
                val defaults = SupabaseManager.getBuildConfigDefault(provider)
                CloudProviderConfig(
                    provider = provider,
                    url = custom?.normalizedUrl?.takeIf { it.isNotBlank() } ?: defaults.normalizedUrl,
                    anonKey = custom?.normalizedAnonKey?.takeIf { it.isNotBlank() } ?: defaults.normalizedAnonKey
                )
            }
        }

    suspend fun syncCloudConfigToManager() {
        val prefs = context.dataStore.data.first()
        val activeProvider = parseProvider(prefs[CLOUD_PROVIDER_KEY])
        CloudProvider.entries.forEach { provider ->
            SupabaseManager.updateProviderOverride(
                provider = provider,
                url = prefs[urlOverrideKeyFor(provider)].orEmpty(),
                anonKey = prefs[anonKeyOverrideKeyFor(provider)].orEmpty()
            )
        }
        SupabaseManager.setActiveProvider(activeProvider)
        supabaseLogService.setActiveProvider(activeProvider)
    }

    suspend fun hasSavedCloudSession(provider: CloudProvider): Boolean {
        val prefs = context.dataStore.data.first()
        val savedUserId = prefs[userIdKeyFor(provider)]
        if (savedUserId.isNullOrBlank()) return false
        return !tokenVault.readToken(provider).isNullOrBlank()
    }

    suspend fun isCloudProviderConfigured(provider: CloudProvider): Boolean {
        syncCloudConfigToManager()
        return SupabaseManager.isConfigured(provider)
    }

    suspend fun setCloudProvider(provider: CloudProvider, activateCloudMode: Boolean = false) {
        val prefs = context.dataStore.data.first()
        val previousProvider = parseProvider(prefs[CLOUD_PROVIDER_KEY])
        val currentMode = parseMode(prefs[DATABASE_MODE_KEY])
        val targetMode = if (activateCloudMode) DatabaseMode.SUPABASE else currentMode
        val switchActiveSession = targetMode == DatabaseMode.SUPABASE &&
            (activateCloudMode || previousProvider != provider || currentMode != DatabaseMode.SUPABASE)

        SupabaseManager.setActiveProvider(provider)
        supabaseLogService.setActiveProvider(provider)
        if (previousProvider != provider || currentMode != DatabaseMode.SUPABASE) {
            supabaseLogService.clearActiveInMemorySession()
        }

        val targetUserId = prefs[userIdKeyFor(provider)]?.takeIf { it.isNotBlank() }
        val targetUsername = prefs[usernameKeyFor(provider)]
        val targetMustChange = prefs[mustChangePasswordKeyFor(provider)] ?: false
        val targetToken = if (switchActiveSession && targetUserId != null) {
            tokenVault.readToken(provider)
        } else {
            null
        }
        val canRestoreTargetSession = switchActiveSession && targetUserId != null && !targetToken.isNullOrBlank()

        context.dataStore.edit { editPrefs ->
            editPrefs[CLOUD_PROVIDER_KEY] = provider.name
            if (activateCloudMode) {
                editPrefs[DATABASE_MODE_KEY] = DatabaseMode.SUPABASE.name
            }
            if (switchActiveSession) {
                if (canRestoreTargetSession) {
                    editPrefs[USER_ID_KEY] = targetUserId
                    editPrefs[USERNAME_KEY] = targetUsername.orEmpty()
                    editPrefs[MUST_CHANGE_PASSWORD_KEY] = targetMustChange
                } else {
                    // Target provider has no saved session; clear only the active session pointers
                    // while preserving every other mode/provider's isolated encrypted session.
                    editPrefs.remove(USER_ID_KEY)
                    editPrefs.remove(USERNAME_KEY)
                    editPrefs.remove(MUST_CHANGE_PASSWORD_KEY)
                }
            }
        }
        if (canRestoreTargetSession) {
            supabaseLogService.triggerRefresh()
        }
    }

    suspend fun switchToCloudProvider(provider: CloudProvider) {
        setCloudProvider(provider, activateCloudMode = true)
    }

    suspend fun saveCloudProviderConfig(
        provider: CloudProvider,
        url: String,
        anonKey: String
    ): Pair<Boolean, String?> {
        val validationError = CloudProviderValidation.validateCustomOverride(url, anonKey)
        if (validationError != null) {
            return false to validationError
        }
        val cleanUrl = CloudProviderValidation.normalizeUrl(url)
        val cleanKey = anonKey.trim()
        context.dataStore.edit { prefs ->
            val urlKey = urlOverrideKeyFor(provider)
            val anonPrefKey = anonKeyOverrideKeyFor(provider)
            if (cleanUrl.isBlank()) prefs.remove(urlKey) else prefs[urlKey] = cleanUrl
            if (cleanKey.isBlank()) prefs.remove(anonPrefKey) else prefs[anonPrefKey] = cleanKey
        }
        SupabaseManager.updateProviderOverride(provider, cleanUrl, cleanKey)
        if (provider == supabaseLogService.effectiveProvider()) {
            supabaseLogService.clearActiveInMemorySession()
            supabaseLogService.triggerRefresh()
        }
        return true to null
    }

    val loggedInUserId: Flow<String?> = context.dataStore.data.map { prefs ->
        val sessionId = prefs[USER_ID_KEY]
        if (sessionId.isNullOrBlank()) return@map null
        when (parseMode(prefs[DATABASE_MODE_KEY])) {
            DatabaseMode.SUPABASE -> {
                val activeProvider = parseProvider(prefs[CLOUD_PROVIDER_KEY])
                prefs[userIdKeyFor(activeProvider)]
            }
            DatabaseMode.LOCAL -> prefs[LOCAL_USER_ID_KEY]
        }
    }

    val currentUsername: Flow<String?> = context.dataStore.data.map { prefs ->
        val sessionId = prefs[USER_ID_KEY]
        if (sessionId.isNullOrBlank()) return@map null
        when (parseMode(prefs[DATABASE_MODE_KEY])) {
            DatabaseMode.SUPABASE -> {
                val activeProvider = parseProvider(prefs[CLOUD_PROVIDER_KEY])
                prefs[usernameKeyFor(activeProvider)]
            }
            DatabaseMode.LOCAL -> prefs[LOCAL_USERNAME_KEY]
        }
    }

    val mustChangePassword: Flow<Boolean> = context.dataStore.data.map { prefs ->
        when (parseMode(prefs[DATABASE_MODE_KEY])) {
            DatabaseMode.SUPABASE -> {
                val activeProvider = parseProvider(prefs[CLOUD_PROVIDER_KEY])
                prefs[mustChangePasswordKeyFor(activeProvider)] ?: prefs[MUST_CHANGE_PASSWORD_KEY] ?: false
            }
            DatabaseMode.LOCAL -> prefs[LOCAL_MUST_CHANGE_PASSWORD_KEY] ?: prefs[MUST_CHANGE_PASSWORD_KEY] ?: false
        }
    }

    val databaseMode: Flow<DatabaseMode> = context.dataStore.data.map { prefs ->
        parseMode(prefs[DATABASE_MODE_KEY])
    }

    val serverPort: Flow<Int> = context.dataStore.data.map { prefs ->
        val port = prefs[SERVER_PORT_KEY] ?: DEFAULT_SERVER_PORT
        if (port in MIN_SERVER_PORT..MAX_SERVER_PORT) port else DEFAULT_SERVER_PORT
    }

    val accentKey: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[ACCENT_KEY] ?: "blue"
    }

    suspend fun setAccentKey(key: String) {
        context.dataStore.edit { prefs ->
            prefs[ACCENT_KEY] = key
        }
    }

    suspend fun setServerPort(port: Int) {
        val validPort = port.coerceIn(MIN_SERVER_PORT, MAX_SERVER_PORT)
        context.dataStore.edit { prefs ->
            prefs[SERVER_PORT_KEY] = validPort
        }
    }

    suspend fun getEffectiveSupabaseUserId(): String? {
        val prefs = context.dataStore.data.first()
        val provider = parseProvider(prefs[CLOUD_PROVIDER_KEY])
        return prefs[userIdKeyFor(provider)]
    }

    suspend fun getEffectiveLocalUserId(): String? {
        val prefs = context.dataStore.data.first()
        return prefs[LOCAL_USER_ID_KEY]
    }

    suspend fun resolveLocalUserId(
        preferredUsername: String? = null,
        fallbackUserId: String? = null
    ): String? {
        val prefs = context.dataStore.data.first()
        val storedLocalId = prefs[LOCAL_USER_ID_KEY]
        if (!storedLocalId.isNullOrBlank()) {
            val storedLocal = logDao.getLocalUserById(storedLocalId)
            if (storedLocal != null) {
                return storedLocal.id
            }
            if (logDao.getUserById(storedLocalId) != null && logDao.countLogsForUser(storedLocalId) > 0) {
                return storedLocalId
            }
        }

        val localPasswordUsers = logDao.getAllLocalUsers().first()

        if (!preferredUsername.isNullOrBlank()) {
            val matchingLocal = localPasswordUsers.find {
                it.username.equals(preferredUsername.trim(), ignoreCase = true)
            }
            if (matchingLocal != null) {
                return matchingLocal.id
            }
        }

        val primaryLocalOwnerId = logDao.getPrimaryLocalLogOwnerUserId()
        if (!primaryLocalOwnerId.isNullOrBlank()) {
            return primaryLocalOwnerId
        }

        val firstLocalUser = localPasswordUsers.firstOrNull()
        if (firstLocalUser != null) {
            return firstLocalUser.id
        }

        // Only accept a fallback ID if it actually exists as a real local user row (never a cloud ID).
        if (!fallbackUserId.isNullOrBlank() && logDao.getLocalUserById(fallbackUserId) != null) {
            return fallbackUserId
        }

        return null
    }

    suspend fun setDatabaseMode(mode: DatabaseMode) {
        if (mode == DatabaseMode.LOCAL) {
            supabaseLogService.clearWorkspaceError()
            supabaseLogService.clearActiveInMemorySession()
            val prefs = context.dataStore.data.first()
            val resolvedId = resolveLocalUserId(
                preferredUsername = prefs[LOCAL_USERNAME_KEY] ?: prefs[USERNAME_KEY]
            )
            val resolvedUser = if (!resolvedId.isNullOrBlank()) logDao.getUserById(resolvedId) else null
            if (resolvedUser != null) {
                logDao.deduplicateTaxonomy(resolvedUser.id)
                seedLocalDefaultsIfEmpty(resolvedUser.id)
                context.dataStore.edit { editPrefs ->
                    editPrefs[LOCAL_USER_ID_KEY] = resolvedUser.id
                    editPrefs[LOCAL_USERNAME_KEY] = resolvedUser.username
                    editPrefs[LOCAL_MUST_CHANGE_PASSWORD_KEY] = resolvedUser.mustChangePassword
                    editPrefs[USER_ID_KEY] = resolvedUser.id
                    editPrefs[USERNAME_KEY] = resolvedUser.username
                    editPrefs[MUST_CHANGE_PASSWORD_KEY] = resolvedUser.mustChangePassword
                    editPrefs[DATABASE_MODE_KEY] = DatabaseMode.LOCAL.name
                }
            } else {
                // No local account exists yet; switch to Local cleanly and prompt sign-in/sign-up
                // without crashing on missing FK rows or wiping saved cloud sessions.
                context.dataStore.edit { editPrefs ->
                    editPrefs.remove(LOCAL_USER_ID_KEY)
                    editPrefs.remove(LOCAL_USERNAME_KEY)
                    editPrefs.remove(LOCAL_MUST_CHANGE_PASSWORD_KEY)
                    editPrefs.remove(USER_ID_KEY)
                    editPrefs.remove(USERNAME_KEY)
                    editPrefs.remove(MUST_CHANGE_PASSWORD_KEY)
                    editPrefs[DATABASE_MODE_KEY] = DatabaseMode.LOCAL.name
                }
            }
            return
        }

        val activeProvider = parseProvider(context.dataStore.data.first()[CLOUD_PROVIDER_KEY])
        switchToCloudProvider(activeProvider)
    }

    suspend fun hasAnyLocalUsers(): Boolean = logDao.getLocalUserCount() > 0

    suspend fun validateSessionOnStartup() {
        syncCloudConfigToManager()
        val userId = loggedInUserId.first()
        if (userId.isNullOrBlank()) return
        if (databaseMode.first() != DatabaseMode.SUPABASE) return
        val provider = cloudProvider.first()
        if (!SupabaseManager.isConfigured(provider)) return

        if (!supabaseLogService.hasActiveSession()) {
            logout()
            return
        }

        if (!isInternetAvailable()) {
            supabaseLogService.reportOffline("No internet connection. Cannot reach ${provider.shortLabel} server.")
            return
        }

        val remoteUser = supabaseLogService.fetchMe()
        if (remoteUser != null) {
            // Keep cloud accounts strictly isolated from the local SQLite users table.
            val currentToken = supabaseLogService.getActiveToken()
            saveSession(
                userId = remoteUser.id,
                username = remoteUser.username,
                mustChangePassword = remoteUser.mustChangePassword,
                supabaseToken = currentToken,
                mode = DatabaseMode.SUPABASE,
                cloudProvider = provider
            )
        } else if (!supabaseLogService.hasActiveSession()) {
            // Session was rejected by lb_me as expired/invalid; ensure active provider state is cleared.
            logout()
        }
    }

    private suspend fun seedLocalDefaultsIfEmpty(userId: String) {
        if (logDao.getCategoryCount(userId) == 0) {
            val defaultCategories = listOf(
                Category(userId = userId, name = "General", color = "#3b82f6"),
                Category(userId = userId, name = "System", color = "#10b981"),
                Category(userId = userId, name = "Download", color = "#f59e0b"),
                Category(userId = userId, name = "API", color = "#8b5cf6"),
                Category(userId = userId, name = "Temp", color = "#ef4444")
            )
            defaultCategories.forEach { logDao.insertCategory(it) }
        }
        if (logDao.getAllTags(userId).first().isEmpty()) {
            val defaultTags = listOf(
                Tag(userId = userId, name = "important", color = "#ef4444"),
                Tag(userId = userId, name = "network", color = "#3b82f6"),
                Tag(userId = userId, name = "review", color = "#f59e0b"),
                Tag(userId = userId, name = "resolved", color = "#10b981")
            )
            defaultTags.forEach { logDao.insertTag(it) }
        }
    }

    suspend fun login(username: String, passwordPlain: String): Pair<Boolean, String?> {
        return when (val outcome = loginWithResult(username, passwordPlain)) {
            is UserLoginOutcome.Success -> Pair(true, null)
            is UserLoginOutcome.EmailNotVerified -> Pair(false, outcome.message)
            is UserLoginOutcome.Failure -> Pair(false, outcome.message)
        }
    }

    suspend fun loginWithResult(username: String, passwordPlain: String): UserLoginOutcome {
        return try {
            val cleanUsername = username.trim()
            if (cleanUsername.isBlank() || passwordPlain.isBlank()) {
                return UserLoginOutcome.Failure("Username or email and password are required.")
            }

            val mode = databaseMode.first()
            if (mode == DatabaseMode.SUPABASE) {
                syncCloudConfigToManager()
                val provider = cloudProvider.first()
                if (!SupabaseManager.isConfigured(provider)) {
                    return UserLoginOutcome.Failure(
                        "${provider.label} is not configured. Configure its HTTPS endpoint and public anon key or switch to Local SQLite."
                    )
                }
                return when (val result = supabaseLogService.login(cleanUsername, passwordPlain, provider = provider)) {
                    is SupabaseLoginResult.Success -> {
                        val remoteUser = result.user
                        // Do not mirror cloud users into the local Room users table.
                        supabaseLogService.setActiveProvider(provider)
                        supabaseLogService.setSessionToken(result.sessionToken)
                        saveSession(
                            userId = remoteUser.id,
                            username = remoteUser.username,
                            mustChangePassword = remoteUser.mustChangePassword,
                            supabaseToken = result.sessionToken,
                            mode = DatabaseMode.SUPABASE,
                            cloudProvider = provider
                        )
                        UserLoginOutcome.Success
                    }
                    is SupabaseLoginResult.Failure -> {
                        if (result.isEmailNotVerified) {
                            UserLoginOutcome.EmailNotVerified(
                                message = result.message,
                                prefillEmail = cleanUsername.takeIf { it.contains("@") }
                            )
                        } else {
                            UserLoginOutcome.Failure(result.message)
                        }
                    }
                }
            }

            val user = logDao.getLocalUserByUsernameIgnoreCase(cleanUsername)

            if (user != null && PasswordUtils.checkPassword(passwordPlain, user.passwordHash)) {
                seedLocalDefaultsIfEmpty(user.id)
                saveSession(
                    userId = user.id,
                    username = user.username,
                    mustChangePassword = user.mustChangePassword,
                    mode = DatabaseMode.LOCAL
                )
                UserLoginOutcome.Success
            } else {
                UserLoginOutcome.Failure("Invalid username or password")
            }
        } catch (e: Exception) {
            android.util.Log.e("UserManager", "Login failed", e)
            UserLoginOutcome.Failure(e.localizedMessage ?: "Login failed")
        }
    }

    suspend fun signupSupabase(
        email: String,
        username: String,
        passwordPlain: String,
        turnstileToken: String
    ): SupabaseSignupResult {
        syncCloudConfigToManager()
        val provider = cloudProvider.first()
        if (!SupabaseManager.isConfigured(provider)) {
            return SupabaseSignupResult.Failure(
                "${provider.label} is not configured. Configure it or switch to Local SQLite."
            )
        }
        if (!isInternetAvailable()) {
            return SupabaseSignupResult.Failure("No internet connection. Cannot reach ${provider.shortLabel} server.")
        }
        return supabaseLogService.signupWithTurnstile(
            email = email,
            username = username,
            passwordPlain = passwordPlain,
            turnstileToken = turnstileToken,
            provider = provider
        )
    }

    suspend fun verifySupabaseEmail(
        email: String,
        code: String
    ): SupabaseVerifyEmailResult {
        syncCloudConfigToManager()
        val provider = cloudProvider.first()
        if (!SupabaseManager.isConfigured(provider)) {
            return SupabaseVerifyEmailResult.Failure(
                "${provider.label} is not configured. Configure it or switch to Local SQLite."
            )
        }
        if (!isInternetAvailable()) {
            return SupabaseVerifyEmailResult.Failure("No internet connection. Cannot reach ${provider.shortLabel} server.")
        }
        return supabaseLogService.verifyEmailOtp(email = email, code = code, provider = provider)
    }

    suspend fun resendSupabaseOtp(
        email: String,
        turnstileToken: String
    ): SupabaseResendOtpResult {
        syncCloudConfigToManager()
        val provider = cloudProvider.first()
        if (!SupabaseManager.isConfigured(provider)) {
            return SupabaseResendOtpResult.Failure(
                "${provider.label} is not configured. Configure it or switch to Local SQLite."
            )
        }
        if (!isInternetAvailable()) {
            return SupabaseResendOtpResult.Failure("No internet connection. Cannot reach ${provider.shortLabel} server.")
        }
        return supabaseLogService.resendVerificationOtp(
            email = email,
            turnstileToken = turnstileToken,
            provider = provider
        )
    }

    suspend fun register(username: String, passwordPlain: String): Pair<Boolean, String?> {
        return try {
            val cleanUsername = username.trim()
            if (cleanUsername.length < 2 || cleanUsername.length > 64) {
                return Pair(false, "Username must be between 2 and 64 characters.")
            }
            if (passwordPlain.length < 6 || passwordPlain.length > 128) {
                return Pair(false, "Password must be between 6 and 128 characters.")
            }

            if (databaseMode.first() == DatabaseMode.SUPABASE) {
                return Pair(
                    false,
                    "Use the Sign Up screen with email verification and security check to create a cloud account."
                )
            }

            val newUser = logDao.createLocalUserHandlingLegacyMirror(
                username = cleanUsername,
                passwordHash = PasswordUtils.hashPassword(passwordPlain),
                mustChangePassword = false
            ) ?: return Pair(false, "Username \"$cleanUsername\" already exists.")
            seedLocalDefaultsIfEmpty(newUser.id)
            saveSession(
                userId = newUser.id,
                username = newUser.username,
                mustChangePassword = false,
                mode = DatabaseMode.LOCAL
            )
            Pair(true, null)
        } catch (e: Exception) {
            android.util.Log.e("UserManager", "Registration failed", e)
            Pair(false, e.localizedMessage ?: "Failed to create account")
        }
    }

    suspend fun bootstrapLocalAdmin(passwordPlain: String, username: String = "admin"): Pair<Boolean, String?> {
        return try {
            if (databaseMode.first() != DatabaseMode.LOCAL) {
                return Pair(false, "Public registration is closed. Only an administrator can create new accounts.")
            }
            if (logDao.getLocalUserCount() > 0) {
                return Pair(false, "Public registration is closed. Only an administrator can create new accounts.")
            }
            val cleanUsername = username.trim().ifBlank { "admin" }
            if (passwordPlain.length < 6) {
                return Pair(false, "Password must be at least 6 characters")
            }
            val adminUser = logDao.createLocalUserHandlingLegacyMirror(
                username = cleanUsername,
                passwordHash = PasswordUtils.hashPassword(passwordPlain),
                mustChangePassword = false
            ) ?: return Pair(false, "Username \"$cleanUsername\" already exists.")
            seedLocalDefaultsIfEmpty(adminUser.id)
            saveSession(
                userId = adminUser.id,
                username = adminUser.username,
                mustChangePassword = false,
                mode = DatabaseMode.LOCAL
            )
            Pair(true, null)
        } catch (e: Exception) {
            Pair(false, e.localizedMessage ?: "Failed to initialize local admin")
        }
    }

    suspend fun isAdminUser(userId: String): Boolean {
        val sessionUsername = currentUsername.first()
        if (sessionUsername != null && sessionUsername.equals("admin", ignoreCase = true)) {
            return true
        }
        val localUser = logDao.getUserById(userId)
        return localUser?.username?.equals("admin", ignoreCase = true) == true
    }

    suspend fun createUserAsAdmin(
        actorUserId: String,
        newUsername: String,
        passwordPlain: String,
        mustChangePassword: Boolean = true
    ): Pair<Boolean, String?> {
        if (!isAdminUser(actorUserId)) {
            return Pair(false, "Only an administrator can create new user accounts.")
        }

        val mode = databaseMode.first()
        if (mode == DatabaseMode.SUPABASE) {
            val provider = cloudProvider.first()
            if (!SupabaseManager.isConfigured(provider)) {
                return Pair(false, "${provider.label} is not configured.")
            }
            val (_, err) = supabaseLogService.createUserByAdmin(
                newUsername.trim(),
                passwordPlain,
                mustChangePassword
            )
            return Pair(false, err ?: "User creation is not exposed by the CMS RPC API.")
        }

        val cleanUsername = newUsername.trim()
        if (cleanUsername.isBlank() || passwordPlain.length < 6) {
            return Pair(false, "Username and password (min 6 characters) are required.")
        }
        val newUser = logDao.createLocalUserHandlingLegacyMirror(
            username = cleanUsername,
            passwordHash = PasswordUtils.hashPassword(passwordPlain),
            mustChangePassword = mustChangePassword
        ) ?: return Pair(false, "Username \"$cleanUsername\" already exists.")
        seedLocalDefaultsIfEmpty(newUser.id)
        return Pair(true, null)
    }

    suspend fun fetchUsersForAdmin(actorUserId: String): List<User> {
        if (!isAdminUser(actorUserId)) return emptyList()
        val provider = cloudProvider.first()
        return if (databaseMode.first() == DatabaseMode.SUPABASE && SupabaseManager.isConfigured(provider)) {
            supabaseLogService.fetchUsers()
        } else {
            logDao.getAllLocalUsers().first()
        }
    }

    suspend fun changePassword(
        userId: String,
        currentPassword: String,
        newPassword: String
    ): Pair<Boolean, String?> {
        val mode = databaseMode.first()
        val localUser = logDao.getUserById(userId)

        if (mode == DatabaseMode.SUPABASE) {
            val provider = cloudProvider.first()
            if (!SupabaseManager.isConfigured(provider)) {
                return Pair(false, "${provider.label} is not configured.")
            }
            if (newPassword.length < 6 || newPassword.length > 128) {
                return Pair(false, "New password must be between 6 and 128 characters.")
            }
            val result = supabaseLogService.changePassword(currentPassword, newPassword)
            if (!result.success) {
                return Pair(false, result.errorMessage ?: "Failed to update password.")
            }
            if (localUser != null) {
                logDao.updateUser(
                    localUser.copy(
                        mustChangePassword = false
                    )
                )
            }
            val rotatedToken = result.newToken?.takeIf { it.isNotBlank() }
            if (rotatedToken != null) {
                tokenVault.saveToken(provider, rotatedToken)
            }
            context.dataStore.edit { prefs ->
                prefs[mustChangePasswordKeyFor(provider)] = false
                prefs[MUST_CHANGE_PASSWORD_KEY] = false
            }
            return Pair(true, null)
        }

        if (newPassword.length < 6) {
            return Pair(false, "New password must be at least 6 characters.")
        }
        if (localUser == null || localUser.passwordHash.isBlank() ||
            !PasswordUtils.checkPassword(currentPassword, localUser.passwordHash)
        ) {
            return Pair(false, "Current password is incorrect.")
        }
        val nextHash = PasswordUtils.hashPassword(newPassword)
        logDao.updateUser(localUser.copy(passwordHash = nextHash, mustChangePassword = false))
        context.dataStore.edit { prefs ->
            prefs[LOCAL_MUST_CHANGE_PASSWORD_KEY] = false
            prefs[MUST_CHANGE_PASSWORD_KEY] = false
        }
        return Pair(true, null)
    }

    private suspend fun saveSession(
        userId: String,
        username: String,
        mustChangePassword: Boolean,
        supabaseToken: String? = null,
        mode: DatabaseMode = DatabaseMode.LOCAL,
        cloudProvider: CloudProvider = CloudProvider.DEFAULT
    ) {
        context.dataStore.edit { prefs ->
            prefs[USER_ID_KEY] = userId
            prefs[USERNAME_KEY] = username
            prefs[MUST_CHANGE_PASSWORD_KEY] = mustChangePassword
            if (mode == DatabaseMode.SUPABASE || !supabaseToken.isNullOrBlank()) {
                prefs[CLOUD_PROVIDER_KEY] = cloudProvider.name
                prefs[userIdKeyFor(cloudProvider)] = userId
                prefs[usernameKeyFor(cloudProvider)] = username
                prefs[mustChangePasswordKeyFor(cloudProvider)] = mustChangePassword
                if (!supabaseToken.isNullOrBlank()) {
                    val encrypted = tokenVault.encryptForStorage(supabaseToken)
                    val targetTokenKey = tokenKeyFor(cloudProvider)
                    if (encrypted != null) {
                        prefs[targetTokenKey] = encrypted
                    } else {
                        prefs.remove(targetTokenKey)
                    }
                }
            } else {
                prefs[LOCAL_USER_ID_KEY] = userId
                prefs[LOCAL_USERNAME_KEY] = username
                prefs[LOCAL_MUST_CHANGE_PASSWORD_KEY] = mustChangePassword
            }
            prefs[DATABASE_MODE_KEY] = mode.name
        }
    }

    suspend fun deleteAccount(
        userId: String,
        currentPassword: String,
        filesDir: File? = null
    ): Pair<Boolean, String?> {
        if (currentPassword.isBlank()) {
            return Pair(false, "Current password is required.")
        }
        val mode = databaseMode.first()
        if (mode == DatabaseMode.SUPABASE) {
            val provider = cloudProvider.first()
            if (!SupabaseManager.isConfigured(provider)) {
                return Pair(false, "${provider.label} is not configured.")
            }
            if (!isInternetAvailable()) {
                return Pair(false, "No internet connection. Cannot reach ${provider.shortLabel} server.")
            }
            val result = supabaseLogService.deleteAccount(currentPassword, provider = provider)
            if (!result.success) {
                return Pair(false, result.errorMessage ?: "Failed to delete cloud account.")
            }
            // Only remove a local Room mirror row if it has no local password hash,
            // so separate Local SQLite accounts remain untouched.
            val mirrorUser = logDao.getUserById(userId)
            if (mirrorUser != null && mirrorUser.passwordHash.isBlank()) {
                val paths = (
                    logDao.getAllAttachmentPathsForUser(userId) +
                        logDao.getAllLegacyAttachmentPathsForUser(userId)
                    ).distinct()
                logDao.deleteUserAndData(userId)
                if (filesDir != null) {
                    paths.forEach { FileUtils.deleteInternalFile(filesDir, it) }
                }
            }
            clearUserSessionPrefs(
                clearLocalApiTokensForUserId = null,
                cloudProviderToClear = provider,
                clearLocalSessionKeys = false
            )
            return Pair(true, null)
        }

        val localUser = logDao.getUserById(userId)
            ?: return Pair(false, "Account not found.")
        if (!PasswordUtils.checkPassword(currentPassword, localUser.passwordHash)) {
            return Pair(false, "Current password is incorrect.")
        }
        val attachmentPaths = (
            logDao.getAllAttachmentPathsForUser(userId) +
                logDao.getAllLegacyAttachmentPathsForUser(userId)
            ).distinct()
        logDao.deleteUserAndData(userId)
        if (filesDir != null) {
            attachmentPaths.forEach { FileUtils.deleteInternalFile(filesDir, it) }
        }
        clearUserSessionPrefs(
            clearLocalApiTokensForUserId = userId,
            cloudProviderToClear = null,
            clearLocalSessionKeys = true
        )
        return Pair(true, null)
    }

    private suspend fun clearUserSessionPrefs(
        clearLocalApiTokensForUserId: String? = null,
        cloudProviderToClear: CloudProvider? = null,
        clearLocalSessionKeys: Boolean = false
    ) {
        context.dataStore.edit { prefs ->
            prefs.remove(USER_ID_KEY)
            prefs.remove(USERNAME_KEY)
            prefs.remove(MUST_CHANGE_PASSWORD_KEY)
            if (cloudProviderToClear != null) {
                // Only remove the active provider's isolated token & identity keys;
                // never leak or wipe another provider's encrypted session.
                prefs.remove(tokenKeyFor(cloudProviderToClear))
                prefs.remove(userIdKeyFor(cloudProviderToClear))
                prefs.remove(usernameKeyFor(cloudProviderToClear))
                prefs.remove(mustChangePasswordKeyFor(cloudProviderToClear))
            }
            if (clearLocalSessionKeys) {
                prefs.remove(LOCAL_USER_ID_KEY)
                prefs.remove(LOCAL_USERNAME_KEY)
                prefs.remove(LOCAL_MUST_CHANGE_PASSWORD_KEY)
            }
            if (!clearLocalApiTokensForUserId.isNullOrBlank()) {
                val current = try {
                    prefs[LOCAL_API_TOKENS_KEY]?.let { tokenJson.decodeFromString<List<LocalApiToken>>(it) } ?: emptyList()
                } catch (_: Exception) {
                    emptyList()
                }
                prefs[LOCAL_API_TOKENS_KEY] = tokenJson.encodeToString(
                    current.filterNot { it.userId == clearLocalApiTokensForUserId }
                )
            }
        }
    }

    suspend fun logout() {
        val mode = databaseMode.first()
        val activeProvider = cloudProvider.first()
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.logout(provider = activeProvider)
            clearUserSessionPrefs(
                cloudProviderToClear = activeProvider,
                clearLocalSessionKeys = false
            )
        } else {
            supabaseLogService.clearActiveInMemorySession()
            clearUserSessionPrefs(
                cloudProviderToClear = null,
                clearLocalSessionKeys = true
            )
        }
    }

    private fun hashApiToken(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun nowIsoUtc(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return sdf.format(Date())
    }

    private suspend fun readAllLocalApiTokens(): List<LocalApiToken> {
        val raw = context.dataStore.data.first()[LOCAL_API_TOKENS_KEY] ?: return emptyList()
        return try {
            tokenJson.decodeFromString<List<LocalApiToken>>(raw)
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun listLocalApiTokens(userId: String): List<LocalApiToken> {
        return readAllLocalApiTokens().filter { it.userId == userId }
    }

    suspend fun createLocalApiToken(userId: String, name: String): Pair<LocalApiToken, String> {
        val bytes = ByteArray(20)
        SecureRandom().nextBytes(bytes)
        val rawToken = "lb_" + bytes.joinToString("") { "%02x".format(it) }
        val entry = LocalApiToken(
            id = UUID.randomUUID().toString(),
            userId = userId,
            name = name.trim().ifBlank { "Webhook Token" },
            tokenPrefix = rawToken.take(11) + "…",
            tokenHash = hashApiToken(rawToken),
            createdAt = nowIsoUtc(),
            lastUsedAt = null
        )
        context.dataStore.edit { prefs ->
            val current = try {
                prefs[LOCAL_API_TOKENS_KEY]?.let { tokenJson.decodeFromString<List<LocalApiToken>>(it) } ?: emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            prefs[LOCAL_API_TOKENS_KEY] = tokenJson.encodeToString(listOf(entry) + current)
        }
        return entry to rawToken
    }

    suspend fun deleteLocalApiToken(userId: String, tokenId: String): Boolean {
        var deleted = false
        context.dataStore.edit { prefs ->
            val current = try {
                prefs[LOCAL_API_TOKENS_KEY]?.let { tokenJson.decodeFromString<List<LocalApiToken>>(it) } ?: emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            val next = current.filterNot {
                val match = it.id == tokenId && it.userId == userId
                if (match) deleted = true
                match
            }
            prefs[LOCAL_API_TOKENS_KEY] = tokenJson.encodeToString(next)
        }
        return deleted
    }

    suspend fun authenticateLocalApiToken(rawToken: String): LocalApiToken? {
        val trimmed = rawToken.trim()
        if (trimmed.isBlank()) return null
        val targetHash = hashApiToken(trimmed)
        val all = readAllLocalApiTokens()
        val matched = all.find {
            MessageDigest.isEqual(it.tokenHash.toByteArray(Charsets.UTF_8), targetHash.toByteArray(Charsets.UTF_8))
        } ?: return null
        val stamped = matched.copy(lastUsedAt = nowIsoUtc())
        context.dataStore.edit { prefs ->
            val current = try {
                prefs[LOCAL_API_TOKENS_KEY]?.let { tokenJson.decodeFromString<List<LocalApiToken>>(it) } ?: emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            val updated = current.map { if (it.id == matched.id) stamped else it }
            prefs[LOCAL_API_TOKENS_KEY] = tokenJson.encodeToString(updated)
        }
        return stamped
    }
}
