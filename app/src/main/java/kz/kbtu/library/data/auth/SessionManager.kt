package kz.kbtu.library.data.auth

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kz.kbtu.library.model.AuthState
import kz.kbtu.library.model.UserProfile

// The one place that knows who is signed in. Reading the stored session in init is what keeps the
// user signed in after the app is closed and opened again.
class SessionManager(private val storage: SessionStorage) {

    @Volatile
    private var currentToken: String? = null

    private val _state = MutableStateFlow<AuthState>(AuthState.Guest)
    val state: StateFlow<AuthState> = _state.asStateFlow()

    init {
        storage.load()?.let { stored ->
            currentToken = stored.token
            // The full profile (member since, counters) comes from Room / the server a moment later
            _state.value = AuthState.SignedIn(
                UserProfile(id = stored.userId, name = stored.name, email = stored.email, createdAt = 0L)
            )
        }
    }

    // Read by the HTTP client for every request (from a background thread)
    val token: String? get() = currentToken

    fun signIn(token: String, user: UserProfile) {
        storage.save(StoredSession(token, user.id, user.name, user.email))
        currentToken = token
        _state.value = AuthState.SignedIn(user)
    }

    // The name was changed: keep the stored copy and the state in sync
    fun updateUser(user: UserProfile) {
        val token = currentToken ?: return
        storage.save(StoredSession(token, user.id, user.name, user.email))
        _state.value = AuthState.SignedIn(user)
    }

    fun signOut() {
        storage.clear()
        currentToken = null
        _state.value = AuthState.Guest
    }

    // True if this token is still the current one (it may already be replaced by a new sign-in)
    fun isCurrent(token: String): Boolean = currentToken == token
}
