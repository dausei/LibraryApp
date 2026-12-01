package kz.kbtu.library.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kz.kbtu.library.data.repository.BookSearchRepository
import kz.kbtu.library.data.repository.LibraryRepository
import kz.kbtu.library.model.Book
import kz.kbtu.library.model.OnlineBook
import kz.kbtu.library.model.SearchError
import kz.kbtu.library.model.SearchResult

// The four things the search screen can show, besides "nothing searched yet"
sealed interface SearchState {
    data object Idle : SearchState
    data object Loading : SearchState
    data class Success(val books: List<OnlineBook>, val total: Int) : SearchState
    data object Empty : SearchState
    data class Error(val error: SearchError) : SearchState
}

data class DiscoverUiState(
    val query: String = "",
    val search: SearchState = SearchState.Idle,
    val catalogKeys: Set<String> = emptySet() // books we already have, to show "In catalog"
) {
    fun isInCatalog(book: OnlineBook): Boolean = book.catalogKey in catalogKeys
}

// Online book search. The network comes from BookSearchRepository, the catalog from LibraryRepository.
class DiscoverViewModel(
    private val searchRepository: BookSearchRepository,
    libraryRepository: LibraryRepository
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val search = MutableStateFlow<SearchState>(SearchState.Idle)
    private var searchJob: Job? = null

    // Search result (network) and our catalog (database) are two flows merged into one state
    val uiState: StateFlow<DiscoverUiState> = combine(
        query,
        search,
        libraryRepository.library.map { snapshot ->
            snapshot.items.filterIsInstance<Book>().map { OnlineBook.catalogKey(it.title, it.author) }.toSet()
        }
    ) { query, search, catalogKeys ->
        DiscoverUiState(query, search, catalogKeys)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DiscoverUiState())

    fun onQueryChange(value: String) { query.value = value }

    fun search() {
        val text = query.value.trim()
        if (text.isEmpty()) return

        // A newer search replaces the running one, so a slow old answer cannot overwrite a fresh one
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            search.value = SearchState.Loading
            search.value = when (val result = searchRepository.search(text)) {
                is SearchResult.Found ->
                    if (result.books.isEmpty()) SearchState.Empty else SearchState.Success(result.books, result.total)
                is SearchResult.Failed -> SearchState.Error(result.error)
            }
        }
    }

    fun retry() = search()
}
