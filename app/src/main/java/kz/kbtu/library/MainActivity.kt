package kz.kbtu.library

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kz.kbtu.library.data.remote.LocalNetworkAccess
import kz.kbtu.library.notifications.NotificationHelper
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kz.kbtu.library.ui.LibraryApp
import kz.kbtu.library.ui.theme.LibraryTheme

class MainActivity : ComponentActivity() {

    // A notification that was tapped says which screen to open
    private var pendingRoute by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Android 17: allow talking to a backend on the local network. The catalog is refreshed after the answer.
        val askLocalNetwork = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                val container = (application as LibraryApplication).container
                lifecycleScope.launch { container.libraryRepository.refresh(force = true) }
            }
        }
        if (LocalNetworkAccess.mustAsk(this, BuildConfig.API_BASE_URL)) {
            askLocalNetwork.launch(LocalNetworkAccess.PERMISSION)
        }

        if (savedInstanceState == null) pendingRoute = intent.getStringExtra(NotificationHelper.EXTRA_ROUTE)
        setContent {
            LibraryTheme {
                LibraryApp(pendingRoute = pendingRoute, onRouteHandled = { pendingRoute = null })
            }
        }
    }

    // The app is already open when a notification is tapped
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(NotificationHelper.EXTRA_ROUTE)?.let { pendingRoute = it }
    }
}
