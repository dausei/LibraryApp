package kz.kbtu.library

import kz.kbtu.library.data.local.FavoriteEntity
import kz.kbtu.library.model.FavoriteState
import kz.kbtu.library.model.Loan
import kz.kbtu.library.model.LoanPolicy.DAY_MS
import kz.kbtu.library.model.Reservation
import kz.kbtu.library.model.ReservationStatus
import kz.kbtu.library.notifications.ReminderChecker
import kz.kbtu.library.notifications.ReminderKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderCheckerTest {

    @Test
    fun `an overdue loan gets a reminder with the fine so far`() {
        val reminders = ReminderChecker.deskReminders(sampleSnapshot())

        val overdue = reminders.single { it.kind == ReminderKind.OVERDUE }
        assertEquals("Overdue: Dune", overdue.title)
        assertTrue(overdue.text, overdue.text.contains("Aidar"))
        assertTrue(overdue.text, overdue.text.contains("900 ₸")) // 9 days late
    }

    @Test
    fun `the overdue key changes every day, so the user is reminded once a day`() {
        val today = ReminderChecker.deskReminders(sampleSnapshot()).single { it.kind == ReminderKind.OVERDUE }
        val tomorrow = ReminderChecker.deskReminders(sampleSnapshot().copy(now = NOW + DAY_MS))
            .single { it.kind == ReminderKind.OVERDUE }

        assertTrue(today.key != tomorrow.key)
    }

    @Test
    fun `a loan due within a day is due soon, one due later is quiet`() {
        val soon = Loan(id = 9, itemId = 4, memberId = 2, borrowedAt = NOW - 6 * DAY_MS, dueAt = NOW + DAY_MS / 2)
        val later = Loan(id = 10, itemId = 5, memberId = 2, borrowedAt = NOW, dueAt = NOW + 3 * DAY_MS)

        val reminders = ReminderChecker.deskReminders(sampleSnapshot(loans = listOf(soon, later), reservations = emptyList()))

        assertEquals(listOf(ReminderKind.DUE_SOON), reminders.map { it.kind })
        assertEquals("Due soon: Wired", reminders.single().title)
    }

    @Test
    fun `returned loans never remind`() {
        val returned = Loan(1, 1, 1, NOW - 40 * DAY_MS, NOW - 19 * DAY_MS, returnedAt = NOW - 16 * DAY_MS, fine = 300)

        assertTrue(ReminderChecker.deskReminders(sampleSnapshot(loans = listOf(returned), reservations = emptyList())).isEmpty())
    }

    @Test
    fun `a ready reservation reminds who it is kept for`() {
        val ready = Reservation(7, itemId = 5, memberId = 2, createdAt = NOW - DAY_MS, status = ReservationStatus.READY, readyUntil = NOW + 2 * DAY_MS)

        val reminder = ReminderChecker.deskReminders(sampleSnapshot(loans = emptyList(), reservations = listOf(ready)))
            .single { it.kind == ReminderKind.HOLD_READY }

        assertEquals("Ready for pickup: Interstellar", reminder.title)
        assertTrue(reminder.text.startsWith("Kept for Dana"))
    }

    @Test
    fun `a waiting reservation is not a reminder yet`() {
        val reminders = ReminderChecker.deskReminders(sampleSnapshot(loans = emptyList()))

        assertTrue(reminders.none { it.kind == ReminderKind.HOLD_READY })
    }

    // ---- saved items ----

    private fun saved(itemId: Int, notified: Boolean = false, state: FavoriteState = FavoriteState.SYNCED) =
        FavoriteEntity(itemId, state, notified)

    @Test
    fun `a saved item that is on the shelf is announced once`() {
        // Wired (4) is on the shelf
        val first = ReminderChecker.savedReminders(sampleSnapshot(), listOf(saved(4)))
        assertEquals(listOf("Back on the shelf: Wired"), first.toNotify.map { it.title })
        assertEquals(setOf(4), first.markNotified)

        val second = ReminderChecker.savedReminders(sampleSnapshot(), listOf(saved(4, notified = true)))
        assertTrue(second.toNotify.isEmpty())
    }

    @Test
    fun `a saved item that is out is quiet, and taking it again re-arms the announcement`() {
        // Clean Code (1) is borrowed
        val out = ReminderChecker.savedReminders(sampleSnapshot(), listOf(saved(1)))
        assertTrue(out.toNotify.isEmpty())
        assertTrue(out.resetNotified.isEmpty())

        val takenAgain = ReminderChecker.savedReminders(sampleSnapshot(), listOf(saved(1, notified = true)))
        assertEquals(setOf(1), takenAgain.resetNotified)
    }

    @Test
    fun `removed or deleted saved items are ignored`() {
        val result = ReminderChecker.savedReminders(
            sampleSnapshot(),
            listOf(saved(4, state = FavoriteState.PENDING_REMOVE), saved(404))
        )

        assertTrue(result.toNotify.isEmpty())
    }
}
