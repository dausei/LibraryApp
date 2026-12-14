package kz.kbtu.library.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kz.kbtu.library.data.repository.LibraryRepository
import kz.kbtu.library.model.LoanEntry
import kz.kbtu.library.model.ReservationEntry
import kz.kbtu.library.model.SyncStatus
import kz.kbtu.library.ui.Messenger

data class LoansUiState(
    val active: List<LoanEntry> = emptyList(),
    val reservations: List<ReservationEntry> = emptyList(),
    val history: List<LoanEntry> = emptyList(),
    val sync: SyncStatus = SyncStatus(),
    val now: Long = 0L,
    val isLoading: Boolean = true
)

// The lending desk: open loans, the reservation queue and the history of returned loans
class LoansViewModel(
    private val repository: LibraryRepository,
    messenger: Messenger
) : ViewModel() {

    private val actions = LoanActions(repository, messenger)

    init {
        // Opening the screen refreshes the cache. The server also passes holds that
        // nobody picked up in time to the next member in the queue.
        viewModelScope.launch { repository.refresh() }
    }

    val uiState: StateFlow<LoansUiState> = combine(repository.library, repository.syncStatus) { snapshot, sync ->
        LoansUiState(
            active = snapshot.activeLoanEntries(),
            reservations = snapshot.reservationEntries(),
            history = snapshot.historyEntries(),
            sync = sync,
            now = snapshot.now,
            isLoading = false
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoansUiState())

    fun refresh() {
        viewModelScope.launch { repository.refresh(force = true) }
    }

    fun renew(loanId: Int) {
        viewModelScope.launch { actions.renew(loanId) }
    }

    fun returnItem(itemId: Int) {
        viewModelScope.launch { actions.returnItem(itemId) }
    }

    fun cancelReservation(reservationId: Int) {
        viewModelScope.launch { actions.cancelReservation(reservationId) }
    }

    // The member whose turn it is takes the item home
    fun pickUp(entry: ReservationEntry) {
        viewModelScope.launch { actions.borrow(entry.reservation.memberId, entry.reservation.itemId) }
    }
}
