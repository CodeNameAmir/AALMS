package com.example.myapplication.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.myapplication.data.DatabaseManager
import com.example.myapplication.data.UserLoginOutcome
import com.example.myapplication.data.UserManager
import com.example.myapplication.data.model.CloudAuthPolicy
import com.example.myapplication.data.model.CloudProvider
import com.example.myapplication.data.model.CloudProviderConfig
import com.example.myapplication.data.model.DatabaseMode
import com.example.myapplication.data.supabase.SupabaseResendOtpResult
import com.example.myapplication.data.supabase.SupabaseSignupResult
import com.example.myapplication.data.supabase.SupabaseVerifyEmailResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class AuthScreenStep {
    SIGN_IN,
    SIGN_UP,
    VERIFY_EMAIL
}

/**
 * Holds temporary signup/login credentials strictly in memory for one-shot auto-login
 * after email OTP verification. Every consume/clear path wipes both email and password.
 */
internal class PendingAutoLoginBuffer {
    private var email: String? = null
    private var password: String? = null

    fun store(email: String?, passwordPlain: String) {
        this.email = email?.trim()?.takeIf { it.isNotEmpty() }
        this.password = passwordPlain.takeIf { it.isNotEmpty() }
    }

    fun consumeForEmail(targetEmail: String): String? {
        val cleanTarget = targetEmail.trim()
        val storedEmail = email
        val storedPassword = password
        clear()
        if (storedPassword.isNullOrEmpty()) return null
        val matches = storedEmail.isNullOrBlank() || storedEmail.equals(cleanTarget, ignoreCase = true)
        return if (matches) storedPassword else null
    }

    fun hasPassword(): Boolean = !password.isNullOrEmpty()

    fun clear() {
        email = null
        password = null
    }
}

class AuthViewModel(
    private val userManager: UserManager,
    private val databaseManager: DatabaseManager
) : ViewModel() {

    val loggedInUserId: StateFlow<String?> =
        userManager.loggedInUserId.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val databaseMode: StateFlow<DatabaseMode> =
        userManager.databaseMode.stateIn(viewModelScope, SharingStarted.Eagerly, DatabaseMode.LOCAL)

    val cloudProvider: StateFlow<CloudProvider> =
        userManager.cloudProvider.stateIn(viewModelScope, SharingStarted.Eagerly, CloudProvider.DEFAULT)

    val cloudProviderOverrides: StateFlow<Map<CloudProvider, CloudProviderConfig>> =
        userManager.cloudProviderOverrides.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val cloudProviderConfigs: StateFlow<Map<CloudProvider, CloudProviderConfig>> =
        userManager.cloudProviderConfigs.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val serverPort: StateFlow<Int> =
        userManager.serverPort.stateIn(viewModelScope, SharingStarted.Eagerly, UserManager.DEFAULT_SERVER_PORT)

    private val _hasLocalUsers = MutableStateFlow(true)
    val hasLocalUsers: StateFlow<Boolean> = _hasLocalUsers.asStateFlow()

    private val _authStep = MutableStateFlow(AuthScreenStep.SIGN_IN)
    val authStep: StateFlow<AuthScreenStep> = _authStep.asStateFlow()

    private val _pendingVerificationEmail = MutableStateFlow("")
    val pendingVerificationEmail: StateFlow<String> = _pendingVerificationEmail.asStateFlow()

    private val _loginPrefillIdentifier = MutableStateFlow("")
    val loginPrefillIdentifier: StateFlow<String> = _loginPrefillIdentifier.asStateFlow()

    private val _emailNotVerifiedBanner = MutableStateFlow(false)
    val emailNotVerifiedBanner: StateFlow<Boolean> = _emailNotVerifiedBanner.asStateFlow()

    private val _unverifiedEmailHint = MutableStateFlow("")
    val unverifiedEmailHint: StateFlow<String> = _unverifiedEmailHint.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _resendingOtp = MutableStateFlow(false)
    val resendingOtp: StateFlow<Boolean> = _resendingOtp.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _infoMessage = MutableStateFlow<String?>(null)
    val infoMessage: StateFlow<String?> = _infoMessage.asStateFlow()

    private val _successMessage = MutableStateFlow<String?>(null)
    val successMessage: StateFlow<String?> = _successMessage.asStateFlow()

    private val _signupTurnstileResetTrigger = MutableStateFlow(0)
    val signupTurnstileResetTrigger: StateFlow<Int> = _signupTurnstileResetTrigger.asStateFlow()

    private val _resendTurnstileResetTrigger = MutableStateFlow(0)
    val resendTurnstileResetTrigger: StateFlow<Int> = _resendTurnstileResetTrigger.asStateFlow()

    private val _resendCooldownSeconds = MutableStateFlow(0)
    val resendCooldownSeconds: StateFlow<Int> = _resendCooldownSeconds.asStateFlow()

    private var cooldownJob: Job? = null
    private val pendingAutoLogin = PendingAutoLoginBuffer()

    init {
        refreshLocalUsersState()
        viewModelScope.launch {
            userManager.validateSessionOnStartup()
        }
    }

    fun refreshLocalUsersState() {
        viewModelScope.launch {
            _hasLocalUsers.value = userManager.hasAnyLocalUsers()
        }
    }

    fun selectAuthMode(mode: DatabaseMode, provider: CloudProvider? = null) {
        viewModelScope.launch {
            clearMessages()
            clearPendingAutoLogin()
            _emailNotVerifiedBanner.value = false
            _unverifiedEmailHint.value = ""
            _pendingVerificationEmail.value = ""
            _loginPrefillIdentifier.value = ""
            _authStep.value = AuthScreenStep.SIGN_IN

            val targetProvider = provider ?: cloudProvider.value
            if (mode == DatabaseMode.LOCAL) {
                if (mode != databaseMode.value) {
                    userManager.setDatabaseMode(DatabaseMode.LOCAL)
                }
                _hasLocalUsers.value = userManager.hasAnyLocalUsers()
            } else if (provider != null && (provider != cloudProvider.value || mode != databaseMode.value)) {
                userManager.switchToCloudProvider(targetProvider)
            } else if (mode != databaseMode.value) {
                userManager.setDatabaseMode(DatabaseMode.SUPABASE)
            }
            _error.value = if (mode == DatabaseMode.SUPABASE && !userManager.isInternetAvailable()) {
                "No internet connection. Cannot reach ${targetProvider.shortLabel} server."
            } else {
                null
            }
        }
    }

    fun setDatabaseMode(mode: DatabaseMode) {
        selectAuthMode(mode, null)
    }

    fun setCloudProvider(provider: CloudProvider) {
        selectAuthMode(DatabaseMode.SUPABASE, provider)
    }

    fun saveCloudProviderConfig(
        provider: CloudProvider,
        url: String,
        anonKey: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        viewModelScope.launch {
            val (ok, err) = userManager.saveCloudProviderConfig(provider, url, anonKey)
            onResult(ok, err)
        }
    }

    fun navigateToSignIn(prefillIdentifier: String? = null, keepMessages: Boolean = false) {
        if (!keepMessages) clearMessages()
        clearPendingAutoLogin()
        _emailNotVerifiedBanner.value = false
        if (prefillIdentifier != null) {
            _loginPrefillIdentifier.value = prefillIdentifier
        }
        _authStep.value = AuthScreenStep.SIGN_IN
    }

    fun navigateToSignUp() {
        clearMessages()
        clearPendingAutoLogin()
        _emailNotVerifiedBanner.value = false
        _authStep.value = AuthScreenStep.SIGN_UP
    }

    fun navigateToVerifyEmail(
        prefillEmail: String = "",
        keepMessages: Boolean = false,
        preserveAutoLogin: Boolean = false
    ) {
        if (!keepMessages) clearMessages()
        if (!preserveAutoLogin) {
            clearPendingAutoLogin()
        }
        _emailNotVerifiedBanner.value = false
        val candidate = prefillEmail.trim()
        if (candidate.isNotBlank()) {
            _pendingVerificationEmail.value = candidate
        }
        _authStep.value = AuthScreenStep.VERIFY_EMAIL
    }

    fun consumeLoginPrefillIdentifier(): String {
        val value = _loginPrefillIdentifier.value
        _loginPrefillIdentifier.value = ""
        return value
    }

    fun clearPendingAutoLogin() {
        pendingAutoLogin.clear()
    }

    internal fun hasPendingAutoLoginPassword(): Boolean = pendingAutoLogin.hasPassword()

    fun clearError() {
        _error.value = null
        _emailNotVerifiedBanner.value = false
    }

    fun clearMessages() {
        _error.value = null
        _infoMessage.value = null
        _successMessage.value = null
        _emailNotVerifiedBanner.value = false
    }

    fun login(username: String, passwordPlain: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _loading.value = true
            clearMessages()
            try {
                if (databaseMode.value == DatabaseMode.SUPABASE && !userManager.isInternetAvailable()) {
                    _error.value = "No internet connection. Cannot reach ${cloudProvider.value.shortLabel} server."
                    return@launch
                }
                when (val outcome = userManager.loginWithResult(username.trim(), passwordPlain)) {
                    is UserLoginOutcome.Success -> {
                        clearPendingAutoLogin()
                        _authStep.value = AuthScreenStep.SIGN_IN
                        onSuccess()
                    }
                    is UserLoginOutcome.EmailNotVerified -> {
                        _error.value = outcome.message
                        _emailNotVerifiedBanner.value = true
                        _unverifiedEmailHint.value = outcome.prefillEmail ?: ""
                        pendingAutoLogin.store(outcome.prefillEmail, passwordPlain)
                    }
                    is UserLoginOutcome.Failure -> {
                        clearPendingAutoLogin()
                        _error.value = outcome.message
                        _emailNotVerifiedBanner.value = false
                    }
                }
            } catch (e: Exception) {
                _error.value = "Error: ${e.localizedMessage ?: "Unknown error"}"
            } finally {
                _loading.value = false
            }
        }
    }

    fun register(username: String, passwordPlain: String, onRegistered: () -> Unit) {
        viewModelScope.launch {
            _loading.value = true
            clearMessages()
            try {
                if (databaseMode.value == DatabaseMode.SUPABASE && !userManager.isInternetAvailable()) {
                    _error.value = "No internet connection. Cannot reach ${cloudProvider.value.shortLabel} server."
                    return@launch
                }
                val (success, msg) = userManager.register(username.trim(), passwordPlain)
                _hasLocalUsers.value = userManager.hasAnyLocalUsers()
                if (success) {
                    _authStep.value = AuthScreenStep.SIGN_IN
                    onRegistered()
                } else {
                    _error.value = msg ?: "Failed to create account"
                }
            } catch (e: Exception) {
                _error.value = "Error: ${e.localizedMessage ?: "Unknown error"}"
            } finally {
                _loading.value = false
            }
        }
    }

    fun registerLocal(username: String, passwordPlain: String, onRegistered: () -> Unit) =
        register(username, passwordPlain, onRegistered)

    fun signupSupabase(
        email: String,
        username: String,
        passwordPlain: String,
        turnstileToken: String,
        onVerificationPending: (String) -> Unit
    ) {
        viewModelScope.launch {
            _loading.value = true
            clearMessages()
            try {
                val provider = cloudProvider.value
                if (!userManager.isInternetAvailable()) {
                    _error.value = "No internet connection. Cannot reach ${provider.shortLabel} server."
                    return@launch
                }
                when (val result = userManager.signupSupabase(email, username, passwordPlain, turnstileToken)) {
                    is SupabaseSignupResult.VerificationPending -> {
                        pendingAutoLogin.store(result.email, passwordPlain)
                        _pendingVerificationEmail.value = result.email
                        if (result.isDeliveryFailure) {
                            _infoMessage.value = result.message
                        } else {
                            _successMessage.value = result.message
                        }
                        _authStep.value = AuthScreenStep.VERIFY_EMAIL
                        onVerificationPending(result.email)
                    }
                    is SupabaseSignupResult.Failure -> {
                        _error.value = result.message
                    }
                }
            } catch (e: Exception) {
                _error.value = "Error: ${e.localizedMessage ?: "Unknown error"}"
            } finally {
                _signupTurnstileResetTrigger.value += 1
                _loading.value = false
            }
        }
    }

    fun verifyEmailOtp(
        email: String,
        code: String,
        onVerified: (String) -> Unit,
        onAutoLoginSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _loading.value = true
            clearMessages()
            try {
                val provider = cloudProvider.value
                if (!userManager.isInternetAvailable()) {
                    _error.value = "No internet connection. Cannot reach ${provider.shortLabel} server."
                    return@launch
                }
                when (val result = userManager.verifySupabaseEmail(email, code)) {
                    is SupabaseVerifyEmailResult.Success -> {
                        val cleanEmail = email.trim()
                        val storedPassword = pendingAutoLogin.consumeForEmail(cleanEmail)

                        if (storedPassword != null) {
                            when (val loginOutcome = userManager.loginWithResult(cleanEmail, storedPassword)) {
                                is UserLoginOutcome.Success -> {
                                    _pendingVerificationEmail.value = ""
                                    _authStep.value = AuthScreenStep.SIGN_IN
                                    onAutoLoginSuccess()
                                    return@launch
                                }
                                is UserLoginOutcome.EmailNotVerified -> {
                                    _successMessage.value = result.message
                                    _error.value = loginOutcome.message
                                }
                                is UserLoginOutcome.Failure -> {
                                    _successMessage.value = result.message
                                    _error.value = loginOutcome.message
                                }
                            }
                        } else {
                            _successMessage.value = result.message
                        }

                        _loginPrefillIdentifier.value = cleanEmail
                        _pendingVerificationEmail.value = ""
                        _authStep.value = AuthScreenStep.SIGN_IN
                        onVerified(cleanEmail)
                    }
                    is SupabaseVerifyEmailResult.Failure -> {
                        _error.value = result.message
                    }
                }
            } catch (e: Exception) {
                clearPendingAutoLogin()
                _error.value = "Error: ${e.localizedMessage ?: "Unknown error"}"
            } finally {
                _loading.value = false
            }
        }
    }

    fun resendVerificationOtp(
        email: String,
        turnstileToken: String,
        onAttemptCompleted: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _resendingOtp.value = true
            clearMessages()
            try {
                val provider = cloudProvider.value
                if (!userManager.isInternetAvailable()) {
                    _error.value = "No internet connection. Cannot reach ${provider.shortLabel} server."
                    return@launch
                }
                when (val result = userManager.resendSupabaseOtp(email, turnstileToken)) {
                    is SupabaseResendOtpResult.Success -> {
                        _successMessage.value = result.message
                        startResendCooldown(60)
                    }
                    is SupabaseResendOtpResult.Failure -> {
                        _error.value = result.message
                    }
                }
            } catch (e: Exception) {
                _error.value = "Error: ${e.localizedMessage ?: "Unknown error"}"
            } finally {
                _resendTurnstileResetTrigger.value += 1
                _resendingOtp.value = false
                onAttemptCompleted()
            }
        }
    }

    private fun startResendCooldown(seconds: Int) {
        cooldownJob?.cancel()
        cooldownJob = viewModelScope.launch {
            var remaining = seconds
            _resendCooldownSeconds.value = remaining
            while (remaining > 0) {
                delay(1_000L)
                remaining -= 1
                _resendCooldownSeconds.value = remaining
            }
        }
    }

    fun bootstrapLocalAdmin(username: String, passwordPlain: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _loading.value = true
            clearMessages()
            try {
                val (success, msg) = userManager.bootstrapLocalAdmin(passwordPlain, username)
                _hasLocalUsers.value = userManager.hasAnyLocalUsers()
                if (success) onSuccess()
                else _error.value = msg ?: "Public registration is closed."
            } catch (e: Exception) {
                _error.value = "Error: ${e.localizedMessage ?: "Unknown error"}"
            } finally {
                _loading.value = false
            }
        }
    }

    override fun onCleared() {
        cooldownJob?.cancel()
        clearPendingAutoLogin()
        super.onCleared()
    }
}

class AuthViewModelFactory(
    private val userManager: UserManager,
    private val databaseManager: DatabaseManager
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(AuthViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return AuthViewModel(userManager, databaseManager) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
