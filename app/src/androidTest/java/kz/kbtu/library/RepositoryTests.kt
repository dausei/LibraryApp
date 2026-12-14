package kz.kbtu.library

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kz.kbtu.library.data.auth.SessionManager
import kz.kbtu.library.data.auth.SessionStorage
import kz.kbtu.library.data.auth.StoredSession
import kz.kbtu.library.data.local.LibraryDatabase
import kz.kbtu.library.data.repository.OfflineFirstFavoritesRepository
import kz.kbtu.library.data.repository.OfflineFirstLibraryRepository
import kz.kbtu.library.data.repository.RemoteAuthRepository
import kz.kbtu.library.data.sync.BackgroundScheduler
import kz.kbtu.library.model.AuthResult
import kz.kbtu.library.model.AuthState
import kz.kbtu.library.model.Availability
import kz.kbtu.library.model.DataError
import kz.kbtu.library.model.DeleteResult
import kz.kbtu.library.model.FavoriteState
import kz.kbtu.library.model.ItemResult
import kz.kbtu.library.model.LoanResult
import kz.kbtu.library.model.NewItemData
import kz.kbtu.library.model.RenewBlock
import kz.kbtu.library.model.RenewResult
import kz.kbtu.library.model.ReturnResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

private class MemoryStorage : SessionStorage {
    var saved: StoredSession? = null
    override fun load() = saved
    override fun save(session: StoredSession) { saved = session }
    override fun clear() { saved = null }
}

private class CountingScheduler : BackgroundScheduler {
    var syncs = 0
    override fun enqueueFavoritesSync() { syncs++ }
}

// Real Room (in memory) + real Retrofit/OkHttp + a fake backend: the whole data layer except the server
@RunWith(AndroidJUnit4::class)
class LibraryRepositoryTest {
    private lateinit var db: LibraryDatabase
    private lateinit var backend: FakeBackend
    private lateinit var repository: OfflineFirstLibraryRepository
    private var nowMs = 1_000_000L

    private val clock = object : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId?) = this
        override fun instant(): Instant = Instant.ofEpochMilli(nowMs)
    }

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LibraryDatabase::class.java).build()
        backend = FakeBackend().also { it.start() }
        repository = OfflineFirstLibraryRepository(backend.api, backend.caller, db, clock, freshForMs = 30_000)
    }

    @After
    fun tearDown() {
        db.close()
        backend.stop()
    }

    @Test
    fun refreshFillsTheCacheAndTheScreensSeeIt() = runTest {
        backend.on("GET /api/library", 200, FakeBackend.library(), etag = "\"v1\"")

        assertNull(repository.refresh())

        val snapshot = repository.library.first()
        assertEquals(listOf("Dune", "Interstellar"), snapshot.items.map { it.title })
        assertEquals(1, snapshot.members.size)
        assertEquals(2, snapshot.loans.size)
        assertTrue(snapshot.availabilityOf(2) is Availability.OnLoan)
        assertEquals(Availability.Available, snapshot.availabilityOf(1))
        assertEquals(nowMs, repository.syncStatus.first().lastSyncedAt)
    }

    @Test
    fun aFreshCacheCostsNoRequestUntilForced_andTheEtagMakesItCheap() = runTest {
        backend.on("GET /api/library", 200, FakeBackend.library(), etag = "\"v1\"")
        backend.on("GET /api/library", 304)

        repository.refresh()
        repository.refresh() // opening another screen right away: no request
        assertEquals(1, backend.count("GET /api/library"))

        nowMs += 5_000
        assertNull(repository.refresh(force = true)) // pull to refresh: asks, the answer is 304
        assertEquals(2, backend.count("GET /api/library"))
        assertEquals("\"v1\"", backend.requests.last().headers["If-None-Match"])
        assertEquals(2, repository.library.first().items.size) // data untouched
        assertEquals(nowMs, repository.syncStatus.first().lastSyncedAt) // but the check time moved
    }

    @Test
    fun anOldCacheIsRefreshedWhenAScreenOpens() = runTest {
        backend.on("GET /api/library", 200, FakeBackend.library(), etag = "\"v1\"")
        repository.refresh()

        nowMs += 31_000
        repository.refresh()

        assertEquals(2, backend.count("GET /api/library"))
    }

    @Test
    fun aNewAnswerReplacesTheOldDataCompletely() = runTest {
        backend.on("GET /api/library", 200, FakeBackend.library(), etag = "\"v1\"")
        backend.on("GET /api/library", 200, FakeBackend.library(
            items = """[{"id":5,"type":"MAGAZINE","title":"Wired","year":2024,"issueNumber":11}]""",
            members = "[]", loans = "[]"
        ), etag = "\"v2\"")

        repository.refresh()
        repository.refresh(force = true)

        val snapshot = repository.library.first()
        assertEquals(listOf("Wired"), snapshot.items.map { it.title }) // Dune and Interstellar are gone
        assertTrue(snapshot.members.isEmpty())
        assertTrue(snapshot.loans.isEmpty())
    }

    @Test
    fun withoutNetworkTheCachedDataStaysAndTheErrorIsReported() = runTest {
        backend.on("GET /api/library", 200, FakeBackend.library(), etag = "\"v1\"")
        repository.refresh()

        backend.stop()
        nowMs += 60_000
        val error = repository.refresh(force = true)

        assertEquals(DataError.NoConnection, error)
        assertEquals(2, repository.library.first().items.size) // offline access to the data retrieved before
        val status = repository.syncStatus.first()
        assertEquals(DataError.NoConnection, status.error)
        assertFalse(status.isRefreshing)
        assertEquals(1_000_000L, status.lastSyncedAt) // still the time of the last good copy
    }

    @Test
    fun aBrokenServerIsRetriedAndTheLaterAnswerIsUsed() = runTest {
        backend.on("GET /api/library", 503, """{"error":"server_error"}""")
        backend.on("GET /api/library", 200, FakeBackend.library(), etag = "\"v1\"")

        assertNull(repository.refresh())

        assertEquals(2, backend.count("GET /api/library"))
        assertEquals(2, repository.library.first().items.size)
    }

    @Test
    fun anUnreadableAnswerIsAnErrorAndKeepsTheOldData() = runTest {
        backend.on("GET /api/library", 200, FakeBackend.library(), etag = "\"v1\"")
        backend.on("GET /api/library", 200, "not json at all")
        repository.refresh()

        val error = repository.refresh(force = true)

        assertEquals(DataError.InvalidResponse, error)
        assertEquals(2, repository.library.first().items.size)
    }

    @Test
    fun borrowingGoesToTheServerAndTheCacheFollows() = runTest {
        backend.on("GET /api/library", 200, FakeBackend.library(), etag = "\"v1\"")
        backend.on("GET /api/library", 200, FakeBackend.library(
            loans = """[{"id":3,"itemId":1,"memberId":1,"borrowedAt":1000,"dueAt":9000,"renewals":0,"fine":0,"finePaid":false}]"""
        ), etag = "\"v2\"")
        backend.on("POST /api/loans", 201, """{"id":3,"itemId":1,"memberId":1,"borrowedAt":1000,"dueAt":9000,"renewals":0,"fine":0,"finePaid":false}""")
        repository.refresh()

        val result = repository.borrow(memberId = 1, itemId = 1)

        assertTrue(result is LoanResult.Success)
        assertEquals("""{"memberId":1,"itemId":1}""", backend.requests.first { it.method == "POST" }.body?.utf8())
        assertTrue(repository.library.first().availabilityOf(1) is Availability.OnLoan)
    }

    @Test
    fun theRulesOfTheServerBecomeTypedResults() = runTest {
        backend.on("GET /api/library", 200, FakeBackend.library(), etag = "\"v1\"")
        repository.refresh()

        backend.on("POST /api/loans", 409, """{"error":"unpaid_fines","amount":300}""")
        assertEquals(LoanResult.UnpaidFines(300), repository.borrow(1, 1))

        backend.reply("POST /api/loans", 409, """{"error":"limit_reached","limit":3}""")
        assertEquals(LoanResult.LimitReached(3), repository.borrow(1, 1))

        backend.on("POST /api/loans/1/renew", 409, """{"error":"renew_blocked","reason":"RESERVED"}""")
        assertEquals(RenewResult.Blocked(RenewBlock.RESERVED), repository.renew(1))

        backend.on("POST /api/items/1/return", 409, """{"error":"not_borrowed"}""")
        assertEquals(ReturnResult.NotBorrowed, repository.returnItem(1))

        backend.on("DELETE /api/items/1", 409, """{"error":"on_loan"}""")
        assertEquals(DeleteResult.OnLoan, repository.deleteItem(1))
    }

    @Test
    fun returningTellsWhoIsNextInTheQueue() = runTest {
        backend.on("GET /api/library", 200, FakeBackend.library(), etag = "\"v1\"")
        backend.on("POST /api/items/2/return", 200,
            """{"loan":{"id":1,"itemId":2,"memberId":1,"borrowedAt":1,"dueAt":2,"returnedAt":3,"renewals":0,"fine":0,"finePaid":false},"nextMemberId":1}""")
        repository.refresh()

        val result = repository.returnItem(2) as ReturnResult.Returned

        assertEquals("Aidar", result.nextReader?.name)
    }

    @Test
    fun noNetworkWhileChangingSomethingIsAFailureNotACrash() = runTest {
        backend.stop()

        assertEquals(LoanResult.Failed(DataError.NoConnection), repository.borrow(1, 1))
        assertEquals(
            ItemResult.Failed(DataError.NoConnection),
            repository.addItem(NewItemData.NewBook("Dune", 1965, "Frank Herbert", 612, "Sci-Fi"))
        )
    }

    @Test
    fun theServerCanRejectAnItemWithAMessagePerField() = runTest {
        backend.on("POST /api/items", 400, """{"error":"validation","fields":{"year":"Enter a year from 1000 to 2026"}}""")

        val result = repository.addItem(NewItemData.NewBook("Dune", 3000, "F", 5, "G"))

        assertEquals(ItemResult.Invalid(mapOf("year" to "Enter a year from 1000 to 2026")), result)
    }

    @Test
    fun signingOutRemovesWhatOnlyMembersMaySee() = runTest {
        backend.on("GET /api/library", 200, FakeBackend.library(), etag = "\"v1\"")
        repository.refresh()

        repository.clearPrivateData()

        val snapshot = repository.library.first()
        assertTrue(snapshot.members.isEmpty())
        assertEquals(1, snapshot.loans.size) // only the active loan, the history is gone
        assertEquals(0, snapshot.loans.single().memberId)
        assertEquals(2, snapshot.items.size) // the public catalog stays
        assertNotNull(db.syncStateDao().get(OfflineFirstLibraryRepository.SCOPE))
        assertNull(db.syncStateDao().get(OfflineFirstLibraryRepository.SCOPE)?.etag)
    }
}

@RunWith(AndroidJUnit4::class)
class FavoritesRepositoryTest {
    private lateinit var db: LibraryDatabase
    private lateinit var backend: FakeBackend
    private lateinit var session: SessionManager
    private lateinit var scheduler: CountingScheduler
    private lateinit var favorites: OfflineFirstFavoritesRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LibraryDatabase::class.java).build()
        backend = FakeBackend().also { it.start() }
        session = SessionManager(MemoryStorage())
        scheduler = CountingScheduler()
        favorites = OfflineFirstFavoritesRepository(db.favoriteDao(), backend.api, backend.caller, session, scheduler)
    }

    @After
    fun tearDown() {
        db.close()
        backend.stop()
    }

    private fun signIn() {
        session.signIn("tok", kz.kbtu.library.model.UserProfile(1, "A", "a@b.kz", 1))
        backend.token = "tok" // the real app does this with an OkHttp interceptor (AuthInterceptor)
    }

    @Test
    fun aGuestCanSaveAndUnsaveWithoutAnyNetwork() = runTest {
        favorites.toggle(3)
        favorites.toggle(4)
        assertEquals(setOf(3, 4), favorites.savedItemIds.first())

        favorites.toggle(3)
        assertEquals(setOf(4), favorites.savedItemIds.first())
        assertEquals(0, backend.requests.size)
        assertEquals(0, scheduler.syncs) // nobody to sync for
        assertNull(favorites.sync()) // a guest has nothing to push
    }

    @Test
    fun aSignedInUsersChangeIsQueuedForTheBackgroundSync() = runTest {
        signIn()

        favorites.toggle(3)

        assertEquals(1, scheduler.syncs)
        assertEquals(FavoriteState.PENDING_ADD, db.favoriteDao().find(3)?.state)
    }

    @Test
    fun syncPushesChangesThenAdoptsTheServersList() = runTest {
        signIn()
        favorites.toggle(3)                               // saved on this phone
        db.favoriteDao().upsert(kz.kbtu.library.data.local.FavoriteEntity(5, FavoriteState.SYNCED))
        favorites.toggle(5)                               // removed on this phone, the server still has it
        backend.on("PUT /api/me/favorites/3", 204)
        backend.on("DELETE /api/me/favorites/5", 204)
        backend.on("GET /api/me/favorites", 200, """{"itemIds":[3,8]}""") // 8 was saved on another phone

        assertNull(favorites.sync())

        assertEquals(setOf(3, 8), favorites.savedItemIds.first())
        assertEquals(listOf(FavoriteState.SYNCED), db.favoriteDao().getAll().map { it.state }.distinct())
        assertEquals("Bearer tok", backend.requests.first().headers["Authorization"])
    }

    @Test
    fun aFailedSyncKeepsTheChangesForTheNextTry() = runTest {
        signIn()
        favorites.toggle(3)
        backend.stop()

        assertEquals(DataError.NoConnection, favorites.sync())

        assertEquals(setOf(3), favorites.savedItemIds.first())
        assertEquals(FavoriteState.PENDING_ADD, db.favoriteDao().find(3)?.state)
    }

    @Test
    fun anItemDeletedOnTheServerIsDroppedFromTheList() = runTest {
        signIn()
        favorites.toggle(3)
        backend.on("PUT /api/me/favorites/3", 404, """{"error":"item_not_found"}""")
        backend.on("GET /api/me/favorites", 200, """{"itemIds":[]}""")

        assertNull(favorites.sync())

        assertTrue(favorites.savedItemIds.first().isEmpty())
    }

    @Test
    fun removingASavedItemThatNeverReachedTheServerNeedsNoRequest() = runTest {
        signIn()
        favorites.toggle(3)
        favorites.toggle(3)

        assertNull(db.favoriteDao().find(3))
    }
}

@RunWith(AndroidJUnit4::class)
class AuthRepositoryTest {
    private lateinit var db: LibraryDatabase
    private lateinit var backend: FakeBackend
    private lateinit var storage: MemoryStorage
    private lateinit var session: SessionManager
    private lateinit var scheduler: CountingScheduler
    private lateinit var auth: RemoteAuthRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LibraryDatabase::class.java).build()
        backend = FakeBackend().also { it.start() }
        storage = MemoryStorage()
        session = SessionManager(storage)
        scheduler = CountingScheduler()
        val library = OfflineFirstLibraryRepository(backend.api, backend.caller, db)
        auth = RemoteAuthRepository(backend.api, backend.caller, session, db, library, scheduler)
        backend.on("GET /api/library", 200, FakeBackend.library(), etag = "\"full\"")
    }

    @After
    fun tearDown() {
        db.close()
        backend.stop()
    }

    private val authAnswer = """{"token":"tok-123","user":{"id":4,"name":"Alex","email":"alex@example.com","createdAt":1700000000000}}"""

    @Test
    fun signingInStoresTheSessionLoadsTheFullLibraryAndQueuesSavedItems() = runTest {
        backend.on("POST /api/auth/login", 200, authAnswer)

        val result = auth.login(" alex@example.com ", "password1")

        assertEquals("Alex", (result as AuthResult.Success).user.name)
        assertEquals("tok-123", storage.saved?.token)
        assertTrue(auth.authState.value is AuthState.SignedIn)
        assertEquals(1, backend.count("GET /api/library")) // the signed-in view is downloaded right away
        assertEquals(1, db.memberDao().observeAll().first().size) // members only come with the signed-in view
        assertEquals(1, scheduler.syncs)
        assertEquals("""{"email":"alex@example.com","password":"password1"}""", backend.requests.first().body?.utf8())
    }

    @Test
    fun theServersAnswersBecomeTypedResults() = runTest {
        backend.on("POST /api/auth/login", 401, """{"error":"invalid_credentials"}""")
        assertEquals(AuthResult.InvalidCredentials, auth.login("a@b.kz", "x"))

        backend.reply("POST /api/auth/login", 429, """{"error":"too_many_attempts"}""")
        assertEquals(AuthResult.TooManyAttempts, auth.login("a@b.kz", "x"))

        backend.on("POST /api/auth/register", 409, """{"error":"email_taken"}""")
        assertEquals(AuthResult.EmailTaken, auth.register("A", "a@b.kz", "password1"))

        backend.reply("POST /api/auth/register", 400, """{"error":"validation","fields":{"name":"bad"}}""")
        assertEquals(AuthResult.Invalid(mapOf("name" to "bad")), auth.register("A", "a@b.kz", "password1"))

        assertEquals(AuthState.Guest, auth.authState.value)
        assertNull(storage.saved)
    }

    @Test
    fun noNetworkWhileSigningInIsExplainedAndNothingIsStored() = runTest {
        backend.stop()

        assertEquals(AuthResult.Failed(DataError.NoConnection), auth.login("a@b.kz", "password1"))
        assertNull(storage.saved)
    }

    @Test
    fun signingOutWorksEvenWithoutNetworkAndRemovesPrivateData() = runTest {
        backend.on("POST /api/auth/login", 200, authAnswer)
        auth.login("alex@example.com", "password1")
        db.favoriteDao().upsert(kz.kbtu.library.data.local.FavoriteEntity(1, FavoriteState.SYNCED))
        assertEquals(1, db.memberDao().observeAll().first().size)

        backend.stop() // the server cannot be reached
        auth.logout()

        assertEquals(AuthState.Guest, auth.authState.value)
        assertNull(storage.saved)
        assertTrue(db.favoriteDao().getAll().isEmpty())
        assertNull(db.profileDao().get())
        val library = OfflineFirstLibraryRepository(backend.api, backend.caller, db).library.first()
        assertTrue(library.members.isEmpty())
        assertTrue(library.loans.all { it.isActive })
    }

    @Test
    fun aRejectedSessionSignsTheUserOutButOnlyIfItIsStillTheCurrentOne() = runTest {
        backend.on("POST /api/auth/login", 200, authAnswer)
        auth.login("alex@example.com", "password1")

        assertFalse(auth.onSessionRejected("some-older-token"))
        assertTrue(auth.authState.value is AuthState.SignedIn)

        assertTrue(auth.onSessionRejected("tok-123"))
        assertEquals(AuthState.Guest, auth.authState.value)
    }

    @Test
    fun theProfileComesFromTheServerIsCachedAndShownOffline() = runTest {
        backend.on("POST /api/auth/login", 200, authAnswer)
        auth.login("alex@example.com", "password1")
        backend.token = "tok-123"
        backend.on("GET /api/me", 200, """{"id":4,"name":"Alexander","email":"alex@example.com","createdAt":1700000000000,"itemsAdded":6,"loansIssued":9,"favorites":2}""")

        auth.refreshProfile()
        backend.stop()

        val cached = auth.cachedProfile.first()
        assertEquals("Alexander", cached?.name)
        assertEquals(6, cached?.itemsAdded)
        assertEquals(9, cached?.loansIssued)
        assertEquals(2, cached?.savedItems)
        assertEquals("Alexander", storage.saved?.name) // the stored session follows
    }
}
