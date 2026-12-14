package kz.kbtu.library.model

// A book found in the online catalog (Open Library). Not stored until the user adds it.
data class OnlineBook(
    val id: String,        // "/works/OL893414W", unique, used as the list key
    val title: String,
    val author: String,
    val year: Int?,
    val pages: Int?,
    val genre: String?
) {
    // Same book in our catalog? Compared by title and author, ignoring case and spaces
    val catalogKey: String get() = catalogKey(title, author)

    companion object {
        fun catalogKey(title: String, author: String): String =
            "${title.trim().lowercase()}|${author.trim().lowercase()}"
    }
}

sealed class SearchResult {
    data class Found(val books: List<OnlineBook>, val total: Int) : SearchResult()
    data class Failed(val error: DataError) : SearchResult()
}
