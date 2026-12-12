package com.example.myapplication.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.myapplication.data.CategoryCount
import com.example.myapplication.data.DayCount
import com.example.myapplication.data.LogRepository
import com.example.myapplication.data.TagCount
import com.example.myapplication.data.UserManager
import com.example.myapplication.data.model.DatabaseMode
import com.example.myapplication.data.supabase.SupabaseConnectionStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModel(
    private val repository: LogRepository,
    private val userManager: UserManager
) : ViewModel() {

    private val _userId = userManager.loggedInUserId.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val databaseMode: StateFlow<DatabaseMode> = userManager.databaseMode.stateIn(
        viewModelScope, SharingStarted.Eagerly, DatabaseMode.LOCAL
    )

    val supabaseError: StateFlow<String?> = combine(
        databaseMode,
        repository.supabaseError
    ) { mode, err ->
        if (mode == DatabaseMode.SUPABASE) err else null
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun retrySupabaseLoad() {
        viewModelScope.launch {
            val status = repository.testSupabaseConnection()
            if (status is SupabaseConnectionStatus.Connected) {
                repository.refreshSupabaseWorkspace()
            }
        }
    }

    fun switchToLocal() {
        viewModelScope.launch {
            repository.switchDatabaseMode(DatabaseMode.LOCAL)
        }
    }

    val totalLogs: StateFlow<Int> = _userId.flatMapLatest { id ->
        if (!id.isNullOrBlank()) repository.getTotalLogCount(id) else flowOf(0)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val logCountsByTag: StateFlow<List<TagCount>> = _userId.flatMapLatest { id ->
        if (!id.isNullOrBlank()) repository.getLogCountsByTag(id) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val logCountsByCategory: StateFlow<List<CategoryCount>> = _userId.flatMapLatest { id ->
        if (!id.isNullOrBlank()) repository.getLogCountsByCategory(id) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val logCountsByDay: StateFlow<List<DayCount>> = _userId.flatMapLatest { id ->
        if (!id.isNullOrBlank()) repository.getLogCountsByDay(id) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}

class StatsViewModelFactory(
    private val repository: LogRepository,
    private val userManager: UserManager
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(StatsViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return StatsViewModel(repository, userManager) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
