package kz.kbtu.library

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import kz.kbtu.library.data.repository.BookSearchRepository
import kz.kbtu.library.model.OnlineBook
import kz.kbtu.library.model.DataError
import kz.kbtu.library.model.SearchResult
import kz.kbtu.library.ui.viewmodel.DiscoverViewModel
import kz.kbtu.library.ui.viewmodel.SearchState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

// A search repository the test controls: what it answers and when
private class FakeBookSearchRepository : BookSearchRepository {
    val queries = mutableListOf<String>()
    var result: SearchResult = SearchResult.Found(emptyList(), 0)
    var gate: CompletableDeferred<Unit>? = null // while set, the answer waits (the request is "in flight")

    override suspend fun search(query: String): SearchResult {
        queries += query
        gate?.await()
        return result
    }
}

private fun book(id: String, title: String = "Title $id", author: String = "Author $id") =
    OnlineBook(id, title, author, year = 2000, pages = 100, genre = "Fiction")

class DiscoverViewModelTest {
    @get:Rule val mainRule = MainDispatcherRule()

    private val search = FakeBookSearchRepository()
    private val library = FakeLibraryRepository()
    private val viewModel by lazy { DiscoverViewModel(search, library, guest()) }

    @Test
    fun `nothing is searched until the user asks`() = runTest {
        collectIn(viewModel.uiState)

        assertEquals(SearchState.Idle, viewModel.uiState.value.search)
        assertTrue(search.queries.isEmpty())
    }

    @Test
    fun `an empty query does not start a request`() = runTest {
        collectIn(viewModel.uiState)

        viewModel.onQueryChange("   ")
        viewModel.search()

        assertTrue(search.queries.isEmpty())
        assertEquals(SearchState.Idle, viewModel.uiState.value.search)
    }

    @Test
    fun `a search goes through Loading to Success`() = runTest {
        collectIn(viewModel.uiState)
        search.result = SearchResult.Found(listOf(book("1"), book("2")), total = 40)
        search.gate = CompletableDeferred()

        viewModel.onQueryChange("dune")
        viewModel.search()
        assertEquals(SearchState.Loading, viewModel.uiState.value.search)

        search.gate!!.complete(Unit)
        val state = viewModel.uiState.value.search as SearchState.Success
        assertEquals(listOf("1", "2"), state.books.map { it.id })
        assertEquals(40, state.total)
        assertEquals(listOf("dune"), search.queries)
    }

    @Test
    fun `an empty answer is the Empty state`() = runTest {
        collectIn(viewModel.uiState)
        search.result = SearchResult.Found(emptyList(), total = 0)

        viewModel.onQueryChange("zzzz")
        viewModel.search()

        assertEquals(SearchState.Empty, viewModel.uiState.value.search)
    }

    @Test
    fun `a failure is the Error state and retry asks again with the same query`() = runTest {
        collectIn(viewModel.uiState)
        search.result = SearchResult.Failed(DataError.NoConnection)

        viewModel.onQueryChange("dune")
        viewModel.search()
        assertEquals(SearchState.Error(DataError.NoConnection), viewModel.uiState.value.search)

        search.result = SearchResult.Found(listOf(book("1")), total = 1) // the network is back
        viewModel.retry()

        assertTrue(viewModel.uiState.value.search is SearchState.Success)
        assertEquals(listOf("dune", "dune"), search.queries)
    }

    @Test
    fun `a newer search replaces a slower older one`() = runTest {
        collectIn(viewModel.uiState)
        val slow = CompletableDeferred<Unit>()
        search.gate = slow
        search.result = SearchResult.Found(listOf(book("old")), total = 1)
        viewModel.onQueryChange("first")
        viewModel.search() // still waiting for the server

        search.gate = null
        search.result = SearchResult.Found(listOf(book("new")), total = 1)
        viewModel.onQueryChange("second")
        viewModel.search()
        slow.complete(Unit) // the old answer arrives late

        val state = viewModel.uiState.value.search as SearchState.Success
        assertEquals(listOf("new"), state.books.map { it.id })
    }

    @Test
    fun `books we already have are marked`() = runTest {
        collectIn(viewModel.uiState)
        // "Clean Code" by "Robert Martin" is in the test library
        search.result = SearchResult.Found(
            listOf(book("1", title = "clean code", author = "ROBERT MARTIN"), book("2")), total = 2
        )

        viewModel.onQueryChange("code")
        viewModel.search()

        val state = viewModel.uiState.value
        val books = (state.search as SearchState.Success).books
        assertTrue(state.isInCatalog(books[0]))
        assertFalse(state.isInCatalog(books[1]))
    }

    @Test
    fun `the typed query is kept`() = runTest {
        collectIn(viewModel.uiState)

        viewModel.onQueryChange("dune")

        assertEquals("dune", viewModel.uiState.value.query)
    }
}
