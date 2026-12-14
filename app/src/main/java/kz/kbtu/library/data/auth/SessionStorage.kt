package kz.kbtu.library.data.auth

import android.content.Context

// What survives an app restart: the token and who it belongs to
data class StoredSession(val token: String, val userId: Int, val name: String, val email: String)

interface SessionStorage {
    fun load(): StoredSession?
    fun save(session: StoredSession)
    fun clear()
}

// Keeps the session in the app's private SharedPreferences. The token is encrypted (KeystoreCipher).
class EncryptedSessionStorage(context: Context, private val cipher: KeystoreCipher = KeystoreCipher()) : SessionStorage {

    private val prefs = context.getSharedPreferences("session", Context.MODE_PRIVATE)

    override fun load(): StoredSession? {
        val token = prefs.getString(TOKEN, null)?.let(cipher::decrypt) ?: return null
        val userId = prefs.getInt(USER_ID, -1).takeIf { it >= 0 } ?: return null
        return StoredSession(
            token = token,
            userId = userId,
            name = prefs.getString(NAME, null).orEmpty(),
            email = prefs.getString(EMAIL, null).orEmpty()
        )
    }

    override fun save(session: StoredSession) {
        prefs.edit()
            .putString(TOKEN, cipher.encrypt(session.token))
            .putInt(USER_ID, session.userId)
            .putString(NAME, session.name)
            .putString(EMAIL, session.email)
            .apply()
    }

    override fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val TOKEN = "token"
        const val USER_ID = "user_id"
        const val NAME = "name"
        const val EMAIL = "email"
    }
}
