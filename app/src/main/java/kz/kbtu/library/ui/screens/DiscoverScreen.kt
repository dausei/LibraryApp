package kz.kbtu.library.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kz.kbtu.library.model.OnlineBook
import kz.kbtu.library.ui.components.EmptyState
import kz.kbtu.library.ui.components.ErrorState
import kz.kbtu.library.ui.components.OnlineBookCard
import kz.kbtu.library.ui.components.SearchField
import kz.kbtu.library.ui.util.userMessage
import kz.kbtu.library.ui.viewmodel.DiscoverUiState
import kz.kbtu.library.ui.viewmodel.SearchState

// Search books in Open Library and add them to the catalog
@Composable
fun DiscoverScreen(
    state: DiscoverUiState,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onRetry: () -> Unit,
    onAddToCatalog: (OnlineBook) -> Unit,
    modifier: Modifier = Modifier
) {
    // Local copy of the text so typing stays smooth
    var queryText by remember { mutableStateOf(state.query) }

    Column(modifier = modifier.fillMaxSize()) {
        SearchField(
            value = queryText,
            onValueChange = {
                queryText = it
                onQueryChange(it)
            },
            onSearch = onSearch,
            placeholder = "Title or author",
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
        )

        // One branch for every state of the request
        when (val search = state.search) {
            SearchState.Idle -> EmptyState(
                title = "Search Open Library",
                message = if (state.isSignedIn) "Type a title or an author and press Search on the keyboard. Found books can be added to your catalog."
                else "Type a title or an author and press Search on the keyboard. Sign in to add found books to the catalog."
            )

            SearchState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Text(
                        text = "Searching...",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }
            }

            SearchState.Empty -> EmptyState(
                title = "Nothing found",
                message = "Try another title or author."
            )

            is SearchState.Error -> ErrorState(
                title = "Could not load results",
                message = search.error.userMessage(),
                onRetry = onRetry
            )

            is SearchState.Success -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "summary") {
                    Row {
                        Text(
                            text = "Showing ${search.books.size} of ${"%,d".format(search.total)} results",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                items(search.books, key = { it.id }) { book ->
                    OnlineBookCard(
                        book = book,
                        inCatalog = state.isInCatalog(book),
                        canAdd = state.isSignedIn,
                        onAdd = { onAddToCatalog(book) },
                        modifier = Modifier.animateItem()
                    )
                }
            }
        }
    }
}
