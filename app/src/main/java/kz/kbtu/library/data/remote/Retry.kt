package kz.kbtu.library.data.remote

import kotlinx.coroutines.delay
import kz.kbtu.library.model.DataError

// Repeats a READ request that failed for a reason that may pass: the server was too slow (timeout)
// or had a hiccup (5xx). Waits a little longer before every new attempt. "No connection" is not
// repeated here: without a network another attempt a second later is pointless, the user (or
// WorkManager later) retries instead. Never use this for requests that change data.
suspend fun <T> retrying(
    attempts: Int = 2,
    firstDelayMs: Long = 400,
    block: suspend () -> ApiResult<T>
): ApiResult<T> {
    var wait = firstDelayMs
    var result = block()
    repeat(attempts - 1) {
        if (!result.isWorthRetrying()) return result
        delay(wait)
        wait *= 3
        result = block()
    }
    return result
}

private fun ApiResult<*>.isWorthRetrying(): Boolean = when (this) {
    is ApiResult.Success -> false
    is ApiResult.HttpError -> code in 500..599
    is ApiResult.Failure -> error == DataError.Timeout
}
