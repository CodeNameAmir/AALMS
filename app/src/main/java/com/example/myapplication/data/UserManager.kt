package com.example.myapplication.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.myapplication.data.model.Category
import com.example.myapplication.data.model.DatabaseMode
import com.example.myapplication.data.model.Tag
import com.example.myapplication.data.model.User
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
import com.example.myapplication.util.TokenDecryptResult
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
    private val SUPABASE_USER_ID_KEY = stringPreferencesKey("supabase_user_id")
    private val SUPABASE_USERNAME_KEY = stringPreferencesKey("supabase_username")
    private val DATABASE_MODE_KEY = stringPreferencesKey("database_mode")
    private val MUST_CHANGE_PASSWORD_KEY = booleanPreferencesKey("must_change_password")
    private val SUPABASE_TOKEN_KEY = stringPreferencesKey("supabase_token")
    private val SERVER_PORT_KEY = intPreferencesKey("server_port")
    private val ACCENT_KEY = stringPreferencesKey("obsidian_accent")
    private val LOCAL_API_TOKENS_KEY = stringPreferencesKey("local_api_tokens")
    private val tokenJson = Json { ignoreUnknownKeys = true }

    companion object {
        const val DEFAULT_SERVER_PORT = 8080
        const val MIN_SERVER_PORT = 1024
        const val MAX_SERVER_PORT = 65535
    }

    init {
        supabaseLogService.setTokenProvider {
            readDecryptedSupabaseToken()
        }
        supabaseLogService.setTokenUpdatedListener { newToken ->
            val encrypted = encryptTokenForStorage(newToken)
            context.dataStore.edit { prefs ->
                if (encrypted != null) {
                    prefs[SUPABASE_TOKEN_KEY] = encrypted
                } else {
                    prefs.remove(SUPABASE_TOKEN_KEY)
                }
                prefs[MUST_CHANGE_PASSWORD_KEY] = false
            }
        }
        supabaseLogService.setNetworkAvailabilityProvider {
            isInternetAvailable()
        }
        supabaseLogService.setSessionExpiredListener {
            context.dataStore.edit { prefs ->
                prefs.remove(USER_ID_KEY)
                prefs.remove(USERNAME_KEY)
                prefs.remove(MUST_CHANGE_PASSWORD_KEY)
                prefs.remove(SUPABASE_TOKEN_KEY)
                prefs.remove(SUPABASE_USER_ID_KEY)
                prefs.remove(SUPABASE_USERNAME_KEY)
                prefs.remove(LOCAL_USER_ID_KEY)
                prefs.remove(LOCAL_USERNAME_KEY)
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

    val loggedInUserId: Flow<String?> = context.dataStore.data.map { prefs ->
        val sessionId = prefs[USER_ID_KEY]
        if (sessionId.isNullOrBlank()) return@map null
        when (parseMode(prefs[DATABASE_MODE_KEY])) {
            DatabaseMode.SUPABASE -> prefs[SUPABASE_USER_ID_KEY] ?: sessionId
            DatabaseMode.LOCAL -> prefs[LOCAL_USER_ID_KEY] ?: sessionId
        }
    }

    val currentUsername: Flow<String?> = context.dataStore.data.map { prefs ->
        val sessionId = prefs[USER_ID_KEY]
        if (sessionId.isNullOrBlank()) return@map null
        when (parseMode(prefs[DATABASE_MODE_KEY])) {
            DatabaseMode.SUPABASE -> prefs[SUPABASE_USERNAME_KEY] ?: prefs[USERNAME_KEY]
            DatabaseMode.LOCAL -> prefs[LOCAL_USERNAME_KEY] ?: prefs[USERNAME_KEY]
        }
    }

    val mustChangePassword: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[MUST_CHANGE_PASSWORD_KEY] ?: false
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

    private fun encryptTokenForStorage(rawToken: String): String? {
        if (rawToken.isBlank()) return null
        return try {
            tokenCipher.encrypt(rawToken)
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun readDecryptedSupabaseToken(): String? {
        val stored = context.dataStore.data.first()[SUPABASE_TOKEN_KEY]?.takeIf { it.isNotBlank() }
            ?: return null
        return when (val result = tokenCipher.decrypt(stored)) {
            is TokenDecryptResult.Encrypted -> result.plaintext.takeIf { it.isNotBlank() }
            is TokenDecryptResult.LegacyPlaintext -> {
                val plaintext = result.plaintext.takeIf { it.isNotBlank() } ?: return null
                // Seamlessly migrate legacy plaintext tokens to Android Keystore AES-GCM storage.
                val reEncrypted = encryptTokenForStorage(plaintext)
                if (reEncrypted != null) {
                    try {
                        context.dataStore.edit { prefs ->
                            if (prefs[SUPABASE_TOKEN_KEY] == stored) {
                                prefs[SUPABASE_TOKEN_KEY] = reEncrypted
                            }
                        }
                    } catch (_: Exception) {
                        // Keep returning the decrypted legacy token for this session.
                    }
                }
                plaintext
            }
            is TokenDecryptResult.Failed -> {
                try {
                    context.dataStore.edit { prefs ->
                        prefs.remove(SUPABASE_TOKEN_KEY)
                    }
                } catch (_: Exception) {
                    // ignore
                }
                null
            }
        }
    }

    suspend fun getEffectiveLocalUserId(): String? {
        val prefs = context.dataStore.data.first()
        val storedLocalId = prefs[LOCAL_USER_ID_KEY]
        if (!storedLocalId.isNullOrBlank() && logDao.getUserById(storedLocalId) != null) {
            return storedLocalId
        }
        return resolveLocalUserId(
            preferredUsername = prefs[USERNAME_KEY],
            fallbackUserId = prefs[USER_ID_KEY]
        )
    }

    suspend fun getEffectiveSupabaseUserId(): String? {
        val prefs = context.dataStore.data.first()
        return prefs[SUPABASE_USER_ID_KEY] ?: prefs[USER_ID_KEY]
    }

    suspend fun resolveLocalUserId(
        preferredUsername: String? = null,
        fallbackUserId: String? = null
    ): String? {
        val prefs = context.dataStore.data.first()
        val storedLocalId = prefs[LOCAL_USER_ID_KEY]
        if (!storedLocalId.isNullOrBlank() && logDao.getUserById(storedLocalId) != null) {
            return storedLocalId
        }

        val allUsers = logDao.getAllUsers().first()
        val localPasswordUsers = allUsers.filter { it.passwordHash.isNotBlank() }

        if (!preferredUsername.isNullOrBlank()) {
            val matchingLocal = localPasswordUsers.find {
                it.username.equals(preferredUsername.trim(), ignoreCase = true)
            }
            if (matchingLocal != null) {
                return matchingLocal.id
            }
        }

        val primaryLogOwnerId = logDao.getPrimaryLogOwnerUserId()
        if (!primaryLogOwnerId.isNullOrBlank() && logDao.getUserById(primaryLogOwnerId) != null) {
            return primaryLogOwnerId
        }

        val firstLocalUser = localPasswordUsers.firstOrNull()
        if (firstLocalUser != null) {
            return firstLocalUser.id
        }

        return fallbackUserId
    }

    suspend fun setDatabaseMode(mode: DatabaseMode) {
        if (mode == DatabaseMode.LOCAL) {
            supabaseLogService.clearWorkspaceError()
            val prefs = context.dataStore.data.first()
            val isLoggedIn = !prefs[USER_ID_KEY].isNullOrBlank()
            if (isLoggedIn) {
                val resolvedId = resolveLocalUserId(
                    preferredUsername = prefs[USERNAME_KEY],
                    fallbackUserId = prefs[USER_ID_KEY]
                )
                if (!resolvedId.isNullOrBlank()) {
                    val resolvedUser = logDao.getUserById(resolvedId)
                    logDao.deduplicateTaxonomy(resolvedId)
                    seedLocalDefaultsIfEmpty(resolvedId)
                    context.dataStore.edit { editPrefs ->
                        editPrefs[LOCAL_USER_ID_KEY] = resolvedId
                        editPrefs[LOCAL_USERNAME_KEY] = resolvedUser?.username ?: (prefs[USERNAME_KEY] ?: "user")
                        editPrefs[DATABASE_MODE_KEY] = mode.name
                    }
                    return
                }
            }
        }
        context.dataStore.edit { prefs ->
            prefs[DATABASE_MODE_KEY] = mode.name
        }
    }

    suspend fun hasAnyLocalUsers(): Boolean = logDao.getUserCount() > 0

    suspend fun validateSessionOnStartup() {
        val userId = loggedInUserId.first()
        if (userId.isNullOrBlank()) return
        if (databaseMode.first() != DatabaseMode.SUPABASE) return
        if (!SupabaseManager.isConfigured()) return

        if (!supabaseLogService.hasActiveSession()) {
            logout()
            return
        }

        if (!isInternetAvailable()) {
            supabaseLogService.reportOffline("No internet connection. Cannot reach Supabase server.")
            return
        }

        val remoteUser = supabaseLogService.fetchMe()
        if (remoteUser != null) {
            val byId = logDao.getUserById(remoteUser.id)
            if (byId != null) {
                logDao.updateUser(
                    remoteUser.copy(passwordHash = byId.passwordHash)
                )
            } else if (logDao.getUserByUsername(remoteUser.username) == null) {
                logDao.insertUser(remoteUser)
            }
            val currentToken = supabaseLogService.getActiveToken()
            saveSession(
                userId = remoteUser.id,
                username = remoteUser.username,
                mustChangePassword = remoteUser.mustChangePassword,
                supabaseToken = currentToken,
                mode = DatabaseMode.SUPABASE
            )
        } else if (!supabaseLogService.hasActiveSession()) {
            // Session was rejected by lb_me as expired/invalid; ensure local state is cleared.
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
                if (!SupabaseManager.isConfigured()) {
                    return UserLoginOutcome.Failure(
                        "Cloud sync is not configured in this build. Switch to Local SQLite."
                    )
                }
                return when (val result = supabaseLogService.login(cleanUsername, passwordPlain)) {
                    is SupabaseLoginResult.Success -> {
                        val remoteUser = result.user
                        val byId = logDao.getUserById(remoteUser.id)
                        val byName = logDao.getUserByUsername(remoteUser.username)
                        if (byId != null) {
                            logDao.updateUser(
                                remoteUser.copy(
                                    passwordHash = byId.passwordHash
                                )
                            )
                        } else if (byName == null) {
                            logDao.insertUser(remoteUser)
                        }
                        supabaseLogService.setSessionToken(result.sessionToken)
                        saveSession(
                            userId = remoteUser.id,
                            username = remoteUser.username,
                            mustChangePassword = remoteUser.mustChangePassword,
                            supabaseToken = result.sessionToken,
                            mode = DatabaseMode.SUPABASE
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

            val user = logDao.getUserByUsername(cleanUsername)
                ?: if (cleanUsername != cleanUsername.lowercase()) {
                    logDao.getUserByUsername(cleanUsername.lowercase())
                } else {
                    null
                }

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
        if (!SupabaseManager.isConfigured()) {
            return SupabaseSignupResult.Failure(
                "Cloud sync is not configured in this build. Switch to Local SQLite."
            )
        }
        if (!isInternetAvailable()) {
            return SupabaseSignupResult.Failure("No internet connection. Cannot reach Supabase server.")
        }
        return supabaseLogService.signupWithTurnstile(
            email = email,
            username = username,
            passwordPlain = passwordPlain,
            turnstileToken = turnstileToken
        )
    }

    suspend fun verifySupabaseEmail(
        email: String,
        code: String
    ): SupabaseVerifyEmailResult {
        if (!SupabaseManager.isConfigured()) {
            return SupabaseVerifyEmailResult.Failure(
                "Cloud sync is not configured in this build. Switch to Local SQLite."
            )
        }
        if (!isInternetAvailable()) {
            return SupabaseVerifyEmailResult.Failure("No internet connection. Cannot reach Supabase server.")
        }
        return supabaseLogService.verifyEmailOtp(email = email, code = code)
    }

    suspend fun resendSupabaseOtp(
        email: String,
        turnstileToken: String
    ): SupabaseResendOtpResult {
        if (!SupabaseManager.isConfigured()) {
            return SupabaseResendOtpResult.Failure(
                "Cloud sync is not configured in this build. Switch to Local SQLite."
            )
        }
        if (!isInternetAvailable()) {
            return SupabaseResendOtpResult.Failure("No internet connection. Cannot reach Supabase server.")
        }
        return supabaseLogService.resendVerificationOtp(email = email, turnstileToken = turnstileToken)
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

            val existing = logDao.getUserByUsername(cleanUsername)
                ?: if (cleanUsername != cleanUsername.lowercase()) {
                    logDao.getUserByUsername(cleanUsername.lowercase())
                } else {
                    null
                }
            if (existing != null) {
                return Pair(false, "Username \"$cleanUsername\" already exists.")
            }
            val newUser = User(
                username = cleanUsername,
                passwordHash = PasswordUtils.hashPassword(passwordPlain),
                mustChangePassword = false
            )
            logDao.insertUser(newUser)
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
            if (logDao.getUserCount() > 0) {
                return Pair(false, "Public registration is closed. Only an administrator can create new accounts.")
            }
            val cleanUsername = username.trim().ifBlank { "admin" }
            if (passwordPlain.length < 6) {
                return Pair(false, "Password must be at least 6 characters")
            }
            val adminUser = User(
                username = cleanUsername,
                passwordHash = PasswordUtils.hashPassword(passwordPlain),
                mustChangePassword = false
            )
            logDao.insertUser(adminUser)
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
            if (!SupabaseManager.isConfigured()) {
                return Pair(false, "Supabase is not configured.")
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
        if (logDao.getUserByUsername(cleanUsername) != null) {
            return Pair(false, "Username \"$cleanUsername\" already exists.")
        }
        val newUser = User(
            username = cleanUsername,
            passwordHash = PasswordUtils.hashPassword(passwordPlain),
            mustChangePassword = mustChangePassword
        )
        logDao.insertUser(newUser)
        seedLocalDefaultsIfEmpty(newUser.id)
        return Pair(true, null)
    }

    suspend fun fetchUsersForAdmin(actorUserId: String): List<User> {
        if (!isAdminUser(actorUserId)) return emptyList()
        return if (databaseMode.first() == DatabaseMode.SUPABASE && SupabaseManager.isConfigured()) {
            supabaseLogService.fetchUsers()
        } else {
            logDao.getAllUsers().first()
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
            if (!SupabaseManager.isConfigured()) {
                return Pair(false, "Supabase is not configured.")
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
            context.dataStore.edit { prefs ->
                result.newToken?.takeIf { it.isNotBlank() }?.let { prefs[SUPABASE_TOKEN_KEY] = it }
                prefs[MUST_CHANGE_PASSWORD_KEY] = false
            }
            return Pair(true, null)
        }

        if (newPassword.length < 6) {
            return Pair(false, "New password must be at least 6 characters.")
        }
        if (localUser == null || !PasswordUtils.checkPassword(currentPassword, localUser.passwordHash)) {
            return Pair(false, "Current password is incorrect.")
        }
        val nextHash = PasswordUtils.hashPassword(newPassword)
        logDao.updateUser(localUser.copy(passwordHash = nextHash, mustChangePassword = false))
        context.dataStore.edit { prefs ->
            prefs[MUST_CHANGE_PASSWORD_KEY] = false
        }
        return Pair(true, null)
    }

    private suspend fun saveSession(
        userId: String,
        username: String,
        mustChangePassword: Boolean,
        supabaseToken: String? = null,
        mode: DatabaseMode = DatabaseMode.LOCAL
    ) {
        context.dataStore.edit { prefs ->
            prefs[USER_ID_KEY] = userId
            prefs[USERNAME_KEY] = username
            prefs[MUST_CHANGE_PASSWORD_KEY] = mustChangePassword
            if (mode == DatabaseMode.SUPABASE || !supabaseToken.isNullOrBlank()) {
                prefs[SUPABASE_USER_ID_KEY] = userId
                prefs[SUPABASE_USERNAME_KEY] = username
                if (!supabaseToken.isNullOrBlank()) {
                    val encrypted = encryptTokenForStorage(supabaseToken)
                    if (encrypted != null) {
                        prefs[SUPABASE_TOKEN_KEY] = encrypted
                    } else {
                        prefs.remove(SUPABASE_TOKEN_KEY)
                    }
                }
            } else {
                prefs[LOCAL_USER_ID_KEY] = userId
                prefs[LOCAL_USERNAME_KEY] = username
            }
            if (!prefs.contains(DATABASE_MODE_KEY)) {
                prefs[DATABASE_MODE_KEY] = mode.name
            }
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
            if (!SupabaseManager.isConfigured()) {
                return Pair(false, "Cloud sync is not configured in this build.")
            }
            if (!isInternetAvailable()) {
                return Pair(false, "No internet connection. Cannot reach Supabase server.")
            }
            val result = supabaseLogService.deleteAccount(currentPassword)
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
            clearUserSessionPrefs(clearLocalApiTokensForUserId = null)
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
        clearUserSessionPrefs(clearLocalApiTokensForUserId = userId)
        return Pair(true, null)
    }

    private suspend fun clearUserSessionPrefs(clearLocalApiTokensForUserId: String? = null) {
        context.dataStore.edit { prefs ->
            prefs.remove(USER_ID_KEY)
            prefs.remove(USERNAME_KEY)
            prefs.remove(MUST_CHANGE_PASSWORD_KEY)
            prefs.remove(SUPABASE_TOKEN_KEY)
            prefs.remove(SUPABASE_USER_ID_KEY)
            prefs.remove(SUPABASE_USERNAME_KEY)
            prefs.remove(LOCAL_USER_ID_KEY)
            prefs.remove(LOCAL_USERNAME_KEY)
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
        supabaseLogService.logout()
        clearUserSessionPrefs()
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
