package kz.kbtu.library.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kz.kbtu.library.LibraryApplication
import kz.kbtu.library.model.DataError
import kz.kbtu.library.model.isSignedIn
import kz.kbtu.library.notifications.ReminderChecker

// ---- Worker 1: periodic reminders --------------------------------------------------------------
// Runs every few hours, even when the app is closed. Refreshes the data, then shows notifications
// for loans that are overdue / due soon, items ready for pickup, and saved items that are back.
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val c = (applicationContext as LibraryApplication).container
        if (!c.reminderSettings.enabled.value) return Result.success()

        // Fresh data if the network allows it. Without a network the cached data is still checked:
        // "due tomorrow" does not need the internet.
        val error = c.libraryRepository.refresh(force = true)
        c.favoritesRepository.sync()

        val snapshot = c.libraryRepository.library.first()
        val signedIn = c.authRepository.authState.value.isSignedIn
        var sent = 0

        if (signedIn) {
            val due = ReminderChecker.deskReminders(snapshot)
            c.notificationLog.keepOnly(due.map { it.key }.toSet())
            for (reminder in due.filterNot { c.notificationLog.wasShown(it.key) }) {
                // Only remember a reminder that was really shown: if the permission is missing,
                // it is shown later, when the user allows notifications
                if (c.notificationHelper.show(reminder)) {
                    c.notificationLog.markShown(reminder.key)
                    sent++
                }
            }
        }

        val saved = ReminderChecker.savedReminders(snapshot, c.favoritesRepository.entries())
        for (reminder in saved.toNotify) {
            val itemId = reminder.itemId ?: continue
            if (c.notificationHelper.show(reminder)) {
                c.favoritesRepository.setNotified(itemId, true)
                sent++
            }
        }
        saved.resetNotified.forEach { c.favoritesRepository.setNotified(it, false) }

        c.reminderSettings.recordCheck(System.currentTimeMillis(), sent)

        // A broken server or a timeout may pass: try again later (WorkManager waits longer each time).
        // Not for "no connection": the periodic schedule runs again anyway.
        val transient = error is DataError.Timeout || error is DataError.Server
        return if (transient && runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.success()
    }

    private companion object {
        const val MAX_ATTEMPTS = 3
    }
}

// ---- Worker 2: saved items sync ----------------------------------------------------------------
// Saved items are changed offline first. This worker sends the changes when a network is available.
class FavoritesSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val c = (applicationContext as LibraryApplication).container
        return when (c.favoritesRepository.sync()) {
            null -> Result.success()
            // The session ended: nothing to push, the account is gone from this phone
            DataError.Unauthorized -> Result.success()
            else -> if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    private companion object {
        const val MAX_ATTEMPTS = 5
    }
}

// Creates and schedules the work
class WorkManagerScheduler(context: Context) : BackgroundScheduler {

    private val workManager = WorkManager.getInstance(context)

    // Runs once, as soon as the phone is online. Retried with growing delays (30 s, 1 min, 2 min...)
    // while the server cannot be reached; survives app and phone restarts.
    override fun enqueueFavoritesSync() {
        val request = OneTimeWorkRequestBuilder<FavoritesSyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork(FAVORITES_SYNC, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    // Every 6 hours, but not when the battery is low. KEEP: starting the app again does not reset the timer.
    fun schedulePeriodicReminders() {
        val request = PeriodicWorkRequestBuilder<ReminderWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        workManager.enqueueUniquePeriodicWork(REMINDERS, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    // The same check, once, right now (the "Check now" button)
    fun checkNow() {
        workManager.enqueueUniqueWork(
            CHECK_NOW, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<ReminderWorker>().build()
        )
    }

    private companion object {
        const val FAVORITES_SYNC = "favorites-sync"
        const val REMINDERS = "reminders"
        const val CHECK_NOW = "reminders-now"
    }
}
