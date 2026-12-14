package kz.kbtu.library.data.repository

import androidx.room.withTransaction
import java.time.Clock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kz.kbtu.library.data.auth.SessionManager
import kz.kbtu.library.data.local.LibraryDatabase
import kz.kbtu.library.data.remote.ApiCaller
import kz.kbtu.library.data.remote.ApiResult
import kz.kbtu.library.data.remote.AuthResponseDto
import kz.kbtu.library.data.remote.LibraryApi
import kz.kbtu.library.data.remote.LoginRequest
import kz.kbtu.library.data.remote.ProfileDto
import kz.kbtu.library.data.remote.RegisterRequest
import kz.kbtu.library.data.remote.RenameRequest
import kz.kbtu.library.data.remote.toDataError
import kz.kbtu.library.data.sync.BackgroundScheduler
import kz.kbtu.library.model.AuthResult
import kz.kbtu.library.model.AuthState
import kz.kbtu.library.model.DataError
import kz.kbtu.library.model.ProfileResult
import kz.kbtu.library.model.UserProfile
import retrofit2.Response

// Accounts: sign up, sign in, sign out, the profile.
interface AuthRepository {
    // Guest or SignedIn. Restored from the encrypted session on start, so a restart keeps you signed in.
    val authState: StateFlow<AuthState>

    // The profile as the server described it last time (works offline)
    val cachedProfile: Flow<UserProfile?>

    suspend fun register(name: String, email: String, password: String): AuthResult
    suspend fun login(email: String, password: String): AuthResult

    // Ends the session on the server (best effort) and always on this phone
    suspend fun logout()

    // The server ended the session (expired, signed out elsewhere): sign out here without asking it
    suspend fun onSessionRejected(token: String): Boolean

    // Downloads the profile (GET /api/me) into the cache
    suspend fun refreshProfile(): ProfileResult
    suspend fun rename(name: String): ProfileResult
}

class RemoteAuthRepository(
    private val api: LibraryApi,
    private val caller: ApiCaller,
    private val session: SessionManager,
    private val db: LibraryDatabase,
    private val library: LibraryRepository,
    private val scheduler: BackgroundScheduler,
    private val clock: Clock = Clock.systemDefaultZone()
) : AuthRepository {

    override val authState: StateFlow<AuthState> = session.state

    override val cachedProfile: Flow<UserProfile?> = db.profileDao().observe().map { it?.toDomain() }

    override suspend fun register(name: String, email: String, password: String): AuthResult =
        authenticate { api.register(RegisterRequest(name.trim(), email.trim(), password)) }

    override suspend fun login(email: String, password: String): AuthResult =
        authenticate { api.login(LoginRequest(email.trim(), password)) }

    private suspend fun authenticate(request: suspend () -> Response<AuthResponseDto>): AuthResult =
        when (val result = caller.call(request)) {
            is ApiResult.Success -> {
                val body = result.body
                if (body == null) {
                    AuthResult.Failed(DataError.InvalidResponse)
                } else {
                    val user = body.user.toDomain()
                    session.signIn(body.token, user)
                    // What the cache holds is the guest view: download the signed-in view, push saved items
                    db.syncStateDao().reset()
                    library.refresh(force = true)
                    scheduler.enqueueFavoritesSync()
                    AuthResult.Success(user)
                }
            }
            is ApiResult.HttpError -> when {
                result.code == 429 -> AuthResult.TooManyAttempts
                result.code == 409 && result.error?.error == "email_taken" -> AuthResult.EmailTaken
                result.code == 401 && result.error?.error == "invalid_credentials" -> AuthResult.InvalidCredentials
                result.code == 400 && result.error?.error == "validation" -> AuthResult.Invalid(result.error.fields)
                else -> AuthResult.Failed(result.toDataError())
            }
            is ApiResult.Failure -> AuthResult.Failed(result.error)
        }

    override suspend fun logout() {
        // The answer does not matter: the user wants out, also when the server cannot be reached.
        // If the server never heard about it, the session simply expires there after 30 days.
        caller.call { api.logout() }
        endSessionLocally()
    }

    override suspend fun onSessionRejected(token: String): Boolean {
        if (!session.isCurrent(token)) return false
        endSessionLocally()
        return true
    }

    private suspend fun endSessionLocally() {
        session.signOut()
        db.withTransaction {
            db.profileDao().deleteAll()
            db.favoriteDao().deleteAll() // saved items belong to the account, not to the phone
        }
        library.clearPrivateData()
        library.refresh(force = true) // the public view; fails quietly when offline
    }

    override suspend fun refreshProfile(): ProfileResult = saveProfile { api.me() }

    override suspend fun rename(name: String): ProfileResult = saveProfile { api.rename(RenameRequest(name.trim())) }

    private suspend fun saveProfile(request: suspend () -> Response<ProfileDto>): ProfileResult =
        when (val result = caller.call(request)) {
            is ApiResult.Success -> {
                val body = result.body
                if (body == null) {
                    ProfileResult.Failed(DataError.InvalidResponse)
                } else {
                    db.profileDao().upsert(body.toEntity(fetchedAt = clock.millis()))
                    val profile = body.toDomain()
                    session.updateUser(profile) // keeps the name in the stored session current
                    ProfileResult.Success(profile)
                }
            }
            is ApiResult.HttpError ->
                if (result.code == 400 && result.error?.error == "validation") ProfileResult.Invalid(result.error.fields)
                else ProfileResult.Failed(result.toDataError())
            is ApiResult.Failure -> ProfileResult.Failed(result.error)
        }
}
