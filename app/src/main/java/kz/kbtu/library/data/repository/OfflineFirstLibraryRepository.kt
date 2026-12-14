package kz.kbtu.library.data.repository

import androidx.room.withTransaction
import java.time.Clock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kz.kbtu.library.data.local.LibraryDatabase
import kz.kbtu.library.data.local.SyncStateEntity
import kz.kbtu.library.data.remote.ApiCaller
import kz.kbtu.library.data.remote.ApiErrorDto
import kz.kbtu.library.data.remote.ApiResult
import kz.kbtu.library.data.remote.BorrowRequest
import kz.kbtu.library.data.remote.ItemDto
import kz.kbtu.library.data.remote.LibraryApi
import kz.kbtu.library.data.remote.MemberRequest
import kz.kbtu.library.data.remote.ReserveRequest
import kz.kbtu.library.data.remote.errorOrNull
import kz.kbtu.library.data.remote.retrying
import kz.kbtu.library.data.remote.toDataError
import kz.kbtu.library.model.CancelResult
import kz.kbtu.library.model.DataError
import kz.kbtu.library.model.DeleteResult
import kz.kbtu.library.model.ItemResult
import kz.kbtu.library.model.LibraryItem
import kz.kbtu.library.model.LibrarySnapshot
import kz.kbtu.library.model.LoanResult
import kz.kbtu.library.model.Member
import kz.kbtu.library.model.MemberResult
import kz.kbtu.library.model.NewItemData
import kz.kbtu.library.model.PayFinesResult
import kz.kbtu.library.model.RenewBlock
import kz.kbtu.library.model.RenewResult
import kz.kbtu.library.model.ReserveResult
import kz.kbtu.library.model.ReturnResult
import kz.kbtu.library.model.SyncStatus
import retrofit2.Response

// The library as the app sees it: the server is the truth, Room is the local copy.
//   - Screens read the Room copy (a Flow), so they work offline and update by themselves.
//   - refresh() downloads the server's state into Room (with an ETag, so "nothing changed" is cheap).
//   - Every operation that changes something is sent to the server, which applies the lending rules.
//     On success the copy is refreshed, so the screen shows what the server really did.
class OfflineFirstLibraryRepository(
    private val api: LibraryApi,
    private val caller: ApiCaller,
    private val db: LibraryDatabase,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val freshForMs: Long = FRESH_FOR_MS
) : LibraryRepository {

    private val itemDao = db.itemDao()
    private val memberDao = db.memberDao()
    private val loanDao = db.loanDao()
    private val reservationDao = db.reservationDao()
    private val syncDao = db.syncStateDao()

    override val library: Flow<LibrarySnapshot> = combine(
        itemDao.observeAll(),
        memberDao.observeAll(),
        loanDao.observeAll(),
        reservationDao.observeAll()
    ) { items, members, loans, reservations ->
        LibrarySnapshot(
            items = items.map { it.toDomain() },
            members = members.map { it.toDomain() },
            loans = loans.map { it.toDomain() },
            reservations = reservations.map { it.toDomain() },
            now = clock.millis()
        )
    }

    // ---- Refresh ----

    private data class Progress(val isRefreshing: Boolean = false, val error: DataError? = null)

    private val progress = MutableStateFlow(Progress())
    private val refreshLock = Mutex() // two screens asking at once cause one request

    override val syncStatus: Flow<SyncStatus> = combine(syncDao.observe(SCOPE), progress) { saved, progress ->
        SyncStatus(
            isRefreshing = progress.isRefreshing,
            lastSyncedAt = saved?.lastSyncedAt?.takeIf { it > 0 },
            error = progress.error
        )
    }

    override suspend fun refresh(force: Boolean): DataError? = refreshLock.withLock {
        val saved = syncDao.get(SCOPE)
        val now = clock.millis()
        val isFresh = saved != null && saved.lastSyncedAt > 0 && now - saved.lastSyncedAt < freshForMs
        if (!force && isFresh) return@withLock null

        progress.update { it.copy(isRefreshing = true) }
        val result = retrying { caller.call { api.library(saved?.etag) } }

        val error = when {
            result is ApiResult.Success && result.code == 304 -> {
                // Same data as before: only the time of the last check changes
                syncDao.upsert((saved ?: SyncStateEntity(SCOPE)).copy(lastSyncedAt = now))
                null
            }
            result is ApiResult.Success -> {
                val body = result.body
                if (body == null) {
                    DataError.InvalidResponse
                } else {
                    // One transaction: a screen never sees half of the new data. Flow queries emit once, after COMMIT.
                    db.withTransaction {
                        // Foreign keys: delete children before parents, insert parents before children
                        loanDao.deleteAll()
                        reservationDao.deleteAll()
                        itemDao.deleteAll()
                        memberDao.deleteAll()
                        val items = body.items.mapNotNull { it.toEntity() }
                        val itemIds = items.map { it.id }.toSet()
                        itemDao.insertAll(items)
                        memberDao.insertAll(body.members.map { it.toEntity() })
                        // A loan of an item we could not read is skipped (it would break the foreign key)
                        loanDao.insertAll(body.loans.filter { it.itemId in itemIds }.map { it.toEntity() })
                        reservationDao.insertAll(
                            body.reservations.filter { it.itemId in itemIds }.mapNotNull { it.toEntity() }
                        )
                        syncDao.upsert(SyncStateEntity(SCOPE, etag = result.etag, lastSyncedAt = now))
                    }
                    null
                }
            }
            else -> result.errorOrNull()
        }
        progress.value = Progress(isRefreshing = false, error = error)
        error
    }

    override suspend fun clearPrivateData() {
        db.withTransaction {
            memberDao.deleteAll()
            loanDao.deleteReturned()
            loanDao.hideMembers()
            reservationDao.hideMembers()
            syncDao.reset() // the next request downloads the public view in full
        }
        progress.value = Progress()
    }

    // ---- Items ----

    override suspend fun getItem(id: Int): LibraryItem? = itemDao.find(id)?.toDomain()

    override suspend fun addItem(data: NewItemData): ItemResult =
        saveItem(data) { api.addItem(data.toRequest()) }

    override suspend fun updateItem(id: Int, data: NewItemData): ItemResult =
        saveItem(data) { api.updateItem(id, data.toRequest()) }

    private suspend fun saveItem(
        data: NewItemData,
        request: suspend () -> Response<ItemDto>
    ): ItemResult = mutate(
        request, failed = { ItemResult.Failed(it) },
        onError = { code, error ->
            when {
                code == 400 && error?.error == "validation" -> ItemResult.Invalid(error.fields)
                code == 404 -> ItemResult.NotFound
                else -> null
            }
        },
        onSuccess = { ItemResult.Saved(it.id) }
    )

    override suspend fun deleteItem(id: Int): DeleteResult = mutateEmpty(
        { api.deleteItem(id) }, failed = { DeleteResult.Failed(it) },
        onError = { code, error ->
            when {
                code == 404 -> DeleteResult.NotFound
                error?.error == "on_loan" -> DeleteResult.OnLoan
                else -> null
            }
        },
        onSuccess = { DeleteResult.Deleted }
    )

    // ---- Members ----

    override suspend fun addMember(name: String): MemberResult = mutate(
        { api.addMember(MemberRequest(name)) }, failed = { MemberResult.Failed(it) },
        onError = ::memberError,
        onSuccess = { MemberResult.Saved(Member(it.id, it.name)) }
    )

    override suspend fun renameMember(id: Int, name: String): MemberResult = mutate(
        { api.renameMember(id, MemberRequest(name)) }, failed = { MemberResult.Failed(it) },
        onError = ::memberError,
        onSuccess = { MemberResult.Saved(Member(it.id, it.name)) }
    )

    private fun memberError(code: Int, error: ApiErrorDto?): MemberResult? = when {
        error?.error == "empty_name" -> MemberResult.EmptyName
        error?.error == "duplicate" -> MemberResult.Duplicate
        code == 404 -> MemberResult.NotFound
        else -> null
    }

    override suspend fun deleteMember(id: Int): DeleteResult = mutateEmpty(
        { api.deleteMember(id) }, failed = { DeleteResult.Failed(it) },
        onError = { code, error ->
            when {
                error?.error == "has_active_loans" -> DeleteResult.HasActiveLoans(error.count ?: 0)
                code == 404 -> DeleteResult.NotFound
                else -> null
            }
        },
        onSuccess = { DeleteResult.Deleted }
    )

    override suspend fun payFines(memberId: Int): PayFinesResult = mutate(
        { api.payFines(memberId) }, failed = { PayFinesResult.Failed(it) },
        onError = { code, _ -> PayFinesResult.NotFound.takeIf { code == 404 } },
        onSuccess = { PayFinesResult.Paid(it.paid) }
    )

    // ---- Loans ----

    override suspend fun borrow(memberId: Int, itemId: Int): LoanResult = mutate(
        { api.borrow(BorrowRequest(memberId, itemId)) }, failed = { LoanResult.Failed(it) },
        onError = { _, error ->
            when (error?.error) {
                "already_borrowed" -> LoanResult.AlreadyBorrowed(error.memberId ?: 0)
                "held_for_other" -> LoanResult.HeldForOther(error.memberId ?: 0)
                "unpaid_fines" -> LoanResult.UnpaidFines(error.amount ?: 0)
                "limit_reached" -> LoanResult.LimitReached(error.limit ?: 0)
                "item_not_found" -> LoanResult.ItemNotFound
                "member_not_found" -> LoanResult.MemberNotFound
                else -> null
            }
        },
        onSuccess = { LoanResult.Success(it.toDomain()) }
    )

    override suspend fun returnItem(itemId: Int): ReturnResult = mutate(
        { api.returnItem(itemId) }, failed = { ReturnResult.Failed(it) },
        onError = { _, error -> ReturnResult.NotBorrowed.takeIf { error?.error == "not_borrowed" } },
        onSuccess = { answer ->
            // refresh() has already run, so the member who is next in the queue is in the cache
            val next = answer.nextMemberId?.let { memberDao.find(it)?.toDomain() }
            ReturnResult.Returned(answer.loan.toDomain(), next)
        }
    )

    override suspend fun renew(loanId: Int): RenewResult = mutate(
        { api.renew(loanId) }, failed = { RenewResult.Failed(it) },
        onError = { code, error ->
            when {
                error?.error == "renew_blocked" ->
                    RenewBlock.entries.firstOrNull { it.name == error.reason }?.let { RenewResult.Blocked(it) }
                code == 404 -> RenewResult.NotFound
                else -> null
            }
        },
        onSuccess = { RenewResult.Renewed(it.toDomain()) }
    )

    // ---- Reservations ----

    override suspend fun reserve(memberId: Int, itemId: Int): ReserveResult = mutate(
        { api.reserve(ReserveRequest(memberId, itemId)) }, failed = { ReserveResult.Failed(it) },
        onError = { _, error ->
            when (error?.error) {
                "item_available" -> ReserveResult.ItemIsAvailable
                "already_has_it" -> ReserveResult.AlreadyHasIt
                "already_reserved" -> ReserveResult.AlreadyReserved
                "item_not_found" -> ReserveResult.ItemNotFound
                "member_not_found" -> ReserveResult.MemberNotFound
                else -> null
            }
        },
        onSuccess = { ReserveResult.Reserved(it.position) }
    )

    override suspend fun cancelReservation(reservationId: Int): CancelResult = mutateEmpty(
        { api.cancelReservation(reservationId) }, failed = { CancelResult.Failed(it) },
        onError = { code, error ->
            CancelResult.AlreadyClosed.takeIf { code == 404 || error?.error == "reservation_closed" }
        },
        onSuccess = { CancelResult.Cancelled }
    )

    // ---- Sending changes ----

    // Sends one change to the server and turns the answer into a result:
    //   success            -> refresh the local copy, then onSuccess
    //   error with a code  -> onError knows the code ("already_borrowed"); null = unexpected, becomes Failed.
    //                         A 4xx means our copy was probably out of date, so it is refreshed too.
    //   no answer at all   -> failed (no connection, timeout)
    private suspend fun <T : Any, R> mutate(
        request: suspend () -> Response<T>,
        failed: (DataError) -> R,
        onError: (code: Int, error: ApiErrorDto?) -> R?,
        onSuccess: suspend (T) -> R
    ): R = when (val result = caller.call(request)) {
        is ApiResult.Success -> {
            val body = result.body
            if (body == null) {
                failed(DataError.InvalidResponse)
            } else {
                refresh(force = true)
                onSuccess(body)
            }
        }
        is ApiResult.HttpError -> {
            if (result.code in 400..499 && result.code != 401) refresh(force = true)
            onError(result.code, result.error) ?: failed(result.toDataError())
        }
        is ApiResult.Failure -> failed(result.error)
    }

    // Same, for answers without a body (204 No Content)
    private suspend fun <R> mutateEmpty(
        request: suspend () -> Response<Unit>,
        failed: (DataError) -> R,
        onError: (code: Int, error: ApiErrorDto?) -> R?,
        onSuccess: () -> R
    ): R = when (val result = caller.call(request)) {
        is ApiResult.Success -> {
            refresh(force = true)
            onSuccess()
        }
        is ApiResult.HttpError -> {
            if (result.code in 400..499 && result.code != 401) refresh(force = true)
            onError(result.code, result.error) ?: failed(result.toDataError())
        }
        is ApiResult.Failure -> failed(result.error)
    }

    companion object {
        const val SCOPE = "library"

        // Opening a screen refreshes only if the copy is older than this
        const val FRESH_FOR_MS = 30_000L
    }
}
