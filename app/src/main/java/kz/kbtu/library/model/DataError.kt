package kz.kbtu.library.model

// What can go wrong when the app talks to a server, in the terms the UI needs to explain it.
// Used for the library backend and for the Open Library search alike.
sealed class DataError {
    data object NoConnection : DataError()
    data object Timeout : DataError()
    data class Server(val code: Int) : DataError()
    data object InvalidResponse : DataError()

    // The server refused the session: not signed in, or the session expired
    data object Unauthorized : DataError()
    data object Unknown : DataError()
}
