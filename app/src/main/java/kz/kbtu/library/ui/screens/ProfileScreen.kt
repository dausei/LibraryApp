package kz.kbtu.library.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kz.kbtu.library.model.AuthState
import kz.kbtu.library.model.UserProfile
import kz.kbtu.library.ui.components.ConfirmDialog
import kz.kbtu.library.ui.components.SectionTitle
import kz.kbtu.library.ui.util.formatDate
import kz.kbtu.library.ui.util.formatDateTime
import kz.kbtu.library.ui.util.shortMessage
import kz.kbtu.library.ui.viewmodel.ProfileUiState

// Account screen. Guests see what an account adds; signed-in users see their profile from the server.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    state: ProfileUiState,
    canNotify: () -> Boolean,
    onRefresh: () -> Unit,
    onSignIn: () -> Unit,
    onRegister: () -> Unit,
    onLogout: () -> Unit,
    onEditName: () -> Unit,
    onEditorNameChange: (String) -> Unit,
    onSaveName: () -> Unit,
    onDismissEditor: () -> Unit,
    onRemindersChange: (Boolean) -> Unit,
    onCheckNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showLogoutDialog by rememberSaveable { mutableStateOf(false) }

    // Opening the screen (also coming back to the tab) loads the profile from the server again
    LaunchedEffect(Unit) { onRefresh() }

    PullToRefreshBox(
        isRefreshing = state.isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            when (val auth = state.auth) {
                AuthState.Guest -> GuestCard(onSignIn, onRegister)
                is AuthState.SignedIn -> {
                    // The cached server profile is richer than the stored session; show it when we have it
                    val user = state.profile ?: auth.user
                    AccountCard(user, state.isRefreshing, state.loadError?.shortMessage(), onEditName)
                }
            }

            SectionTitle("Notifications")
            NotificationsCard(
                signedIn = state.auth is AuthState.SignedIn,
                enabled = state.remindersEnabled,
                lastCheck = state.lastCheck,
                canNotify = canNotify,
                onEnabledChange = onRemindersChange,
                onCheckNow = onCheckNow
            )

            if (state.auth is AuthState.SignedIn) {
                OutlinedButton(
                    onClick = { showLogoutDialog = true },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Sign out", color = MaterialTheme.colorScheme.error) }
            }
        }
    }

    if (showLogoutDialog) {
        ConfirmDialog(
            title = "Sign out?",
            message = "Your saved items are kept on your account and come back when you sign in again.",
            confirmLabel = "Sign out",
            onConfirm = {
                showLogoutDialog = false
                onLogout()
            },
            onDismiss = { showLogoutDialog = false }
        )
    }

    state.editor?.let { editor ->
        AlertDialog(
            onDismissRequest = onDismissEditor,
            title = { Text("Change name") },
            text = {
                OutlinedTextField(
                    value = editor.name,
                    onValueChange = onEditorNameChange,
                    label = { Text("Name") },
                    singleLine = true,
                    isError = editor.error != null,
                    supportingText = editor.error?.let { { Text(it) } },
                    enabled = !editor.isSaving
                )
            },
            confirmButton = { TextButton(onClick = onSaveName, enabled = !editor.isSaving) { Text("Save") } },
            dismissButton = { TextButton(onClick = onDismissEditor) { Text("Cancel") } }
        )
    }
}

@Composable
private fun GuestCard(onSignIn: () -> Unit, onRegister: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Guest", style = MaterialTheme.typography.titleLarge)
            Text(
                "You can browse and search the catalog, see what is available, save items and read the statistics.",
                style = MaterialTheme.typography.bodyMedium
            )
            Text("With an account you can also:", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
            listOf(
                "Lend, return, renew and reserve items",
                "Add, edit and delete catalog items",
                "Register readers and collect fines",
                "Keep your saved list on every device",
                "Get reminders about due dates"
            ).forEach { Text("•  $it", style = MaterialTheme.typography.bodyMedium) }
            Button(onClick = onSignIn, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Sign in") }
            OutlinedButton(onClick = onRegister, modifier = Modifier.fillMaxWidth()) { Text("Create an account") }
        }
    }
}

@Composable
private fun AccountCard(user: UserProfile, isRefreshing: Boolean, loadError: String?, onEditName: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(
                    modifier = Modifier.size(56.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        user.name.firstOrNull()?.uppercase() ?: "?",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(user.name, style = MaterialTheme.typography.titleLarge)
                    Text(user.email, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (user.createdAt > 0) {
                        Text(
                            "Member since ${formatDate(user.createdAt)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                TextButton(onClick = onEditName) { Text("Edit") }
            }
            if (user.createdAt > 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Counter(user.itemsAdded, "Items added", Modifier.weight(1f))
                    Counter(user.loansIssued, "Loans issued", Modifier.weight(1f))
                    Counter(user.savedItems, "Saved", Modifier.weight(1f))
                }
            } else if (isRefreshing) {
                Text("Loading your profile...", style = MaterialTheme.typography.bodyMedium)
            }
            loadError?.let {
                Text(
                    "Could not update the profile: $it. Pull down to try again.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun Counter(value: Int, label: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value.toString(), style = MaterialTheme.typography.headlineSmall)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// Reminders: the app's own switch + the system permission (Android 13+) + a button to run the check now
@Composable
private fun NotificationsCard(
    signedIn: Boolean,
    enabled: Boolean,
    lastCheck: kz.kbtu.library.notifications.ReminderSettings.LastCheck?,
    canNotify: () -> Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onCheckNow: () -> Unit
) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(canNotify()) }
    var deniedOnce by rememberSaveable { mutableStateOf(false) }

    // The user may change the permission in the system settings: check again when coming back
    LifecycleResumeEffect(Unit) {
        allowed = canNotify()
        onPauseOrDispose { }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = canNotify()
        if (!granted) deniedOnce = true
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Reminders", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (signedIn) "Overdue loans, items due soon, reservations ready for pickup, saved items back on the shelf."
                        else "Tells you when an item you saved is back on the shelf.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = enabled, onCheckedChange = onEnabledChange)
            }

            if (enabled && !allowed) {
                Text(
                    if (deniedOnce) "Notifications are blocked for this app. Allow them in the system settings."
                    else "Allow notifications so reminders can reach you.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
                Button(
                    onClick = {
                        // After a refusal Android may not show the dialog again: send the user to the settings page
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !deniedOnce) {
                            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            context.startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (deniedOnce) "Open settings" else "Allow notifications") }
            }

            lastCheck?.let {
                Text(
                    "Last check: ${formatDateTime(it.at)} · ${it.sent} sent",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(onClick = onCheckNow, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text("Check now") }
        }
    }
}
