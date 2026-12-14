package kz.kbtu.library.data.remote

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import java.net.URI

// Android 17 (API 37) protects the user's local network: an app that targets it may not talk to
// private addresses (192.168.x.x, 10.x.x.x, the emulator's 10.0.2.2) until the user allows it.
// This matters while the backend runs on the developer's computer; a backend on the public
// internet (https://...) is not affected, so nothing is asked in that case.
object LocalNetworkAccess {
    const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

    // Is this address on a local network?
    fun isLocalHost(baseUrl: String): Boolean {
        val host = runCatching { URI(baseUrl).host }.getOrNull() ?: return false
        if (host == "localhost" || host.endsWith(".local")) return true
        val parts = host.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size != 4) return false
        return parts[0] == 10 ||
            (parts[0] == 192 && parts[1] == 168) ||
            (parts[0] == 172 && parts[1] in 16..31) ||
            parts[0] == 127
    }

    // True if the app must ask the user before it can reach the backend
    fun mustAsk(context: Context, baseUrl: String): Boolean =
        Build.VERSION.SDK_INT >= 37 &&
            isLocalHost(baseUrl) &&
            ContextCompat.checkSelfPermission(context, PERMISSION) != PackageManager.PERMISSION_GRANTED
}
