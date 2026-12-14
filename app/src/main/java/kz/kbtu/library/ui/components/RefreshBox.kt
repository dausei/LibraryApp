package kz.kbtu.library.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kz.kbtu.library.model.SyncStatus

// Wraps a scrolling list: pull down to ask the server again, and an "offline" banner on top
// when the last refresh failed (the list below then shows the saved data).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RefreshBox(
    sync: SyncStatus,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Column(modifier = modifier) {
        SyncBanner(status = sync, onRetry = onRefresh)
        PullToRefreshBox(
            isRefreshing = sync.isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.weight(1f),
            content = { content() }
        )
    }
}
