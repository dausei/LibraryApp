package kz.kbtu.library.ui.util

import kz.kbtu.library.model.DataError

// What the user reads when a request to a server fails
fun DataError.userMessage(): String = when (this) {
    DataError.NoConnection -> "No internet connection. Check your network and try again."
    DataError.Timeout -> "The server took too long to answer. Try again."
    is DataError.Server -> "The server returned an error ($code). Try again later."
    DataError.InvalidResponse -> "The server sent data the app cannot read."
    DataError.Unauthorized -> "Your session has ended. Sign in again."
    DataError.Unknown -> "Something went wrong. Try again."
}

// Short version for a Snackbar
fun DataError.shortMessage(): String = when (this) {
    DataError.NoConnection -> "No connection. Check your network"
    DataError.Timeout -> "The server is too slow. Try again"
    is DataError.Server -> "Server error ($code). Try again later"
    DataError.InvalidResponse -> "The server sent unreadable data"
    DataError.Unauthorized -> "Please sign in again"
    DataError.Unknown -> "Something went wrong"
}
