package com.example.myapplication.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.myapplication.data.CategoryCount
import com.example.myapplication.data.DayCount
import com.example.myapplication.data.LogRepository
import com.example.myapplication.data.TagCount
import com.example.myapplication.data.UserManager
import com.example.myapplication.data.model.CloudProvider
import com.example.myapplication.data.model.DatabaseMode
import com.example.myapplication.data.supabase.SupabaseConnectionStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

sealed interface StatsUiState {
    data object Loading : StatsUiState
    data class Ready(
        val totalLogs: Int,
        val tagCounts: List<TagCount>,
        val categoryCounts: List<CategoryCount>,
        val dayCounts: List<DayCount>
    ) : StatsUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModel(
    private val repository: LogRepository,
    private val userManager: UserManager
) : ViewModel() {

    private val _userId = userManager.loggedInUserId.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val databaseMode: StateFlow<DatabaseMode> = userManager.databaseMode.stateIn(
        viewModelScope, SharingStarted.Eagerly, DatabaseMode.LOCAL
    )

    val cloudProvider: StateFlow<CloudProvider> = userManager.cloudProvider.stateIn(
        viewModelScope, SharingStarted.Eagerly, CloudProvider.DEFAULT
    )

    val supabaseError: StateFlow<String?> = combine(
        databaseMode,
        repository.supabaseError
    ) { mode, err ->
        if (mode == DatabaseMode.SUPABASE) err else null
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    @Volatile
    private var loadedSourceKey: Triple<String, DatabaseMode, CloudProvider>? = null

    val statsUiState: StateFlow<StatsUiState> = combine(
        userManager.loggedInUserId,
        userManager.databaseMode,
        userManager.cloudProvider
    ) { id, mode, provider ->
        if (id.isNullOrBlank()) null else Triple(id, mode, provider)
    }.flatMapLatest { sourceKey ->
        if (sourceKey == null) {
            flowOf(StatsUiState.Loading)
        } else {
            val id = sourceKey.first
            val combined = combine(
                repository.getTotalLogCount(id),
                repository.getLogCountsByTag(id),
                repository.getLogCountsByCategory(id),
                repository.getLogCountsByDay(id)
            ) { total, tags, cats, days ->
                loadedSourceKey = sourceKey
                StatsUiState.Ready(
                    totalLogs = total,
                    tagCounts = tags,
                    categoryCounts = cats,
                    dayCounts = days
                ) as StatsUiState
            }
            if (loadedSourceKey != sourceKey) {
                combined.onStart { emit(StatsUiState.Loading) }
            } else {
                combined
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StatsUiState.Loading)

    fun refreshStats() {
        viewModelScope.launch {
            val uid = _userId.value ?: return@launch
            _isRefreshing.value = true
            try {
                if (databaseMode.value == DatabaseMode.SUPABASE) {
                    if (!repository.isInternetAvailable()) {
                        repository.reportSupabaseOffline(
                            "No internet connection. Cannot reach ${cloudProvider.value.shortLabel} server."
                        )
                    } else {
                        repository.refreshSupabaseNow(uid, forceEmit = true)
                    }
                } else {
                    delay(320L)
                }
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun retrySupabaseLoad() {
        viewModelScope.launch {
            _isRefreshing.value = true
            try {
                val status = repository.testSupabaseConnection()
                if (status is SupabaseConnectionStatus.Connected) {
                    val uid = _userId.value
                    if (!uid.isNullOrBlank()) {
                        repository.refreshSupabaseNow(uid, forceEmit = true)
                    } else {
                        repository.refreshSupabaseWorkspace()
                    }
                }
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun switchToLocal() {
        viewModelScope.launch {
            repository.switchDatabaseMode(DatabaseMode.LOCAL)
        }
    }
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
