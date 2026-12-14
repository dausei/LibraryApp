package kz.kbtu.library.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kz.kbtu.library.data.repository.LibraryRepository
import kz.kbtu.library.model.AuthState
import kz.kbtu.library.model.LibraryStats
import kz.kbtu.library.model.SyncStatus
import kz.kbtu.library.model.isSignedIn

data class StatsUiState(
    val stats: LibraryStats = LibraryStats(),
    val isSignedIn: Boolean = false, // the lending part of the statistics is only for signed-in users
    val sync: SyncStatus = SyncStatus(),
    val isLoading: Boolean = true
)

class StatsViewModel(
    private val repository: LibraryRepository,
    authState: StateFlow<AuthState>
) : ViewModel() {

    init {
        viewModelScope.launch { repository.refresh() }
    }

    val uiState: StateFlow<StatsUiState> = combine(
        repository.library, repository.syncStatus, authState
    ) { snapshot, sync, auth ->
        StatsUiState(stats = snapshot.stats(), isSignedIn = auth.isSignedIn, sync = sync, isLoading = false)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatsUiState())

    fun refresh() {
        viewModelScope.launch { repository.refresh(force = true) }
    }
}
