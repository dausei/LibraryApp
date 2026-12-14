package kz.kbtu.library

import android.app.Application
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kz.kbtu.library.data.auth.EncryptedSessionStorage
import kz.kbtu.library.data.auth.SessionManager
import kz.kbtu.library.data.local.LibraryDatabase
import kz.kbtu.library.data.remote.ApiCaller
import kz.kbtu.library.data.remote.AuthInterceptor
import kz.kbtu.library.data.remote.LibraryApi
import kz.kbtu.library.data.remote.OpenLibraryApi
import kz.kbtu.library.data.repository.AuthRepository
import kz.kbtu.library.data.repository.BookSearchRepository
import kz.kbtu.library.data.repository.FavoritesRepository
import kz.kbtu.library.data.repository.LibraryRepository
import kz.kbtu.library.data.repository.OfflineFirstFavoritesRepository
import kz.kbtu.library.data.repository.OfflineFirstLibraryRepository
import kz.kbtu.library.data.repository.OpenLibraryRepository
import kz.kbtu.library.data.repository.RemoteAuthRepository
import kz.kbtu.library.data.sync.WorkManagerScheduler
import kz.kbtu.library.model.isSignedIn
import kz.kbtu.library.notifications.NotificationHelper
import kz.kbtu.library.notifications.NotificationLog
import kz.kbtu.library.notifications.PrefsNotificationLog
import kz.kbtu.library.notifications.ReminderSettings
import kz.kbtu.library.ui.Messenger
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

// Created objects live as long as the process: one database, the HTTP clients, the repositories.
// This is "manual dependency injection": every class receives what it needs in its constructor,
// and this class is the one place that builds the whole object graph.
class AppContainer(private val application: Application) {

    // For work that must outlive a screen (signing out after the server rejected the session)
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database: LibraryDatabase = LibraryDatabase.create(application)
    val messenger = Messenger()

    private val json = Json {
        ignoreUnknownKeys = true // the server may add fields we do not use
        coerceInputValues = true
        explicitNulls = false    // absent optional fields are not sent as "field": null
    }
    private val jsonMediaType = "application/json".toMediaType()

    // ---- Session and background work ----
    val sessionManager = SessionManager(EncryptedSessionStorage(application))
    val workScheduler = WorkManagerScheduler(application)

    // ---- Our backend. Only this client carries the session token. ----
    private val backendClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .addInterceptor(
                AuthInterceptor(
                    currentToken = { sessionManager.token },
                    onSessionRejected = { token ->
                        appScope.launch {
                            if (authRepository.onSessionRejected(token)) {
                                messenger.show("Your session expired. Please sign in again")
                            }
                        }
                    }
                )
            )
            .build()
    }

    private val apiCaller = ApiCaller(json)

    private val libraryApi: LibraryApi by lazy {
        Retrofit.Builder()
            .baseUrl(BuildConfig.API_BASE_URL)
            .client(backendClient)
            .addConverterFactory(json.asConverterFactory(jsonMediaType))
            .build()
            .create(LibraryApi::class.java)
    }

    val libraryRepository: LibraryRepository by lazy {
        OfflineFirstLibraryRepository(libraryApi, apiCaller, database)
    }

    val authRepository: AuthRepository by lazy {
        RemoteAuthRepository(libraryApi, apiCaller, sessionManager, database, libraryRepository, workScheduler)
    }

    val favoritesRepository: FavoritesRepository by lazy {
        OfflineFirstFavoritesRepository(database.favoriteDao(), libraryApi, apiCaller, sessionManager, workScheduler)
    }

    // ---- Open Library (a free public API). A separate client: it must never see our session token. ----
    private val openLibraryClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                // Open Library asks API users to say who they are
                chain.proceed(chain.request().newBuilder().header("User-Agent", "LibraryManager/1.0 (student project)").build())
            }
            .build()
    }

    private val openLibraryApi by lazy {
        Retrofit.Builder()
            .baseUrl(OpenLibraryApi.BASE_URL)
            .client(openLibraryClient)
            .addConverterFactory(json.asConverterFactory(jsonMediaType))
            .build()
            .create(OpenLibraryApi::class.java)
    }

    val bookSearchRepository: BookSearchRepository by lazy { OpenLibraryRepository(openLibraryApi) }

    // ---- Notifications ----
    val notificationHelper = NotificationHelper(application)
    val notificationLog: NotificationLog = PrefsNotificationLog(application)
    val reminderSettings = ReminderSettings(application)
}

class LibraryApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)

        container.notificationHelper.createChannels()
        // KEEP: scheduling again on every start does not restart the 6 hour timer
        container.workScheduler.schedulePeriodicReminders()
        // Changes made offline before the app was killed still need to reach the server
        if (container.sessionManager.state.value.isSignedIn) container.workScheduler.enqueueFavoritesSync()
    }
}
