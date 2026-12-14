package kz.kbtu.library

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kz.kbtu.library.data.local.FavoriteEntity
import kz.kbtu.library.data.repository.FavoritesRepository
import kz.kbtu.library.data.repository.LibraryRepository
import kz.kbtu.library.model.AuthState
import kz.kbtu.library.model.CancelResult
import kz.kbtu.library.model.DataError
import kz.kbtu.library.model.DeleteResult
import kz.kbtu.library.model.FavoriteState
import kz.kbtu.library.model.ItemResult
import kz.kbtu.library.model.LibraryItem
import kz.kbtu.library.model.LibrarySnapshot
import kz.kbtu.library.model.LoanResult
import kz.kbtu.library.model.Member
import kz.kbtu.library.model.MemberResult
import kz.kbtu.library.model.NewItemData
import kz.kbtu.library.model.PayFinesResult
import kz.kbtu.library.model.RenewResult
import kz.kbtu.library.model.ReserveResult
import kz.kbtu.library.model.ReturnResult
import kz.kbtu.library.model.SyncStatus
import kz.kbtu.library.model.UserProfile

// Repository for ViewModel tests: serves a fixed snapshot and records the calls it receives.
// The real behaviour is covered by the repository tests (fake HTTP server) and the backend tests.
class FakeLibraryRepository(
    snapshot: LibrarySnapshot = sampleSnapshot()
) : LibraryRepository {

    val snapshot = MutableStateFlow(snapshot)
    override val library: Flow<LibrarySnapshot> = this.snapshot

    val sync = MutableStateFlow(SyncStatus(lastSyncedAt = NOW))
    override val syncStatus: Flow<SyncStatus> = sync

    val calls = mutableListOf<String>()

    // The calls that change something (opening a screen also asks for a refresh)
    val actions: List<String> get() = calls.filterNot { it.startsWith("refresh") }

    var refreshResult: DataError? = null
    var memberResult: MemberResult = MemberResult.Saved(Member(9, "New"))
    var itemResult: ItemResult = ItemResult.Saved(99)
    var deleteItemResult: DeleteResult = DeleteResult.Deleted
    var deleteMemberResult: DeleteResult = DeleteResult.Deleted
    var borrowResult: LoanResult = LoanResult.ItemNotFound

    override suspend fun refresh(force: Boolean): DataError? {
        calls += if (force) "refresh!" else "refresh"
        return refreshResult
    }

    override suspend fun clearPrivateData() {
        calls += "clearPrivateData"
    }

    override suspend fun getItem(id: Int): LibraryItem? = snapshot.value.item(id)

    override suspend fun addItem(data: NewItemData): ItemResult {
        calls += "addItem:${data.title}"
        return itemResult
    }

    override suspend fun updateItem(id: Int, data: NewItemData): ItemResult {
        calls += "updateItem:$id:${data.title}"
        return itemResult
    }

    override suspend fun deleteItem(id: Int): DeleteResult {
        calls += "deleteItem:$id"
        return deleteItemResult
    }

    override suspend fun addMember(name: String): MemberResult {
        calls += "addMember:$name"
        return memberResult
    }

    override suspend fun renameMember(id: Int, name: String): MemberResult {
        calls += "renameMember:$id:$name"
        return memberResult
    }

    override suspend fun deleteMember(id: Int): DeleteResult {
        calls += "deleteMember:$id"
        return deleteMemberResult
    }

    override suspend fun payFines(memberId: Int): PayFinesResult {
        calls += "payFines:$memberId"
        return PayFinesResult.Paid(300)
    }

    override suspend fun borrow(memberId: Int, itemId: Int): LoanResult {
        calls += "borrow:$memberId:$itemId"
        return borrowResult
    }

    override suspend fun returnItem(itemId: Int): ReturnResult {
        calls += "return:$itemId"
        return ReturnResult.NotBorrowed
    }

    override suspend fun renew(loanId: Int): RenewResult {
        calls += "renew:$loanId"
        return RenewResult.NotFound
    }

    override suspend fun reserve(memberId: Int, itemId: Int): ReserveResult {
        calls += "reserve:$memberId:$itemId"
        return ReserveResult.ItemIsAvailable
    }

    override suspend fun cancelReservation(reservationId: Int): CancelResult {
        calls += "cancelReservation:$reservationId"
        return CancelResult.Cancelled
    }
}

// Saved items kept in memory. Records toggles like FavoritesRepository would receive them.
class FakeFavoritesRepository(initial: Set<Int> = emptySet()) : FavoritesRepository {
    val saved = MutableStateFlow(initial)
    override val savedItemIds: Flow<Set<Int>> = saved
    val syncs = mutableListOf<String>()

    override suspend fun toggle(itemId: Int) {
        saved.value = if (itemId in saved.value) saved.value - itemId else saved.value + itemId
    }

    override suspend fun sync(): DataError? {
        syncs += "sync"
        return null
    }

    override suspend fun entries(): List<FavoriteEntity> =
        saved.value.map { FavoriteEntity(it, FavoriteState.SYNCED) }

    override suspend fun setNotified(itemId: Int, notified: Boolean) = Unit
}

val signedInUser = UserProfile(id = 1, name = "Tester", email = "tester@example.com", createdAt = NOW)
fun signedIn() = MutableStateFlow<AuthState>(AuthState.SignedIn(signedInUser))
fun guest() = MutableStateFlow<AuthState>(AuthState.Guest)
