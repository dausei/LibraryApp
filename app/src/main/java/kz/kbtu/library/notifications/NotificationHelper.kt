package kz.kbtu.library.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kz.kbtu.library.MainActivity
import kz.kbtu.library.R
import kz.kbtu.library.ui.navigation.Screen

// Notification channels (since Android 8 the user can mute each kind separately in the system
// settings), the permission check (Android 13+) and building the notifications.
class NotificationHelper(private val context: Context) {

    // Called once at app start; creating an existing channel again does nothing
    fun createChannels() {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_DUE, "Due dates", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Loans that are overdue or due soon"
                },
                NotificationChannel(CHANNEL_HOLDS, "Reservations", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "An item is ready for the member who reserved it"
                },
                NotificationChannel(CHANNEL_SAVED, "Saved items", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "An item you saved is available again"
                }
            )
        )
    }

    // Android 13+ asks the user for permission at run time; older versions grant it at install.
    // The user can also switch notifications off for the whole app in the system settings.
    fun canNotify(): Boolean {
        val permitted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        return permitted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    // Shows the reminder. Tapping it opens the app on the relevant screen. Returns false if not allowed.
    @SuppressLint("MissingPermission") // canNotify() checks it
    fun show(reminder: Reminder): Boolean {
        if (!canNotify()) return false

        val route = when (reminder.kind) {
            ReminderKind.OVERDUE, ReminderKind.DUE_SOON, ReminderKind.HOLD_READY -> Screen.Loans.route
            ReminderKind.SAVED_AVAILABLE -> reminder.itemId?.let { Screen.ItemDetail.createRoute(it) } ?: Screen.Catalog.route
        }
        val intent = Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_ROUTE, route)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(
            context, reminder.key.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val channel = when (reminder.kind) {
            ReminderKind.OVERDUE, ReminderKind.DUE_SOON -> CHANNEL_DUE
            ReminderKind.HOLD_READY -> CHANNEL_HOLDS
            ReminderKind.SAVED_AVAILABLE -> CHANNEL_SAVED
        }
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_library)
            .setContentTitle(reminder.title)
            .setContentText(reminder.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reminder.text))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context).notify(reminder.key.hashCode(), notification)
        return true
    }

    companion object {
        const val CHANNEL_DUE = "due_dates"
        const val CHANNEL_HOLDS = "reservations"
        const val CHANNEL_SAVED = "saved_items"

        // MainActivity reads this extra to open the screen the notification is about
        const val EXTRA_ROUTE = "route"
    }
}
