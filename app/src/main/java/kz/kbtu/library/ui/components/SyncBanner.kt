package kz.kbtu.library.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kz.kbtu.library.model.DataError
import kz.kbtu.library.model.SyncStatus
import kz.kbtu.library.ui.util.formatDateTime
import kz.kbtu.library.ui.util.shortMessage

// Tells the user that the screen shows saved data because the server could not be reached.
// The data is still usable: this is the offline mode.
@Composable
fun SyncBanner(
    status: SyncStatus,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val error = status.error ?: return
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val headline = if (error == DataError.NoConnection) "Offline" else error.shortMessage()
            val saved = status.lastSyncedAt?.let { "Showing saved data from ${formatDateTime(it)}" }
            Text(
                text = listOfNotNull(headline, saved).joinToString(". "),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onRetry, enabled = !status.isRefreshing) { Text("Retry") }
        }
    }
}
