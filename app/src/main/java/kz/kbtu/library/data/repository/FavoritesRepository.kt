package kz.kbtu.library.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kz.kbtu.library.data.auth.SessionManager
import kz.kbtu.library.data.local.FavoriteDao
import kz.kbtu.library.data.local.FavoriteEntity
import kz.kbtu.library.data.remote.ApiCaller
import kz.kbtu.library.data.remote.ApiResult
import kz.kbtu.library.data.remote.LibraryApi
import kz.kbtu.library.data.remote.errorOrNull
import kz.kbtu.library.data.sync.BackgroundScheduler
import kz.kbtu.library.model.AuthState
import kz.kbtu.library.model.DataError
import kz.kbtu.library.model.FavoriteState

// Saved items ("favorites"): the offline feature of the app.
//
// Saving and removing only touch the local database, so they work without internet, for guests
// and signed-in users alike. A signed-in user's changes are also sent to the server later
// (a "sync") so their list follows them to other devices. A guest's list stays on the phone and
// is handed to the account when they sign in.
interface FavoritesRepository {
    // Ids of saved items (without those being removed). Emits on every change.
    val savedItemIds: Flow<Set<Int>>

    suspend fun toggle(itemId: Int)

    // Sends pending changes, then adopts the server's list. Null = done (or nothing to do for a guest).
    suspend fun sync(): DataError?

    // Items we already told the user about ("it is available again")
    suspend fun entries(): List<FavoriteEntity>
    suspend fun setNotified(itemId: Int, notified: Boolean)
}

class OfflineFirstFavoritesRepository(
    private val dao: FavoriteDao,
    private val api: LibraryApi,
    private val caller: ApiCaller,
    private val session: SessionManager,
    private val scheduler: BackgroundScheduler
) : FavoritesRepository {

    override val savedItemIds: Flow<Set<Int>> = dao.observeAll().map { rows ->
        rows.filter { it.state != FavoriteState.PENDING_REMOVE }.map { it.itemId }.toSet()
    }

    override suspend fun toggle(itemId: Int) {
        when (dao.find(itemId)?.state) {
            null -> dao.upsert(FavoriteEntity(itemId, FavoriteState.PENDING_ADD))
            FavoriteState.SYNCED -> dao.setState(itemId, FavoriteState.PENDING_REMOVE) // the server still has it
            FavoriteState.PENDING_ADD -> dao.delete(itemId)                            // the server never knew
            FavoriteState.PENDING_REMOVE -> dao.setState(itemId, FavoriteState.SYNCED) // saved again
        }
        if (session.state.value is AuthState.SignedIn) scheduler.enqueueFavoritesSync()
    }

    override suspend fun sync(): DataError? {
        if (session.state.value !is AuthState.SignedIn) return null

        // 1. Push what changed on this phone. Stop at the first failure: the rest waits for the next try.
        for (favorite in dao.getAll()) {
            when (favorite.state) {
                FavoriteState.SYNCED -> Unit
                FavoriteState.PENDING_ADD -> when (val result = caller.call { api.addFavorite(favorite.itemId) }) {
                    is ApiResult.Success -> dao.setState(favorite.itemId, FavoriteState.SYNCED)
                    is ApiResult.HttpError ->
                        if (result.code == 404) dao.delete(favorite.itemId) // the item was deleted on the server
                        else return result.errorOrNull()
                    is ApiResult.Failure -> return result.error
                }
                FavoriteState.PENDING_REMOVE -> {
                    val result = caller.call { api.removeFavorite(favorite.itemId) }
                    if (result is ApiResult.Success) dao.delete(favorite.itemId) else return result.errorOrNull()
                }
            }
        }

        // 2. Adopt the server's list: saved on another device -> appears here, removed elsewhere -> disappears
        return when (val result = caller.call { api.favorites() }) {
            is ApiResult.Success -> {
                val serverIds = result.body?.itemIds?.toSet() ?: return DataError.InvalidResponse
                val local = dao.getAll().associateBy { it.itemId }
                serverIds.filter { it !in local }.forEach { dao.upsert(FavoriteEntity(it, FavoriteState.SYNCED)) }
                local.values.filter { it.state == FavoriteState.SYNCED && it.itemId !in serverIds }
                    .forEach { dao.delete(it.itemId) }
                null
            }
            else -> result.errorOrNull()
        }
    }

    override suspend fun entries(): List<FavoriteEntity> = dao.getAll()

    override suspend fun setNotified(itemId: Int, notified: Boolean) = dao.setNotified(itemId, notified)
}
