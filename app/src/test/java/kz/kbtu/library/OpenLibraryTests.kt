package kz.kbtu.library

import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kz.kbtu.library.data.remote.BookDoc
import kz.kbtu.library.data.remote.OpenLibraryApi
import kz.kbtu.library.data.remote.SearchResponse
import kz.kbtu.library.data.repository.OpenLibraryRepository
import kz.kbtu.library.data.repository.toOnlineBook
import kz.kbtu.library.model.SearchError
import kz.kbtu.library.model.SearchResult
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

// The API with a scripted answer instead of the internet
private class FakeOpenLibraryApi(private val answer: suspend (String) -> SearchResponse) : OpenLibraryApi {
    var lastQuery: String? = null

    override suspend fun search(query: String, limit: Int, fields: String): SearchResponse {
        lastQuery = query
        return answer(query)
    }
}

// The same settings as in AppContainer
private val json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

class OpenLibraryJsonTest {

    private val sample = """
        {"numFound": 2, "start": 0, "documentation_url": "x",
         "docs": [
           {"key": "/works/OL893414W", "title": "Dune", "author_name": ["Frank Herbert", "Someone"],
            "first_publish_year": 1965, "number_of_pages_median": 604,
            "subject": ["nyt:mass-market=2021-11-07", "Dune (Imaginary place)", "Science fiction", "Fiction"],
            "something_new": true},
           {"key": "/works/OL2W"}
         ]}
    """.trimIndent()

    @Test
    fun `the response is read, unknown fields are ignored and missing ones get defaults`() {
        val response = json.decodeFromString<SearchResponse>(sample)

        assertEquals(2, response.numFound)
        assertEquals(2, response.docs.size)
        assertEquals("Dune", response.docs[0].title)
        assertEquals(listOf("Frank Herbert", "Someone"), response.docs[0].authorNames)
        assertEquals(1965, response.docs[0].firstPublishYear)
        assertNull(response.docs[1].title)
        assertEquals(SearchResponse(), json.decodeFromString<SearchResponse>("{}"))
    }

    @Test
    fun `a server entry becomes a book with the first author and a readable genre`() {
        val book = json.decodeFromString<SearchResponse>(sample).docs[0].toOnlineBook()!!

        assertEquals("/works/OL893414W", book.id)
        assertEquals("Frank Herbert", book.author)
        assertEquals(604, book.pages)
        assertEquals("Science fiction", book.genre) // the first plain word, not "nyt:mass-market=..."
    }

    @Test
    fun `an entry without a title is skipped and a missing author gets a placeholder`() {
        assertNull(BookDoc(key = "/works/1", title = "  ").toOnlineBook())

        val book = BookDoc(key = "/works/2", title = "Anonymous", pagesMedian = 0).toOnlineBook()!!
        assertEquals("Unknown author", book.author)
        assertNull(book.pages) // 0 pages means "unknown"
        assertNull(book.genre)
    }

    @Test
    fun `a book matches the catalog ignoring case and spaces`() {
        val a = BookDoc(key = "1", title = " clean code ", authorNames = listOf("ROBERT MARTIN")).toOnlineBook()!!

        assertEquals("clean code|robert martin", a.catalogKey)
    }

    @Test
    fun `broken json is a serialization error`() {
        try {
            json.decodeFromString<SearchResponse>("""{"numFound": "many"}""")
            fail("expected a SerializationException")
        } catch (e: SerializationException) {
            // expected: the repository turns it into SearchError.InvalidResponse
        }
    }
}

class OpenLibraryRepositoryTest {

    private fun repository(answer: suspend (String) -> SearchResponse) =
        OpenLibraryRepository(FakeOpenLibraryApi(answer))

    private fun failure(result: SearchResult) = (result as SearchResult.Failed).error

    @Test
    fun `a good answer becomes books and the query is trimmed`() = runTest {
        val api = FakeOpenLibraryApi {
            SearchResponse(
                numFound = 120,
                docs = listOf(
                    BookDoc(key = "/works/1", title = "Dune", authorNames = listOf("Frank Herbert")),
                    BookDoc(key = "/works/2", title = null),
                    BookDoc(key = "/works/1", title = "Dune again") // same id twice: the list needs unique keys
                )
            )
        }

        val result = OpenLibraryRepository(api).search("  dune ") as SearchResult.Found

        assertEquals("dune", api.lastQuery)
        assertEquals(listOf("/works/1"), result.books.map { it.id })
        assertEquals(120, result.total)
    }

    @Test
    fun `an answer without books is a found result with an empty list`() = runTest {
        val result = repository { SearchResponse() }.search("zzzz") as SearchResult.Found

        assertTrue(result.books.isEmpty())
    }

    @Test
    fun `no network is NoConnection`() = runTest {
        assertEquals(SearchError.NoConnection, failure(repository { throw UnknownHostException("openlibrary.org") }.search("x")))
        assertEquals(SearchError.NoConnection, failure(repository { throw IOException("connection lost") }.search("x")))
    }

    @Test
    fun `a slow server is a Timeout, not just an IOException`() = runTest {
        assertEquals(SearchError.Timeout, failure(repository { throw SocketTimeoutException() }.search("x")))
    }

    @Test
    fun `an http error carries its status code`() = runTest {
        val body = "".toResponseBody("text/plain".toMediaType())

        val error = failure(repository { throw HttpException(Response.error<Any>(503, body)) }.search("x"))

        assertEquals(SearchError.Server(503), error)
    }

    @Test
    fun `unreadable data and unexpected failures are reported too`() = runTest {
        assertEquals(SearchError.InvalidResponse, failure(repository { throw SerializationException("bad") }.search("x")))
        assertEquals(SearchError.Unknown, failure(repository { throw IllegalStateException("bug") }.search("x")))
    }

    @Test
    fun `a cancelled search is not an error`() = runTest {
        try {
            repository { throw CancellationException("newer search started") }.search("x")
            fail("cancellation must propagate")
        } catch (e: CancellationException) {
            // expected
        }
    }
}
