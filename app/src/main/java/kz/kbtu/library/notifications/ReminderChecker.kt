package kz.kbtu.library.notifications

import kz.kbtu.library.data.local.FavoriteEntity
import kz.kbtu.library.model.Availability
import kz.kbtu.library.model.FavoriteState
import kz.kbtu.library.model.LibrarySnapshot
import kz.kbtu.library.model.LoanPolicy
import kz.kbtu.library.model.LoanStatus
import kz.kbtu.library.model.ReservationStatus
import kz.kbtu.library.ui.util.formatDate
import kz.kbtu.library.ui.util.formatMoney
import kz.kbtu.library.ui.util.plural

enum class ReminderKind { OVERDUE, DUE_SOON, HOLD_READY, SAVED_AVAILABLE }

// One notification to show. key = identity of the event: the same key is never shown twice.
data class Reminder(
    val key: String,
    val kind: ReminderKind,
    val title: String,
    val text: String,
    val itemId: Int? = null
)

// Decides WHICH notifications are due from the data in the database. Pure functions (no Android
// classes), so the rules are unit tested.
object ReminderChecker {

    // A loan due within this time counts as "due soon"
    private const val SOON_MS = LoanPolicy.DAY_MS

    // For signed-in users: the lending desk needs attention
    fun deskReminders(snapshot: LibrarySnapshot): List<Reminder> {
        val now = snapshot.now
        val reminders = mutableListOf<Reminder>()

        for (loan in snapshot.loans.filter { it.isActive }) {
            val title = snapshot.item(loan.itemId)?.title ?: continue
            val who = snapshot.member(loan.memberId)?.name ?: "A reader"
            when (loan.status(now)) {
                LoanStatus.OVERDUE -> {
                    val days = LoanPolicy.daysLate(loan.dueAt, now)
                    // The days are part of the key: a loan that stays overdue reminds once a day, with the new fine
                    reminders += Reminder(
                        key = "overdue:${loan.id}:$days",
                        kind = ReminderKind.OVERDUE,
                        title = "Overdue: $title",
                        text = "$who is ${plural(days, "day")} late. Fine so far: ${formatMoney(days * LoanPolicy.FINE_PER_DAY)}",
                        itemId = loan.itemId
                    )
                }
                LoanStatus.ACTIVE -> if (loan.dueAt - now <= SOON_MS) {
                    reminders += Reminder(
                        key = "due:${loan.id}:${loan.dueAt}", // a renewal moves the due date, so it can remind again
                        kind = ReminderKind.DUE_SOON,
                        title = "Due soon: $title",
                        text = "$who must return it by ${formatDate(loan.dueAt)}",
                        itemId = loan.itemId
                    )
                }
                LoanStatus.RETURNED -> Unit
            }
        }

        for (hold in snapshot.reservations.filter { it.status == ReservationStatus.READY }) {
            val title = snapshot.item(hold.itemId)?.title ?: continue
            val who = snapshot.member(hold.memberId)?.name ?: "A reader"
            reminders += Reminder(
                key = "ready:${hold.id}",
                kind = ReminderKind.HOLD_READY,
                title = "Ready for pickup: $title",
                text = "Kept for $who" + (hold.readyUntil?.let { " until ${formatDate(it)}" } ?: ""),
                itemId = hold.itemId
            )
        }
        return reminders
    }

    // What to do about saved items after a refresh
    data class SavedCheck(
        val toNotify: List<Reminder>,
        val markNotified: Set<Int>,   // the user is told, remember it
        val resetNotified: Set<Int>   // taken again, so the next return is news again
    )

    // For everybody: a saved item that was out is on the shelf again
    fun savedReminders(snapshot: LibrarySnapshot, saved: List<FavoriteEntity>): SavedCheck {
        val toNotify = mutableListOf<Reminder>()
        val mark = mutableSetOf<Int>()
        val reset = mutableSetOf<Int>()

        for (favorite in saved.filter { it.state != FavoriteState.PENDING_REMOVE }) {
            val item = snapshot.item(favorite.itemId) ?: continue
            val available = snapshot.availabilityOf(item.id) == Availability.Available
            when {
                available && !favorite.notifiedAvailable -> {
                    toNotify += Reminder(
                        key = "saved:${item.id}",
                        kind = ReminderKind.SAVED_AVAILABLE,
                        title = "Back on the shelf: ${item.title}",
                        text = "An item you saved is available now",
                        itemId = item.id
                    )
                    mark += item.id
                }
                !available && favorite.notifiedAvailable -> reset += item.id
            }
        }
        return SavedCheck(toNotify, mark, reset)
    }

    // Every key that is still meaningful, to clean the log
    fun relevantKeys(snapshot: LibrarySnapshot): Set<String> = deskReminders(snapshot).map { it.key }.toSet()
}
