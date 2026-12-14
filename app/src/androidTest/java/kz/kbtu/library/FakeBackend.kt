package kz.kbtu.library

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.serialization.json.Json
import kz.kbtu.library.data.remote.ApiCaller
import kz.kbtu.library.data.remote.LibraryApi
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

// A fake library backend on the emulator: answers by "METHOD /path" and remembers every request
class FakeBackend : Dispatcher() {
    val server = MockWebServer()
    val requests = CopyOnWriteArrayList<RecordedRequest>()
    private val answers = mutableMapOf<String, ArrayDeque<MockResponse>>()

    val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }
    val caller = ApiCaller(json)
    var token: String? = null

    val api: LibraryApi by lazy {
        Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(OkHttpClient.Builder().addInterceptor { chain ->
                val request = token?.let { chain.request().newBuilder().header("Authorization", "Bearer $it").build() } ?: chain.request()
                chain.proceed(request)
            }.build())
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(LibraryApi::class.java)
    }

    fun start() {
        server.dispatcher = this
        server.start()
    }

    fun stop() = server.close()

    // Queues an answer for a request. The last answer stays and repeats.
    fun on(key: String, code: Int, body: String = "", etag: String? = null) {
        val builder = MockResponse.Builder().code(code).body(body)
        if (etag != null) builder.addHeader("ETag", etag)
        answers.getOrPut(key) { ArrayDeque() }.addLast(builder.build())
    }

    // Replaces everything queued for this request
    fun reply(key: String, code: Int, body: String = "") {
        answers.remove(key)
        on(key, code, body)
    }

    fun count(key: String) = requests.count { "${it.method} ${it.url.encodedPath}" == key }

    override fun dispatch(request: RecordedRequest): MockResponse {
        requests += request
        val queue = answers["${request.method} ${request.url.encodedPath}"]
            ?: return MockResponse.Builder().code(404).body("""{"error":"not_found"}""").build()
        return if (queue.size > 1) queue.removeFirst() else queue.first()
    }

    companion object {
        fun library(
            items: String = """[{"id":1,"type":"BOOK","title":"Dune","year":1965,"author":"Frank Herbert","pages":612,"genre":"Sci-Fi"},
                {"id":2,"type":"DVD","title":"Interstellar","year":2014,"minutes":169}]""",
            members: String = """[{"id":1,"name":"Aidar"}]""",
            loans: String = """[{"id":1,"itemId":2,"memberId":1,"borrowedAt":1000,"dueAt":2000,"renewals":0,"fine":0,"finePaid":false},
                {"id":2,"itemId":1,"memberId":1,"borrowedAt":500,"dueAt":900,"returnedAt":800,"renewals":0,"fine":0,"finePaid":false}]""",
            reservations: String = "[]"
        ) = """{"items":$items,"members":$members,"loans":$loans,"reservations":$reservations}"""
    }
}
