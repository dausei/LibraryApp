package kz.kbtu.library.ui.navigation

import android.net.Uri
import kz.kbtu.library.model.OnlineBook

// Addresses of the screens
sealed class Screen(val route: String) {
    data object Catalog : Screen("catalog")
    data object Members : Screen("members")
    data object Loans : Screen("loans")
    data object Stats : Screen("stats")
    data object Profile : Screen("profile")
    data object Login : Screen("login")
    data object Register : Screen("register")

    // This route has an argument, for example item/3
    data object ItemDetail : Screen("item/{itemId}") {
        const val ARG_ITEM_ID = "itemId"
        fun createRoute(itemId: Int) = "item/$itemId"
    }

    // Search books in the online catalog (Open Library)
    data object Discover : Screen("discover")

    // One form for both cases: item_form/-1 creates an item, item_form/3 edits item 3.
    // The optional query arguments pre-fill a new item with a book found online.
    data object ItemForm : Screen(
        "item_form/{itemId}?title={title}&author={author}&year={year}&pages={pages}&genre={genre}"
    ) {
        const val ARG_ITEM_ID = "itemId"
        const val ARG_TITLE = "title"
        const val ARG_AUTHOR = "author"
        const val ARG_YEAR = "year"
        const val ARG_PAGES = "pages"
        const val ARG_GENRE = "genre"
        const val NEW = -1

        val optionalArguments = listOf(ARG_TITLE, ARG_AUTHOR, ARG_YEAR, ARG_PAGES, ARG_GENRE)

        fun createRoute(itemId: Int = NEW) = "item_form/$itemId"

        // New item filled with the data of an online book
        fun createRoute(book: OnlineBook): String {
            val values = listOf(
                ARG_TITLE to book.title,
                ARG_AUTHOR to book.author,
                ARG_YEAR to book.year?.toString(),
                ARG_PAGES to book.pages?.toString(),
                ARG_GENRE to book.genre
            )
            val query = values
                .filter { !it.second.isNullOrEmpty() }
                .joinToString("&") { (name, value) -> "$name=${Uri.encode(value)}" }
            return "item_form/$NEW?$query"
        }
    }
}
