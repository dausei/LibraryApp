package kz.kbtu.library.data.repository

import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kz.kbtu.library.data.remote.BookDoc
import kz.kbtu.library.data.remote.OpenLibraryApi
import kz.kbtu.library.model.OnlineBook
import kz.kbtu.library.model.SearchError
import kz.kbtu.library.model.SearchResult
import retrofit2.HttpException

// Searching books on the internet. The UI layer knows only this interface.
interface BookSearchRepository {
    suspend fun search(query: String): SearchResult
}

class OpenLibraryRepository(private val api: OpenLibraryApi) : BookSearchRepository {

    // Never throws: every failure becomes SearchResult.Failed with a reason the UI can explain
    override suspend fun search(query: String): SearchResult =
        try {
            val response = api.search(query.trim())
            SearchResult.Found(
                books = response.docs.mapNotNull { it.toOnlineBook() }.distinctBy { it.id },
                total = response.numFound
            )
        } catch (e: CancellationException) {
            throw e // the search was cancelled on purpose (a newer search started), not an error
        } catch (e: SocketTimeoutException) {
            SearchResult.Failed(SearchError.Timeout)
        } catch (e: IOException) {
            SearchResult.Failed(SearchError.NoConnection) // no network, unknown host, connection lost
        } catch (e: HttpException) {
            SearchResult.Failed(SearchError.Server(e.code()))
        } catch (e: SerializationException) {
            SearchResult.Failed(SearchError.InvalidResponse)
        } catch (e: Exception) {
            SearchResult.Failed(SearchError.Unknown)
        }
}

// Server data -> our model. Entries without a title are useless and are skipped.
internal fun BookDoc.toOnlineBook(): OnlineBook? {
    val title = title?.trim().orEmpty()
    if (title.isEmpty()) return null
    return OnlineBook(
        id = key,
        title = title,
        author = authorNames?.firstOrNull()?.trim().takeUnless { it.isNullOrEmpty() } ?: "Unknown author",
        year = firstPublishYear,
        pages = pagesMedian?.takeIf { it > 0 },
        genre = subject?.firstOrNull(::isReadableGenre)
    )
}

// The "subject" list is noisy ("nyt:mass-market-monthly=2021-11-07", "Dune (Imaginary place)").
// A short plain word is a usable genre.
private fun isReadableGenre(subject: String): Boolean =
    subject.length in 3..24 && subject.all { it.isLetter() || it == ' ' || it == '-' }
