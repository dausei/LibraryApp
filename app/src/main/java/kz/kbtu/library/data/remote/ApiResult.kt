package kz.kbtu.library.data.remote

import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kz.kbtu.library.model.DataError
import retrofit2.Response

// Everything that can come back from one request, as plain values (no exceptions to forget to catch)
sealed class ApiResult<out T> {
    // 2xx. body is null for "204 No Content" and for "304 Not Modified" (check code).
    data class Success<T>(val body: T?, val code: Int, val etag: String? = null) : ApiResult<T>()

    // The server answered with an error code (400, 401, 404, 409, 5xx) and maybe a JSON explanation
    data class HttpError(val code: Int, val error: ApiErrorDto?) : ApiResult<Nothing>()

    // No usable answer at all: no network, timeout, unreadable JSON
    data class Failure(val error: DataError) : ApiResult<Nothing>()
}

// Error code -> what the UI can say about it
fun ApiResult.HttpError.toDataError(): DataError =
    if (code == 401) DataError.Unauthorized else DataError.Server(code)

// An answer that is not a success, as a DataError (null for a success)
fun ApiResult<*>.errorOrNull(): DataError? = when (this) {
    is ApiResult.Success -> null
    is ApiResult.HttpError -> toDataError()
    is ApiResult.Failure -> error
}

// Runs a Retrofit call and turns every outcome into an ApiResult. Never throws, except for
// cancellation (a cancelled coroutine must stay cancelled).
class ApiCaller(private val json: Json) {

    suspend fun <T> call(block: suspend () -> Response<T>): ApiResult<T> =
        try {
            val response = block()
            when {
                response.isSuccessful -> ApiResult.Success(response.body(), response.code(), response.headers()["ETag"])
                response.code() == 304 -> ApiResult.Success(null, 304, response.headers()["ETag"])
                else -> ApiResult.HttpError(response.code(), parseError(response))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            ApiResult.Failure(DataError.Timeout)
        } catch (e: IOException) {
            ApiResult.Failure(DataError.NoConnection)
        } catch (e: SerializationException) {
            ApiResult.Failure(DataError.InvalidResponse)
        } catch (e: Exception) {
            ApiResult.Failure(DataError.Unknown)
        }

    private fun parseError(response: Response<*>): ApiErrorDto? =
        try {
            response.errorBody()?.string()?.takeIf { it.isNotBlank() }?.let { json.decodeFromString<ApiErrorDto>(it) }
        } catch (e: Exception) {
            null
        }
}
