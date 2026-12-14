package kz.kbtu.library.model

// The signed-in person, as the server describes them. The counters are computed by the server.
data class UserProfile(
    val id: Int,
    val name: String,
    val email: String,
    val createdAt: Long,
    val itemsAdded: Int = 0,
    val loansIssued: Int = 0,
    val savedItems: Int = 0
)

// The two roles of the app. Guest browses; a signed-in user also runs the desk.
sealed interface AuthState {
    data object Guest : AuthState
    data class SignedIn(val user: UserProfile) : AuthState
}

val AuthState.isSignedIn: Boolean get() = this is AuthState.SignedIn

sealed class AuthResult {
    data class Success(val user: UserProfile) : AuthResult()
    data object InvalidCredentials : AuthResult()
    data object EmailTaken : AuthResult()
    data object TooManyAttempts : AuthResult()

    // The server rejected a field (message per field name: "name", "email", "password")
    data class Invalid(val fields: Map<String, String>) : AuthResult()
    data class Failed(val error: DataError) : AuthResult()
}

sealed class ProfileResult {
    data class Success(val profile: UserProfile) : ProfileResult()
    data class Invalid(val fields: Map<String, String>) : ProfileResult()
    data class Failed(val error: DataError) : ProfileResult()
}

// State of the connection between the local cache (Room) and the server
data class SyncStatus(
    val isRefreshing: Boolean = false,
    val lastSyncedAt: Long? = null, // when the cache was last confirmed to match the server
    val error: DataError? = null    // why the last refresh failed; the cached data is still shown
)
