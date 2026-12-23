package com.example.myapplication.ui.logs

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.myapplication.data.LogRepository
import com.example.myapplication.data.LogWithCategory
import com.example.myapplication.data.UserManager
import com.example.myapplication.data.model.Category
import com.example.myapplication.data.model.CloudProvider
import com.example.myapplication.data.model.CloudProviderConfig
import com.example.myapplication.data.model.DatabaseMode
import com.example.myapplication.data.model.LogAttachment
import com.example.myapplication.data.model.LogEntry
import com.example.myapplication.data.model.Tag
import com.example.myapplication.data.supabase.SupabaseConnectionStatus
import com.example.myapplication.util.FileUtils
import com.example.myapplication.util.ImportExportUtils
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UiToast(
    val message: String,
    val isError: Boolean = false,
    val id: Long = System.nanoTime()
)

sealed interface LogsUiState {
    data object Loading : LogsUiState
    data class Ready(val logs: List<LogWithCategory>) : LogsUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
class LogViewModel(
    private val repository: LogRepository,
    private val userManager: UserManager
) : ViewModel() {

    private val _userId = userManager.loggedInUserId.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val userId: StateFlow<String?> = _userId

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery

    private val _selectedTagId = MutableStateFlow("")
    val selectedTagId: StateFlow<String> = _selectedTagId

    private val _selectedCategoryId = MutableStateFlow("")
    val selectedCategoryId: StateFlow<String> = _selectedCategoryId

    private val _filterPinned = MutableStateFlow(false)
    val filterPinned: StateFlow<Boolean> = _filterPinned

    private val _filterHasFile = MutableStateFlow(false)
    val filterHasFile: StateFlow<Boolean> = _filterHasFile

    @Volatile
    private var loadedSourceKey: Triple<String, DatabaseMode, CloudProvider>? = null

    val allCategories: StateFlow<List<Category>> = _userId.flatMapLatest { id ->
        if (!id.isNullOrBlank()) repository.getAllCategories(id) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allTags: StateFlow<List<Tag>> = _userId.flatMapLatest { id ->
        if (!id.isNullOrBlank()) repository.getAllTags(id) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val tagUsageCounts: StateFlow<Map<String, Int>> = _userId.flatMapLatest { id ->
        if (!id.isNullOrBlank()) {
            repository.getLogCountsByTag(id).map { list ->
                list.associate { it.tagId to it.count }
            }
        } else {
            flowOf(emptyMap())
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val logsUiState: StateFlow<LogsUiState> = combine(
        userManager.loggedInUserId,
        userManager.databaseMode,
        userManager.cloudProvider,
        _searchQuery,
        _selectedTagId,
        _selectedCategoryId,
        _filterPinned,
        _filterHasFile
    ) { args: Array<Any?> ->
        val id = args[0] as? String
        val mode = args[1] as DatabaseMode
        val provider = args[2] as CloudProvider
        val query = args[3] as String
        val tagId = args[4] as String
        val categoryId = args[5] as String
        val pinned = args[6] as Boolean
        val hasFile = args[7] as Boolean

        if (id.isNullOrBlank()) null else FilterData(id, mode, provider, query, tagId, categoryId, pinned, hasFile)
    }.flatMapLatest { data ->
        if (data == null) {
            flowOf(LogsUiState.Loading)
        } else {
            val sourceKey = Triple(data.userId, data.mode, data.provider)
            val sourceFlow = repository.getFilteredLogsForMode(
                mode = data.mode,
                userId = data.userId,
                search = data.query,
                tagId = data.tagId,
                categoryId = data.categoryId,
                pinned = data.pinned,
                hasFile = data.hasFile
            ).map<List<LogWithCategory>, LogsUiState> { list ->
                loadedSourceKey = sourceKey
                LogsUiState.Ready(list)
            }
            if (loadedSourceKey != sourceKey) {
                sourceFlow.onStart { emit(LogsUiState.Loading) }
            } else {
                sourceFlow
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LogsUiState.Loading)

    val filteredLogs: StateFlow<List<LogWithCategory>> = logsUiState
        .map { state -> (state as? LogsUiState.Ready)?.logs ?: emptyList() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private data class FilterData(
        val userId: String,
        val mode: DatabaseMode,
        val provider: CloudProvider,
        val query: String,
        val tagId: String,
        val categoryId: String,
        val pinned: Boolean,
        val hasFile: Boolean
    )

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
    }

    fun onTagSelected(tagId: String) {
        _selectedTagId.value = tagId
    }

    fun onCategorySelected(categoryId: String) {
        _selectedCategoryId.value = categoryId
    }

    fun onFilterPinnedChanged(pinned: Boolean) {
        _filterPinned.value = pinned
    }

    fun onFilterHasFileChanged(hasFile: Boolean) {
        _filterHasFile.value = hasFile
    }

    val databaseMode: StateFlow<DatabaseMode> = userManager.databaseMode.stateIn(
        viewModelScope, SharingStarted.Eagerly, DatabaseMode.LOCAL
    )

    val cloudProvider: StateFlow<CloudProvider> = userManager.cloudProvider.stateIn(
        viewModelScope, SharingStarted.Eagerly, CloudProvider.DEFAULT
    )

    val cloudProviderOverrides: StateFlow<Map<CloudProvider, CloudProviderConfig>> =
        userManager.cloudProviderOverrides.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val cloudProviderConfigs: StateFlow<Map<CloudProvider, CloudProviderConfig>> =
        userManager.cloudProviderConfigs.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val serverPort: StateFlow<Int> = userManager.serverPort.stateIn(
        viewModelScope, SharingStarted.Eagerly, UserManager.DEFAULT_SERVER_PORT
    )

    val accentTheme: StateFlow<com.example.myapplication.ui.theme.ObsidianAccent> = userManager.accentKey
        .map { com.example.myapplication.ui.theme.ObsidianAccent.fromKey(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.example.myapplication.ui.theme.ObsidianAccent.BLUE)

    fun setAccentTheme(accent: com.example.myapplication.ui.theme.ObsidianAccent) {
        viewModelScope.launch {
            userManager.setAccentKey(accent.key)
        }
    }

    fun updateServerPort(port: Int, onSaved: (Int) -> Unit = {}) {
        viewModelScope.launch {
            val validPort = port.coerceIn(UserManager.MIN_SERVER_PORT, UserManager.MAX_SERVER_PORT)
            userManager.setServerPort(validPort)
            withContext(Dispatchers.Main) {
                onSaved(validPort)
            }
        }
    }

    val supabaseConnectionStatus: StateFlow<SupabaseConnectionStatus> = repository.supabaseConnectionStatus

    val supabaseError: StateFlow<String?> = combine(
        databaseMode,
        repository.supabaseError
    ) { mode, err ->
        if (mode == DatabaseMode.SUPABASE) err else null
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _isSwitchingDatabase = MutableStateFlow(false)
    val isSwitchingDatabase: StateFlow<Boolean> = _isSwitchingDatabase.asStateFlow()

    private val _databaseSwitchError = MutableStateFlow<String?>(null)
    val databaseSwitchError: StateFlow<String?> = _databaseSwitchError.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _toastState = MutableStateFlow<UiToast?>(null)
    val toastState: StateFlow<UiToast?> = _toastState.asStateFlow()

    fun showToast(message: String, isError: Boolean = false) {
        _toastState.value = UiToast(message = message, isError = isError)
    }

    fun dismissToast() {
        _toastState.value = null
    }

    val currentUsername: StateFlow<String?> = userManager.currentUsername.stateIn(
        viewModelScope, SharingStarted.Eagerly, null
    )

    val mustChangePassword: StateFlow<Boolean> = userManager.mustChangePassword.stateIn(
        viewModelScope, SharingStarted.Eagerly, false
    )

    val isAdmin: StateFlow<Boolean> = currentUsername
        .map { it?.equals("admin", ignoreCase = true) == true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _adminUsers = MutableStateFlow<List<com.example.myapplication.data.model.User>>(emptyList())
    val adminUsers: StateFlow<List<com.example.myapplication.data.model.User>> = _adminUsers

    fun loadAdminUsers() {
        viewModelScope.launch {
            val uid = _userId.value ?: return@launch
            _adminUsers.value = userManager.fetchUsersForAdmin(uid)
        }
    }

    fun createUserAsAdmin(
        username: String,
        passwordPlain: String,
        mustChangePassword: Boolean,
        onResult: (Boolean, String?) -> Unit
    ) {
        viewModelScope.launch {
            val uid = _userId.value ?: return@launch
            val (ok, err) = userManager.createUserAsAdmin(uid, username, passwordPlain, mustChangePassword)
            if (ok) {
                _adminUsers.value = userManager.fetchUsersForAdmin(uid)
            }
            withContext(Dispatchers.Main) {
                onResult(ok, err)
            }
        }
    }

    fun changePassword(
        currentPassword: String,
        newPassword: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        viewModelScope.launch {
            val uid = _userId.value ?: return@launch
            val (ok, err) = userManager.changePassword(uid, currentPassword, newPassword)
            withContext(Dispatchers.Main) {
                onResult(ok, err)
            }
        }
    }

    fun deleteAccount(
        currentPassword: String,
        filesDir: File? = null,
        onResult: (Boolean, String?) -> Unit
    ) {
        viewModelScope.launch {
            val uid = _userId.value ?: return@launch
            val (ok, err) = withContext(Dispatchers.IO) {
                userManager.deleteAccount(uid, currentPassword, filesDir)
            }
            if (ok) {
                loadedSourceKey = null
            }
            withContext(Dispatchers.Main) {
                onResult(ok, err)
            }
        }
    }

    fun clearDatabaseSwitchError() {
        _databaseSwitchError.value = null
    }

    fun checkSupabaseConnection() {
        viewModelScope.launch {
            repository.testSupabaseConnection()
        }
    }

    fun retrySupabaseLoad() {
        refreshLogs(manual = true)
    }

    fun refreshLogs(manual: Boolean = true) {
        viewModelScope.launch {
            val uid = _userId.value ?: return@launch
            if (manual) _isRefreshing.value = true
            try {
                if (databaseMode.value == DatabaseMode.SUPABASE) {
                    if (!repository.isInternetAvailable()) {
                        val msg = "No internet connection. Cannot reach ${cloudProvider.value.shortLabel} server."
                        repository.reportSupabaseOffline(msg)
                        if (manual) showToast(msg, isError = true)
                    } else {
                        val err = repository.refreshSupabaseNow(uid, forceEmit = manual)
                        if (err != null && manual) {
                            showToast(err, isError = true)
                        }
                    }
                } else if (manual) {
                    delay(360L)
                }
            } finally {
                if (manual) _isRefreshing.value = false
            }
        }
    }

    fun switchCloudProvider(
        provider: CloudProvider,
        onResult: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            _databaseSwitchError.value = null
            loadedSourceKey = null
            userManager.setCloudProvider(provider)
            withContext(Dispatchers.Main) {
                onResult(true, null)
            }
        }
    }

    fun saveCloudProviderConfig(
        provider: CloudProvider,
        url: String,
        anonKey: String,
        onResult: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            val (ok, err) = userManager.saveCloudProviderConfig(provider, url, anonKey)
            withContext(Dispatchers.Main) {
                onResult(ok, err)
            }
        }
    }

    fun switchDatabaseMode(
        mode: DatabaseMode,
        provider: CloudProvider? = null,
        onResult: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            if (mode == DatabaseMode.LOCAL) {
                _isSwitchingDatabase.value = true
                _databaseSwitchError.value = null
                try {
                    loadedSourceKey = null
                    repository.switchDatabaseMode(DatabaseMode.LOCAL)
                    withContext(Dispatchers.Main) { onResult(true, null) }
                } catch (e: Exception) {
                    val msg = e.localizedMessage ?: "Failed to switch to Local SQLite."
                    _databaseSwitchError.value = msg
                    withContext(Dispatchers.Main) { onResult(false, msg) }
                } finally {
                    _isSwitchingDatabase.value = false
                }
                return@launch
            }

            _isSwitchingDatabase.value = true
            _databaseSwitchError.value = null
            try {
                val targetProvider = provider ?: cloudProvider.value
                val previousMode = databaseMode.value
                val previousProvider = cloudProvider.value

                if (!userManager.isCloudProviderConfigured(targetProvider)) {
                    val msg = "${targetProvider.label} is not configured."
                    _databaseSwitchError.value = msg
                    withContext(Dispatchers.Main) { onResult(false, msg) }
                    return@launch
                }

                val hasSavedSession = userManager.hasSavedCloudSession(targetProvider)
                if (!hasSavedSession) {
                    loadedSourceKey = null
                    userManager.switchToCloudProvider(targetProvider)
                    val msg = "No active ${targetProvider.shortLabel} session. Sign in with ${targetProvider.shortLabel} to connect."
                    _databaseSwitchError.value = msg
                    withContext(Dispatchers.Main) { onResult(false, msg) }
                    return@launch
                }

                if (targetProvider != previousProvider || previousMode != DatabaseMode.SUPABASE) {
                    loadedSourceKey = null
                    userManager.switchToCloudProvider(targetProvider)
                }

                when (val status = repository.testSupabaseConnection()) {
                    is SupabaseConnectionStatus.Connected -> {
                        repository.refreshSupabaseWorkspace()
                        withContext(Dispatchers.Main) { onResult(true, null) }
                    }
                    is SupabaseConnectionStatus.NotConfigured -> {
                        _databaseSwitchError.value = status.message
                        withContext(Dispatchers.Main) { onResult(false, status.message) }
                    }
                    is SupabaseConnectionStatus.Disconnected -> {
                        _databaseSwitchError.value = status.message
                        withContext(Dispatchers.Main) { onResult(false, status.message) }
                    }
                    is SupabaseConnectionStatus.SessionRequired -> {
                        _databaseSwitchError.value = status.message
                        withContext(Dispatchers.Main) { onResult(false, status.message) }
                    }
                    else -> {
                        val msg = "Cannot connect to ${targetProvider.shortLabel} right now."
                        _databaseSwitchError.value = msg
                        withContext(Dispatchers.Main) { onResult(false, msg) }
                    }
                }
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "Failed to switch database mode."
                _databaseSwitchError.value = msg
                withContext(Dispatchers.Main) { onResult(false, msg) }
            } finally {
                _isSwitchingDatabase.value = false
            }
        }
    }

    fun syncLocalToSupabase(context: Context) {
        viewModelScope.launch {
            val userId = _userId.value ?: return@launch
            val providerLabel = cloudProvider.value.shortLabel
            try {
                val count = repository.syncLocalToSupabase(userId)
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Uploaded $count logs to $providerLabel", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Sync error: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun syncSupabaseToLocal(context: Context) {
        viewModelScope.launch {
            val userId = _userId.value ?: return@launch
            val providerLabel = cloudProvider.value.shortLabel
            try {
                val count = repository.syncSupabaseToLocal(userId)
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Downloaded $count logs from $providerLabel", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Sync error: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun clearFilters() {
        _searchQuery.value = ""
        _selectedTagId.value = ""
        _selectedCategoryId.value = ""
        _filterPinned.value = false
        _filterHasFile.value = false
    }

    fun saveLogWithTags(
        log: LogEntry,
        selectedTagIds: List<String>,
        pendingTagNames: List<String>,
        isNew: Boolean,
        attachments: List<LogAttachment>? = null,
        removedFilePaths: List<String> = emptyList(),
        filesDir: File? = null
    ) = viewModelScope.launch {
        val uid = _userId.value ?: log.userId
        try {
            val resolvedIds = selectedTagIds.toMutableList()
            if (pendingTagNames.isNotEmpty()) {
                val currentTags = allTags.value
                val palette = listOf("#3b82f6", "#f59e0b", "#10b981", "#8b5cf6", "#ec4899", "#06b6d4", "#ef4444", "#64748b")
                var offset = currentTags.size
                for (rawName in pendingTagNames) {
                    val clean = rawName.trim().removePrefix("#").trim()
                    if (clean.isEmpty()) continue
                    val match = currentTags.find { it.name.equals(clean, ignoreCase = true) }
                    if (match != null) {
                        if (!resolvedIds.contains(match.id)) resolvedIds.add(match.id)
                    } else {
                        val newTag = Tag(
                            id = java.util.UUID.randomUUID().toString(),
                            userId = uid,
                            name = clean,
                            color = palette[offset % palette.size]
                        )
                        offset++
                        val createdId = repository.insertTag(newTag)
                        if (!resolvedIds.contains(createdId)) resolvedIds.add(createdId)
                    }
                }
            }
            if (isNew) {
                repository.insertLog(log, resolvedIds, attachments)
                showToast("Log added")
            } else {
                repository.updateLog(log, resolvedIds, attachments)
                if (filesDir != null && removedFilePaths.isNotEmpty() && databaseMode.value == DatabaseMode.LOCAL) {
                    withContext(Dispatchers.IO) {
                        removedFilePaths.forEach { FileUtils.deleteInternalFile(filesDir, it) }
                    }
                }
                showToast("Log updated")
            }
        } catch (e: Exception) {
            showToast(
                repository.formatSupabaseError(e, if (isNew) "lb_create_log" else "lb_update_log"),
                isError = true
            )
        }
    }

    fun insertLog(log: LogEntry, tagIds: List<String> = emptyList()) = viewModelScope.launch {
        try {
            repository.insertLog(log, tagIds)
            showToast("Log added")
        } catch (e: Exception) {
            showToast(repository.formatSupabaseError(e, "lb_create_log"), isError = true)
        }
    }

    fun updateLog(log: LogEntry, tagIds: List<String>? = null) = viewModelScope.launch {
        try {
            repository.updateLog(log, tagIds)
            showToast("Log updated")
        } catch (e: Exception) {
            showToast(repository.formatSupabaseError(e, "lb_update_log"), isError = true)
        }
    }

    fun deleteLog(log: LogEntry, filesDir: File? = null) = viewModelScope.launch {
        try {
            repository.deleteLog(log, filesDir)
            showToast("Log deleted")
        } catch (e: Exception) {
            showToast(repository.formatSupabaseError(e, "lb_delete_log"), isError = true)
        }
    }

    fun togglePin(id: String) = viewModelScope.launch {
        try {
            repository.togglePin(id)
        } catch (e: Exception) {
            showToast(repository.formatSupabaseError(e, "lb_toggle_pin"), isError = true)
        }
    }

    fun insertCategory(category: Category) = viewModelScope.launch {
        val uid = _userId.value ?: return@launch
        try {
            repository.insertCategory(category.copy(userId = uid))
            showToast("Category added")
        } catch (e: Exception) {
            showToast(repository.formatSupabaseError(e, "lb_create_category"), isError = true)
        }
    }

    fun deleteCategory(category: Category) = viewModelScope.launch {
        try {
            repository.deleteCategory(category)
            showToast("Category deleted")
        } catch (e: Exception) {
            showToast(repository.formatSupabaseError(e, "lb_delete_category"), isError = true)
        }
    }

    fun insertTag(tag: Tag, silent: Boolean = false, onCreated: (String) -> Unit = {}) = viewModelScope.launch {
        val uid = _userId.value ?: return@launch
        try {
            val id = repository.insertTag(tag.copy(userId = uid))
            withContext(Dispatchers.Main) {
                onCreated(id)
            }
            if (!silent) {
                showToast("Tag added")
            }
        } catch (e: Exception) {
            showToast(repository.formatSupabaseError(e, "lb_create_or_get_tag"), isError = true)
        }
    }

    fun deleteTag(tag: Tag) = viewModelScope.launch {
        try {
            repository.deleteTag(tag)
            if (_selectedTagId.value == tag.id) {
                _selectedTagId.value = ""
            }
            showToast("Tag deleted")
        } catch (e: Exception) {
            showToast(repository.formatSupabaseError(e, "lb_delete_tag"), isError = true)
        }
    }

    fun logout() = viewModelScope.launch {
        loadedSourceKey = null
        userManager.logout()
    }

    fun bulkSetPinned(
        logs: List<LogWithCategory>,
        pinned: Boolean,
        onComplete: () -> Unit = {}
    ) = viewModelScope.launch {
        try {
            val changed = withContext(Dispatchers.IO) {
                repository.bulkSetPinned(logs, pinned)
            }
            val msg = if (changed == 0) {
                if (pinned) "Selected logs already pinned" else "Selected logs already unpinned"
            } else {
                if (pinned) "Pinned $changed log${if (changed == 1) "" else "s"}"
                else "Unpinned $changed log${if (changed == 1) "" else "s"}"
            }
            showToast(msg)
            onComplete()
        } catch (e: Exception) {
            showToast(repository.formatSupabaseError(e, "lb_update_log"), isError = true)
        }
    }

    fun bulkSetCategory(
        logs: List<LogWithCategory>,
        categoryId: String?,
        categoryLabel: String,
        onComplete: () -> Unit = {}
    ) = viewModelScope.launch {
        try {
            val changed = withContext(Dispatchers.IO) {
                repository.bulkSetCategory(logs, categoryId)
            }
            showToast(
                if (changed == 0) "Category unchanged"
                else "Moved $changed log${if (changed == 1) "" else "s"} to $categoryLabel"
            )
            onComplete()
        } catch (e: Exception) {
            showToast(repository.formatSupabaseError(e, "lb_update_log"), isError = true)
        }
    }

    fun bulkModifyTag(
        logs: List<LogWithCategory>,
        tagId: String?,
        pendingTagName: String?,
        add: Boolean,
        onComplete: () -> Unit = {}
    ) = viewModelScope.launch {
        val uid = _userId.value ?: return@launch
        try {
            val resolvedTag = withContext(Dispatchers.IO) {
                if (!tagId.isNullOrBlank()) {
                    allTags.value.find { it.id == tagId }
                } else {
                    val clean = pendingTagName?.trim()?.removePrefix("#")?.trim().orEmpty()
                    if (clean.isEmpty()) null
                    else {
                        val existing = allTags.value.find { it.name.equals(clean, ignoreCase = true) }
                        if (existing != null) existing
                        else {
                            val palette = listOf("#3b82f6", "#f59e0b", "#10b981", "#8b5cf6", "#ec4899", "#06b6d4", "#ef4444", "#64748b")
                            val newTag = Tag(
                                id = java.util.UUID.randomUUID().toString(),
                                userId = uid,
                                name = clean,
                                color = palette[allTags.value.size % palette.size]
                            )
                            val createdId = repository.insertTag(newTag)
                            newTag.copy(id = createdId)
                        }
                    }
                }
            } ?: return@launch

            val changed = withContext(Dispatchers.IO) {
                repository.bulkModifyTag(logs, resolvedTag.id, add)
            }
            showToast(
                if (changed == 0) {
                    if (add) "All selected logs already have #${resolvedTag.name}"
                    else "None of the selected logs have #${resolvedTag.name}"
                } else {
                    if (add) "Added #${resolvedTag.name} to $changed log${if (changed == 1) "" else "s"}"
                    else "Removed #${resolvedTag.name} from $changed log${if (changed == 1) "" else "s"}"
                }
            )
            onComplete()
        } catch (e: Exception) {
            showToast(repository.formatSupabaseError(e, "lb_update_log"), isError = true)
        }
    }

    fun bulkDeleteLogs(
        logs: List<LogWithCategory>,
        filesDir: File? = null,
        onComplete: () -> Unit = {}
    ) = viewModelScope.launch {
        try {
            val deleted = withContext(Dispatchers.IO) {
                repository.bulkDeleteLogs(logs, filesDir)
            }
            showToast("Deleted $deleted log${if (deleted == 1) "" else "s"}")
            onComplete()
        } catch (e: Exception) {
            showToast(repository.formatSupabaseError(e, "lb_delete_log"), isError = true)
        }
    }

    fun formatLogsAsJson(logs: List<LogWithCategory>): String {
        val external = with(ImportExportUtils) { logs.map { it.toExternal() } }
        return ImportExportUtils.gson.toJson(external)
    }

    fun exportLogs(
        context: Context,
        uri: Uri,
        format: String,
        subsetLogs: List<LogWithCategory>? = null
    ) {
        viewModelScope.launch {
            try {
                val uid = _userId.value ?: userManager.loggedInUserId.first()
                if (uid.isNullOrBlank()) {
                    showToast("Cannot export: not signed in", isError = true)
                    Toast.makeText(context, "Cannot export: not signed in", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val logs = withContext(Dispatchers.IO) {
                    subsetLogs ?: repository.getLogsForExport(uid)
                }
                withContext(Dispatchers.IO) {
                    if (format == "json") {
                        ImportExportUtils.exportToJson(context, uri, logs)
                    } else {
                        ImportExportUtils.exportToCsv(context, uri, logs)
                    }
                }
                val msg = if (logs.isEmpty()) "Exported 0 logs" else "Exported ${logs.size} log${if (logs.size == 1) "" else "s"}"
                showToast(msg)
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                val errMsg = "Export failed: ${e.localizedMessage ?: "unknown error"}"
                showToast(errMsg, isError = true)
                Toast.makeText(context, errMsg, Toast.LENGTH_LONG).show()
            }
        }
    }

    fun importLogs(context: Context, uri: Uri, format: String = "json") {
        viewModelScope.launch {
            try {
                val userId = _userId.value ?: userManager.loggedInUserId.first()
                if (userId.isNullOrBlank()) {
                    Toast.makeText(context, "Cannot import: not signed in", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val imported = withContext(Dispatchers.IO) {
                    if (format == "json") {
                        ImportExportUtils.importFromJson(context, uri)
                    } else {
                        ImportExportUtils.importFromCsv(context, uri)
                    }
                }
                if (imported == null) {
                    showToast("Could not parse import file", isError = true)
                    Toast.makeText(context, "Could not parse import file", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                if (imported.isEmpty()) {
                    showToast("No logs found in file", isError = true)
                    Toast.makeText(context, "No logs found in file", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                val mode = userManager.databaseMode.first()
                val result = withContext(Dispatchers.IO) {
                    repository.importLogsForMode(
                        userId = userId,
                        entries = imported,
                        mode = mode,
                        fallbackToGeneralCategory = true
                    )
                }
                val msg = when {
                    result.imported > 0 && result.skipped > 0 ->
                        "Imported ${result.imported} log${if (result.imported == 1) "" else "s"} (${result.skipped} duplicate${if (result.skipped == 1) "" else "s"} skipped)"
                    result.imported == 0 && result.skipped > 0 ->
                        "No new logs imported (${result.skipped} duplicate${if (result.skipped == 1) "" else "s"} skipped)"
                    else ->
                        "Imported ${result.imported} log${if (result.imported == 1) "" else "s"}"
                }
                showToast(msg, isError = result.imported == 0 && result.failed > 0)
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                val errMsg = "Import failed: ${e.localizedMessage ?: "unknown error"}"
                showToast(errMsg, isError = true)
                Toast.makeText(context, errMsg, Toast.LENGTH_LONG).show()
            }
        }
    }
}

class LogViewModelFactory(
    private val repository: LogRepository,
    private val userManager: UserManager
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(LogViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return LogViewModel(repository, userManager) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
