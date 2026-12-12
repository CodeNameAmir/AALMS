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
import com.example.myapplication.data.model.DatabaseMode
import com.example.myapplication.data.model.LogEntry
import com.example.myapplication.data.model.Tag
import com.example.myapplication.data.supabase.SupabaseConnectionStatus
import com.example.myapplication.util.ImportExportUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

    val allCategories: StateFlow<List<Category>> = _userId.flatMapLatest { id ->
        if (!id.isNullOrBlank()) repository.getAllCategories(id) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allTags: StateFlow<List<Tag>> = _userId.flatMapLatest { id ->
        if (!id.isNullOrBlank()) repository.getAllTags(id) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredLogs: StateFlow<List<LogWithCategory>> = combine(
        _userId, _searchQuery, _selectedTagId, _selectedCategoryId, _filterPinned, _filterHasFile
    ) { args: Array<Any?> ->
        val id = args[0] as? String
        val query = args[1] as String
        val tagId = args[2] as String
        val categoryId = args[3] as String
        val pinned = args[4] as Boolean
        val hasFile = args[5] as Boolean

        if (id.isNullOrBlank()) null else FilterData(id, query, tagId, categoryId, pinned, hasFile)
    }.flatMapLatest { data ->
        if (data == null) flowOf(emptyList())
        else repository.getFilteredLogs(
            userId = data.userId,
            search = data.query,
            tagId = data.tagId,
            categoryId = data.categoryId,
            pinned = data.pinned,
            hasFile = data.hasFile
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private data class FilterData(
        val userId: String,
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

    fun clearDatabaseSwitchError() {
        _databaseSwitchError.value = null
    }

    fun checkSupabaseConnection() {
        viewModelScope.launch {
            repository.testSupabaseConnection()
        }
    }

    fun retrySupabaseLoad() {
        viewModelScope.launch {
            val status = repository.testSupabaseConnection()
            if (status is SupabaseConnectionStatus.Connected) {
                repository.refreshSupabaseWorkspace()
            }
        }
    }

    fun switchDatabaseMode(
        mode: DatabaseMode,
        onResult: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            if (mode == DatabaseMode.LOCAL) {
                _databaseSwitchError.value = null
                repository.switchDatabaseMode(DatabaseMode.LOCAL)
                withContext(Dispatchers.Main) { onResult(true, null) }
                return@launch
            }

            _isSwitchingDatabase.value = true
            _databaseSwitchError.value = null
            try {
                when (val status = repository.testSupabaseConnection()) {
                    is SupabaseConnectionStatus.Connected -> {
                        repository.switchDatabaseMode(DatabaseMode.SUPABASE)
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
                        val msg = "Cannot connect to Supabase right now."
                        _databaseSwitchError.value = msg
                        withContext(Dispatchers.Main) { onResult(false, msg) }
                    }
                }
            } finally {
                _isSwitchingDatabase.value = false
            }
        }
    }

    fun syncLocalToSupabase(context: Context) {
        viewModelScope.launch {
            val userId = _userId.value ?: return@launch
            try {
                val count = repository.syncLocalToSupabase(userId)
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Uploaded $count logs to Supabase", Toast.LENGTH_SHORT).show()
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
            try {
                val count = repository.syncSupabaseToLocal(userId)
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Downloaded $count logs from Supabase", Toast.LENGTH_SHORT).show()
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

    fun insertLog(log: LogEntry, tagIds: List<String> = emptyList()) = viewModelScope.launch {
        repository.insertLog(log, tagIds)
    }

    fun updateLog(log: LogEntry, tagIds: List<String>? = null) = viewModelScope.launch {
        repository.updateLog(log, tagIds)
    }

    fun deleteLog(log: LogEntry) = viewModelScope.launch {
        repository.deleteLog(log)
    }

    fun togglePin(id: String) = viewModelScope.launch {
        repository.togglePin(id)
    }

    fun insertCategory(category: Category) = viewModelScope.launch {
        val uid = _userId.value ?: return@launch
        repository.insertCategory(category.copy(userId = uid))
    }

    fun deleteCategory(category: Category) = viewModelScope.launch {
        repository.deleteCategory(category)
    }

    fun insertTag(tag: Tag, onCreated: (String) -> Unit = {}) = viewModelScope.launch {
        val uid = _userId.value ?: return@launch
        val id = repository.insertTag(tag.copy(userId = uid))
        withContext(Dispatchers.Main) {
            onCreated(id)
        }
    }

    fun deleteTag(tag: Tag) = viewModelScope.launch {
        repository.deleteTag(tag)
        if (_selectedTagId.value == tag.id) {
            _selectedTagId.value = ""
        }
    }

    fun logout() = viewModelScope.launch {
        userManager.logout()
    }

    fun exportLogs(context: Context, uri: Uri, format: String) {
        viewModelScope.launch {
            val logs = filteredLogs.value
            withContext(Dispatchers.IO) {
                if (format == "json") {
                    ImportExportUtils.exportToJson(context, uri, logs)
                } else {
                    ImportExportUtils.exportToCsv(context, uri, logs)
                }
            }
            withContext(Dispatchers.Main) {
                Toast.makeText(context, "Export complete", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun importLogs(context: Context, uri: Uri, format: String = "json") {
        viewModelScope.launch {
            val userId = _userId.value ?: return@launch
            val imported = withContext(Dispatchers.IO) {
                if (format == "json") {
                    ImportExportUtils.importFromJson(context, uri)
                } else {
                    ImportExportUtils.importFromCsv(context, uri)
                }
            }
            if (imported != null) {
                val categories = allCategories.value.toMutableList()
                val tags = allTags.value.toMutableList()

                imported.forEach { extLog ->
                    // Resolve category
                    var catId: String? = null

                    if (!extLog.categoryId.isNullOrBlank() && categories.any { it.id == extLog.categoryId }) {
                        catId = extLog.categoryId
                    }

                    if (catId == null && !extLog.categoryName.isNullOrBlank()) {
                        val match = categories.find { it.name.equals(extLog.categoryName, ignoreCase = true) }
                        catId = if (match != null) {
                            match.id
                        } else {
                            val newCat = Category(
                                userId = userId,
                                name = extLog.categoryName,
                                color = extLog.categoryColor ?: "#3b82f6"
                            )
                            val newId = repository.insertCategory(newCat)
                            categories.add(newCat.copy(id = newId))
                            newId
                        }
                    }

                    if (catId == null) {
                        catId = categories.find { it.name.equals("General", ignoreCase = true) }?.id
                            ?: categories.firstOrNull()?.id
                    }

                    // Resolve tags
                    val resolvedTagIds = mutableListOf<String>()
                    extLog.tags.forEach { tagName ->
                        val cleanName = tagName.trim()
                        if (cleanName.isNotEmpty()) {
                            val existingTag = tags.find { it.name.equals(cleanName, ignoreCase = true) }
                            if (existingTag != null) {
                                resolvedTagIds.add(existingTag.id)
                            } else {
                                val newTag = Tag(userId = userId, name = cleanName)
                                val newTagId = repository.insertTag(newTag)
                                tags.add(newTag.copy(id = newTagId))
                                resolvedTagIds.add(newTagId)
                            }
                        }
                    }

                    val timestamp = ImportExportUtils.parseTimestamp(extLog.createdAt)
                    val updatedTs = if (!extLog.updatedAt.isNullOrBlank()) {
                        ImportExportUtils.parseTimestamp(extLog.updatedAt)
                    } else {
                        timestamp
                    }

                    val log = LogEntry(
                        userId = userId,
                        message = extLog.message,
                        categoryId = catId,
                        pinned = extLog.pinned,
                        createdAt = timestamp,
                        updatedAt = updatedTs,
                        attachmentName = extLog.attachmentName,
                        attachmentPath = extLog.attachmentPath,
                        attachmentSize = extLog.attachmentSize
                    )
                    repository.insertLog(log, resolvedTagIds)
                }
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Imported ${imported.size} logs", Toast.LENGTH_SHORT).show()
                }
            } else {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Import failed", Toast.LENGTH_SHORT).show()
                }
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
