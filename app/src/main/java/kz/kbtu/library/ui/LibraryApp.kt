package kz.kbtu.library.ui

import android.os.Bundle
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kz.kbtu.library.model.isSignedIn
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kz.kbtu.library.LibraryApplication
import kz.kbtu.library.R
import kz.kbtu.library.ui.navigation.LibraryNavHost
import kz.kbtu.library.ui.navigation.Screen

// Screens shown in the bottom bar. forGuests = also visible without an account.
private enum class TopLevelTab(val screen: Screen, val label: String, @DrawableRes val icon: Int, val forGuests: Boolean) {
    CATALOG(Screen.Catalog, "Catalog", R.drawable.ic_library, true),
    MEMBERS(Screen.Members, "Members", R.drawable.ic_people, false),
    LOANS(Screen.Loans, "Loans", R.drawable.ic_loans, false),
    STATS(Screen.Stats, "Stats", R.drawable.ic_stats, true),
    PROFILE(Screen.Profile, "Account", R.drawable.ic_person, true)
}

private fun titleFor(route: String?, arguments: Bundle?): String = when (route) {
    Screen.Members.route -> "Members"
    Screen.Loans.route -> "Loans"
    Screen.Stats.route -> "Statistics"
    Screen.Profile.route -> "Account"
    Screen.Login.route -> "Sign in"
    Screen.Register.route -> "Create account"
    Screen.ItemDetail.route -> "Item details"
    Screen.Discover.route -> "Search online"
    Screen.ItemForm.route ->
        if (arguments?.getInt(Screen.ItemForm.ARG_ITEM_ID, Screen.ItemForm.NEW) == Screen.ItemForm.NEW) "Add item"
        else "Edit item"
    else -> "Library Manager"
}

// Top bar, bottom bar, Snackbar and the navigation host
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryApp(
    pendingRoute: String? = null,        // a screen to open, asked by a tapped notification
    onRouteHandled: () -> Unit = {}
) {
    val snackbarHostState = remember { SnackbarHostState() }

    // ViewModels send short messages to the Messenger; they are shown one after another
    val container = (LocalContext.current.applicationContext as LibraryApplication).container
    val messenger = container.messenger
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()
    val tabs = TopLevelTab.entries.filter { it.forGuests || authState.isSignedIn }
    LaunchedEffect(messenger) {
        // A newer message replaces the one on screen
        messenger.messages.collectLatest { text -> snackbarHostState.showSnackbar(text) }
    }

    // Keeps the back stack
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val currentTab = TopLevelTab.entries.find { it.screen.route == currentRoute }
    val isTopLevel = currentTab != null

    // A tapped notification asks for a screen
    LaunchedEffect(pendingRoute) {
        if (pendingRoute != null) {
            navController.navigate(pendingRoute) { launchSingleTop = true }
            onRouteHandled()
        }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(titleFor(currentRoute, backStackEntry?.arguments)) },
                navigationIcon = {
                    if (!isTopLevel) {
                        IconButton(onClick = { navController.navigateUp() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (isTopLevel) {
                NavigationBar {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = tab == currentTab,
                            onClick = {
                                navController.navigate(tab.screen.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Box(modifier = Modifier.widthIn(max = 720.dp).fillMaxSize()) {
                LibraryNavHost(navController = navController)
            }
        }
    }
}
