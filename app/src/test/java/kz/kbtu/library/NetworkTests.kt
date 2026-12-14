package kz.kbtu.library

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kz.kbtu.library.data.remote.ApiCaller
import kz.kbtu.library.data.remote.ApiResult
import kz.kbtu.library.data.remote.AuthInterceptor
import kz.kbtu.library.data.remote.BorrowRequest
import kz.kbtu.library.data.remote.LibraryApi
import kz.kbtu.library.data.remote.errorOrNull
import kz.kbtu.library.data.remote.retrying
import kz.kbtu.library.model.DataError
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

// The real Retrofit + OkHttp stack against a fake HTTP server on this computer
class ApiCallerTest {
    private val server = MockWebServer()
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }
    private val caller = ApiCaller(json)
    private val tokens = mutableListOf<String>()
    private var token: String? = null

    private lateinit var api: LibraryApi

    @Before
    fun setUp() {
        server.start()
        val client = OkHttpClient.Builder()
            .readTimeout(300, TimeUnit.MILLISECONDS)
            .addInterceptor(AuthInterceptor({ token }, { tokens += it }))
            .build()
        api = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(LibraryApi::class.java)
    }

    @After
    fun tearDown() = server.close()

    private fun reply(code: Int, body: String = "", vararg headers: Pair<String, String>) {
        val builder = MockResponse.Builder().code(code).body(body)
        headers.forEach { (k, v) -> builder.addHeader(k, v) }
        server.enqueue(builder.build())
    }

    @Test
    fun `a 200 answer is parsed and the ETag is kept`() = runTest {
        reply(200, """{"items":[{"id":1,"type":"BOOK","title":"Dune","year":1965,"author":"F","pages":5,"genre":"G","extra":1}]}""",
            "ETag" to "\"abc\"")

        val result = caller.call { api.library(null) } as ApiResult.Success

        assertEquals(1, result.body?.items?.size)
        assertEquals("\"abc\"", result.etag)
        assertNull(server.takeRequest().headers["If-None-Match"])
    }

    @Test
    fun `the ETag of the last answer is sent back and 304 means nothing changed`() = runTest {
        reply(304)

        val result = caller.call { api.library("\"abc\"") } as ApiResult.Success

        assertEquals(304, result.code)
        assertNull(result.body)
        assertEquals("\"abc\"", server.takeRequest().headers["If-None-Match"])
    }

    @Test
    fun `an error answer keeps its code and its explanation`() = runTest {
        reply(409, """{"error":"unpaid_fines","message":"owes","amount":300}""")

        val result = caller.call { api.borrow(BorrowRequest(1, 2)) } as ApiResult.HttpError

        assertEquals(409, result.code)
        assertEquals("unpaid_fines", result.error?.error)
        assertEquals(300, result.error?.amount)
    }

    @Test
    fun `an error answer that is not JSON still gives an HttpError`() = runTest {
        reply(502, "<html>Bad gateway</html>")

        val result = caller.call { api.library(null) } as ApiResult.HttpError

        assertEquals(502, result.code)
        assertNull(result.error)
        assertEquals(DataError.Server(502), result.errorOrNull())
    }

    @Test
    fun `204 No Content is a success without a body`() = runTest {
        reply(204)

        val result = caller.call { api.deleteItem(1) } as ApiResult.Success

        assertNull(result.body)
        assertEquals(204, result.code)
    }

    @Test
    fun `broken JSON is an InvalidResponse, not a crash`() = runTest {
        reply(200, "{ this is not json")

        val result = caller.call { api.library(null) }

        assertEquals(DataError.InvalidResponse, result.errorOrNull())
    }

    @Test
    fun `a server that never answers is a Timeout`() = runTest {
        server.enqueue(MockResponse.Builder().headersDelay(3, TimeUnit.SECONDS).build())

        assertEquals(DataError.Timeout, caller.call { api.library(null) }.errorOrNull())
    }

    @Test
    fun `an unreachable server is NoConnection`() = runTest {
        server.close()

        assertEquals(DataError.NoConnection, caller.call { api.library(null) }.errorOrNull())
    }

    @Test
    fun `a 401 is Unauthorized`() = runTest {
        reply(401, """{"error":"session_expired"}""")

        assertEquals(DataError.Unauthorized, caller.call { api.me() }.errorOrNull())
    }

    // ---- AuthInterceptor ----

    @Test
    fun `the token is sent only when somebody is signed in`() = runTest {
        reply(200, "{}")
        reply(200, "{}")

        caller.call { api.library(null) }
        token = "secret-token"
        caller.call { api.library(null) }

        assertNull(server.takeRequest().headers["Authorization"])
        assertEquals("Bearer secret-token", server.takeRequest().headers["Authorization"])
    }

    @Test
    fun `a 401 to a request with a token ends the session, a 401 without a token does not`() = runTest {
        reply(401, """{"error":"unauthorized"}""")
        caller.call { api.me() }
        assertTrue(tokens.isEmpty())

        token = "old-token"
        reply(401, """{"error":"session_expired"}""")
        caller.call { api.me() }
        assertEquals(listOf("old-token"), tokens)
    }
}

class RetryTest {
    private fun success() = ApiResult.Success(body = "ok", code = 200)

    @Test
    fun `a server hiccup is retried and the later answer wins`() = runTest {
        var calls = 0
        val result = retrying { if (++calls < 2) ApiResult.HttpError(503, null) else success() }

        assertEquals(2, calls)
        assertTrue(result is ApiResult.Success)
    }

    @Test
    fun `a timeout is retried once, then given up`() = runTest {
        var calls = 0
        val result = retrying { calls++; ApiResult.Failure(DataError.Timeout) }

        assertEquals(2, calls)
        assertEquals(DataError.Timeout, result.errorOrNull())
    }

    @Test
    fun `no connection, 4xx answers and successes are not repeated`() = runTest {
        var calls = 0
        retrying { calls++; ApiResult.Failure(DataError.NoConnection) }
        assertEquals(1, calls)
        retrying { calls++; ApiResult.HttpError(409, null) }
        assertEquals(2, calls)
        retrying { calls++; success() }
        assertEquals(3, calls)
    }
}
