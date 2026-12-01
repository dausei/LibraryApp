package kz.kbtu.library.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.GET
import retrofit2.http.Query

// Retrofit turns this interface into real HTTP calls, like Room does with a DAO.
// GET https://openlibrary.org/search.json?q=dune&limit=20&fields=...
interface OpenLibraryApi {

    @GET("search.json")
    suspend fun search(
        @Query("q") query: String,
        @Query("limit") limit: Int = PAGE_SIZE,
        @Query("fields") fields: String = FIELDS
    ): SearchResponse

    companion object {
        const val BASE_URL = "https://openlibrary.org/"
        const val PAGE_SIZE = 20
        private const val FIELDS = "key,title,author_name,first_publish_year,number_of_pages_median,subject"
    }
}

// The JSON of the response as Kotlin classes. The server may leave any field out, so most are nullable.
@Serializable
data class SearchResponse(
    val numFound: Int = 0,
    val docs: List<BookDoc> = emptyList()
)

@Serializable
data class BookDoc(
    val key: String,
    val title: String? = null,
    @SerialName("author_name") val authorNames: List<String>? = null,
    @SerialName("first_publish_year") val firstPublishYear: Int? = null,
    @SerialName("number_of_pages_median") val pagesMedian: Int? = null,
    val subject: List<String>? = null
)
