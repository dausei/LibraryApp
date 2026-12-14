package kz.kbtu.library.data.sync

// Starts background work. An interface, so the repositories do not depend on WorkManager
// and tests can use a fake.
interface BackgroundScheduler {
    // Push saved-item changes made offline to the server as soon as there is a network
    fun enqueueFavoritesSync()
}
