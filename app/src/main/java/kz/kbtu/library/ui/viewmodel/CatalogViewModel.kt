package kz.kbtu.library.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kz.kbtu.library.data.repository.FavoritesRepository
import kz.kbtu.library.data.repository.LibraryRepository
import kz.kbtu.library.model.AuthState
import kz.kbtu.library.model.Availability
import kz.kbtu.library.model.ItemType
import kz.kbtu.library.model.LibraryItem
import kz.kbtu.library.model.MemberStatus
import kz.kbtu.library.model.SyncStatus
import kz.kbtu.library.model.isSignedIn
import kz.kbtu.library.ui.Messenger

// One row of the catalog
data class CatalogEntry(val item: LibraryItem, val availability: Availability, val saved: Boolean = false)

data class CatalogUiState(
    val entries: List<CatalogEntry> = emptyList(), // after search and filters
    val totalItems: Int = 0,
    val members: List<MemberStatus> = emptyList(),
    val query: String = "",
    val typeFilter: ItemType? = null,
    val onlyAvailable: Boolean = false,
    val onlySaved: Boolean = false,
    val savedCount: Int = 0,
    val isSignedIn: Boolean = false,
    val sync: SyncStatus = SyncStatus(),
    val isLoading: Boolean = true
) {
    // Nothing in the cache and the server has not answered yet
    val isFirstLoad: Boolean get() = isLoading || (totalItems == 0 && sync.lastSyncedAt == null && sync.error == null)

    // Nothing in the cache and the first download failed
    val isFirstLoadFailed: Boolean get() = !isLoading && totalItems == 0 && sync.lastSyncedAt == null && sync.error != null
}

private data class Filters(val query: String, val type: ItemType?, val onlyAvailable: Boolean, val onlySaved: Boolean)

class CatalogViewModel(
    private val repository: LibraryRepository,
    private val favorites: FavoritesRepository,
    authState: StateFlow<AuthState>,
    messenger: Messenger
) : ViewModel() {

    private val actions = LoanActions(repository, messenger)

    private val query = MutableStateFlow("")
    private val typeFilter = MutableStateFlow<ItemType?>(null)
    private val onlyAvailable = MutableStateFlow(false)
    private val onlySaved = MutableStateFlow(false)

    private val filters = combine(query, typeFilter, onlyAvailable, onlySaved) { query, type, onlyAvailable, onlySaved ->
        Filters(query, type, onlyAvailable, onlySaved)
    }

    init {
        // Opening the screen refreshes the cache, unless it was refreshed a moment ago
        viewModelScope.launch { repository.refresh() }
    }

    // Database changes and filter changes both end up here
    val uiState: StateFlow<CatalogUiState> = combine(
        repository.library, favorites.savedItemIds, repository.syncStatus, authState, filters
    ) { snapshot, saved, sync, auth, filters ->
        val all = snapshot.items.map { CatalogEntry(it, snapshot.availabilityOf(it.id), it.id in saved) }
        CatalogUiState(
            entries = all.filter { entry ->
                (filters.type == null || entry.item.type == filters.type) &&
                    (!filters.onlyAvailable || entry.availability == Availability.Available) &&
                    (!filters.onlySaved || entry.saved) &&
                    (filters.query.isBlank() || entry.item.matches(filters.query.trim()))
            },
            totalItems = all.size,
            members = snapshot.memberStatuses(),
            query = filters.query,
            typeFilter = filters.type,
            onlyAvailable = filters.onlyAvailable,
            onlySaved = filters.onlySaved,
            savedCount = all.count { it.saved },
            isSignedIn = auth.isSignedIn,
            sync = sync,
            isLoading = false
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CatalogUiState())

    fun onQueryChange(value: String) { query.value = value }

    fun onTypeFilterChange(type: ItemType?) { typeFilter.value = type }

    fun onOnlyAvailableChange(value: Boolean) { onlyAvailable.value = value }

    fun onOnlySavedChange(value: Boolean) { onlySaved.value = value }

    // Pull to refresh / the Retry button: always asks the server
    fun refresh() {
        viewModelScope.launch { repository.refresh(force = true) }
    }

    fun toggleSaved(itemId: Int) {
        viewModelScope.launch { favorites.toggle(itemId) }
    }

    fun borrow(memberId: Int, itemId: Int) {
        viewModelScope.launch { actions.borrow(memberId, itemId) }
    }

    fun returnItem(itemId: Int) {
        viewModelScope.launch { actions.returnItem(itemId) }
    }
}
