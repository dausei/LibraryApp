package kz.kbtu.library.data.repository

import kotlinx.coroutines.flow.Flow
import kz.kbtu.library.model.CancelResult
import kz.kbtu.library.model.DataError
import kz.kbtu.library.model.DeleteResult
import kz.kbtu.library.model.ItemResult
import kz.kbtu.library.model.LibraryItem
import kz.kbtu.library.model.LibrarySnapshot
import kz.kbtu.library.model.LoanResult
import kz.kbtu.library.model.MemberResult
import kz.kbtu.library.model.NewItemData
import kz.kbtu.library.model.PayFinesResult
import kz.kbtu.library.model.RenewResult
import kz.kbtu.library.model.ReserveResult
import kz.kbtu.library.model.ReturnResult
import kz.kbtu.library.model.SyncStatus

// The only way the UI layer reaches the library. Reading always comes from the local database;
// the server is contacted by refresh() and by the operations that change something.
interface LibraryRepository {

    // Everything in the library, from the local cache. Emits again after every change in the database.
    val library: Flow<LibrarySnapshot>

    // Is a refresh running, when did the cache last match the server, did the last refresh fail
    val syncStatus: Flow<SyncStatus>

    // Downloads the library into the cache. Unless force is true, nothing happens if the cache is
    // fresh (a screen being opened must not cost a request every time).
    // Returns null on success (also "nothing changed"), otherwise why it failed; cached data stays.
    suspend fun refresh(force: Boolean = false): DataError?

    // Sign-out: removes what only signed-in users may see (member names, loan history)
    suspend fun clearPrivateData()

    // Items
    suspend fun getItem(id: Int): LibraryItem?
    suspend fun addItem(data: NewItemData): ItemResult
    suspend fun updateItem(id: Int, data: NewItemData): ItemResult
    suspend fun deleteItem(id: Int): DeleteResult

    // Members
    suspend fun addMember(name: String): MemberResult
    suspend fun renameMember(id: Int, name: String): MemberResult
    suspend fun deleteMember(id: Int): DeleteResult
    suspend fun payFines(memberId: Int): PayFinesResult

    // Loans
    suspend fun borrow(memberId: Int, itemId: Int): LoanResult
    suspend fun returnItem(itemId: Int): ReturnResult
    suspend fun renew(loanId: Int): RenewResult

    // Reservations
    suspend fun reserve(memberId: Int, itemId: Int): ReserveResult
    suspend fun cancelReservation(reservationId: Int): CancelResult
}
