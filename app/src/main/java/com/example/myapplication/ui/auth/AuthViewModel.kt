package com.example.myapplication.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.myapplication.data.DatabaseManager
import com.example.myapplication.data.UserManager
import com.example.myapplication.data.model.DatabaseMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AuthViewModel(
    private val userManager: UserManager,
    private val databaseManager: DatabaseManager
) : ViewModel() {

    val loggedInUserId: StateFlow<String?> =
        userManager.loggedInUserId.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val databaseMode: StateFlow<DatabaseMode> =
        userManager.databaseMode.stateIn(viewModelScope, SharingStarted.Eagerly, DatabaseMode.LOCAL)

    private val _hasLocalUsers = MutableStateFlow(true)
    val hasLocalUsers: StateFlow<Boolean> = _hasLocalUsers

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private val _successMessage = MutableStateFlow<String?>(null)
    val successMessage: StateFlow<String?> = _successMessage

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

    fun setDatabaseMode(mode: DatabaseMode) {
        viewModelScope.launch {
            userManager.setDatabaseMode(mode)
            _successMessage.value = null
            _error.value = if (mode == DatabaseMode.SUPABASE && !userManager.isInternetAvailable()) {
                "No internet connection. Cannot reach Supabase server."
            } else {
                null
            }
        }
    }

    fun clearError() {
        _error.value = null
    }

    fun clearMessages() {
        _error.value = null
        _successMessage.value = null
    }

    fun login(username: String, passwordPlain: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _loading.value = true
            _error.value = null
            _successMessage.value = null
            try {
                if (databaseMode.value == DatabaseMode.SUPABASE && !userManager.isInternetAvailable()) {
                    _error.value = "No internet connection. Cannot reach Supabase server."
                    return@launch
                }
                val (success, msg) = userManager.login(username.trim(), passwordPlain)
                if (success) onSuccess()
                else _error.value = msg ?: "Invalid username or password"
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
            _error.value = null
            _successMessage.value = null
            try {
                if (databaseMode.value == DatabaseMode.SUPABASE && !userManager.isInternetAvailable()) {
                    _error.value = "No internet connection. Cannot reach Supabase server."
                    return@launch
                }
                val (success, msg) = userManager.register(username.trim(), passwordPlain)
                _hasLocalUsers.value = userManager.hasAnyLocalUsers()
                if (success) {
                    _successMessage.value = "Account created! You can now sign in."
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

    fun bootstrapLocalAdmin(username: String, passwordPlain: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _loading.value = true
            _error.value = null
            _successMessage.value = null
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
