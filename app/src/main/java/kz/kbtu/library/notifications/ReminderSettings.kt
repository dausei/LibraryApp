package kz.kbtu.library.notifications

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// The user's own switch for background reminders (separate from the system permission) and a note
// about the last background check, so the Profile screen can show that the work really happens.
class ReminderSettings(context: Context) {

    private val prefs = context.getSharedPreferences("reminders", Context.MODE_PRIVATE)

    private val _enabled = MutableStateFlow(prefs.getBoolean(ENABLED, true))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun setEnabled(value: Boolean) {
        prefs.edit().putBoolean(ENABLED, value).apply()
        _enabled.value = value
    }

    // When the background check last ran and how many notifications it sent
    data class LastCheck(val at: Long, val sent: Int)

    private val _lastCheck = MutableStateFlow(
        prefs.getLong(LAST_CHECK_AT, 0L).takeIf { it > 0 }?.let { LastCheck(it, prefs.getInt(LAST_CHECK_SENT, 0)) }
    )
    val lastCheck: StateFlow<LastCheck?> = _lastCheck.asStateFlow()

    fun recordCheck(at: Long, sent: Int) {
        prefs.edit().putLong(LAST_CHECK_AT, at).putInt(LAST_CHECK_SENT, sent).apply()
        _lastCheck.value = LastCheck(at, sent)
    }

    private companion object {
        const val ENABLED = "enabled"
        const val LAST_CHECK_AT = "last_check_at"
        const val LAST_CHECK_SENT = "last_check_sent"
    }
}
