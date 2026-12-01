package kz.kbtu.library.ui.util

import kz.kbtu.library.model.SearchError

// What the user reads when a search fails
fun SearchError.userMessage(): String = when (this) {
    SearchError.NoConnection -> "No internet connection. Check your network and try again."
    SearchError.Timeout -> "The server took too long to answer. Try again."
    is SearchError.Server -> "The server returned an error ($code). Try again later."
    SearchError.InvalidResponse -> "The server sent data the app cannot read."
    SearchError.Unknown -> "Something went wrong. Try again."
}
