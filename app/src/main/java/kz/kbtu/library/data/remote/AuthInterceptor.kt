package kz.kbtu.library.data.remote

import okhttp3.Interceptor
import okhttp3.Response

// Adds "Authorization: Bearer <token>" to every request of a signed-in user.
// If the server answers 401 to a request that carried a token, the session is no longer valid
// (expired or ended on another device): onSessionRejected signs the user out.
class AuthInterceptor(
    private val currentToken: () -> String?,
    private val onSessionRejected: (rejectedToken: String) -> Unit
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val token = currentToken()
        val request = if (token == null) chain.request()
        else chain.request().newBuilder().header("Authorization", "Bearer $token").build()

        val response = chain.proceed(request)
        if (token != null && response.code == 401) onSessionRejected(token)
        return response
    }
}
