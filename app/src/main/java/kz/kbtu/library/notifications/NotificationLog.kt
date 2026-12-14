package kz.kbtu.library.notifications

import android.content.Context

// Remembers which reminders were already shown, so the same one is not shown at every check
interface NotificationLog {
    fun wasShown(key: String): Boolean
    fun markShown(key: String)

    // Forget keys that are no longer relevant (a returned loan), so the log does not grow forever
    fun keepOnly(relevantKeys: Set<String>)
}

class PrefsNotificationLog(context: Context) : NotificationLog {
    private val prefs = context.getSharedPreferences("notification_log", Context.MODE_PRIVATE)

    override fun wasShown(key: String): Boolean = key in shown()

    override fun markShown(key: String) {
        prefs.edit().putStringSet(KEYS, shown() + key).apply()
    }

    override fun keepOnly(relevantKeys: Set<String>) {
        val kept = shown().filter { it in relevantKeys }.toSet()
        if (kept.size != shown().size) prefs.edit().putStringSet(KEYS, kept).apply()
    }

    // getStringSet returns the live set of the preferences: always copy it before changing
    private fun shown(): Set<String> = prefs.getStringSet(KEYS, emptySet()).orEmpty().toSet()

    private companion object {
        const val KEYS = "keys"
    }
}
