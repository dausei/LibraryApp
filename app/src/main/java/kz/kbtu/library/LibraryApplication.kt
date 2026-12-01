package kz.kbtu.library

import android.app.Application
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kz.kbtu.library.data.local.LibraryDatabase
import kz.kbtu.library.data.remote.OpenLibraryApi
import kz.kbtu.library.data.repository.BookSearchRepository
import kz.kbtu.library.data.repository.LibraryRepository
import kz.kbtu.library.data.repository.OpenLibraryRepository
import kz.kbtu.library.data.repository.RoomLibraryRepository
import kz.kbtu.library.ui.Messenger
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

// Created objects live as long as the process: one database, one HTTP client, the repositories
class AppContainer(application: Application) {
    val database: LibraryDatabase = LibraryDatabase.create(application)
    val repository: LibraryRepository = RoomLibraryRepository(database)
    val messenger = Messenger()

    // Network: OkHttp sends the requests, kotlinx.serialization reads the JSON, Retrofit ties them together.
    // Built only when the first search starts.
    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                // Open Library asks API users to say who they are
                chain.proceed(chain.request().newBuilder().header("User-Agent", "LibraryManager/1.0 (student project)").build())
            }
            .build()
    }

    private val json = Json {
        ignoreUnknownKeys = true // the server may add fields we do not use
        coerceInputValues = true
    }

    private val openLibraryApi by lazy {
        Retrofit.Builder()
            .baseUrl(OpenLibraryApi.BASE_URL)
            .client(httpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(OpenLibraryApi::class.java)
    }

    val bookSearchRepository: BookSearchRepository by lazy { OpenLibraryRepository(openLibraryApi) }
}

class LibraryApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
