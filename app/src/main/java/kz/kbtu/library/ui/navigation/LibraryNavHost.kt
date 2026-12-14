package kz.kbtu.library.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import kz.kbtu.library.LibraryApplication
import kz.kbtu.library.model.isSignedIn
import kz.kbtu.library.ui.components.SignInRequired
import kz.kbtu.library.ui.screens.CatalogScreen
import kz.kbtu.library.ui.screens.DiscoverScreen
import kz.kbtu.library.ui.screens.ItemDetailScreen
import kz.kbtu.library.ui.screens.ItemFormScreen
import kz.kbtu.library.ui.screens.LoansScreen
import kz.kbtu.library.ui.screens.LoginScreen
import kz.kbtu.library.ui.screens.MembersScreen
import kz.kbtu.library.ui.screens.ProfileScreen
import kz.kbtu.library.ui.screens.RegisterScreen
import kz.kbtu.library.ui.screens.StatsScreen
import kz.kbtu.library.ui.viewmodel.AppViewModelProvider
import kz.kbtu.library.ui.viewmodel.CatalogViewModel
import kz.kbtu.library.ui.viewmodel.DiscoverViewModel
import kz.kbtu.library.ui.viewmodel.ItemDetailViewModel
import kz.kbtu.library.ui.viewmodel.ItemFormViewModel
import kz.kbtu.library.ui.viewmodel.LoansViewModel
import kz.kbtu.library.ui.viewmodel.LoginViewModel
import kz.kbtu.library.ui.viewmodel.MembersViewModel
import kz.kbtu.library.ui.viewmodel.ProfileViewModel
import kz.kbtu.library.ui.viewmodel.RegisterViewModel
import kz.kbtu.library.ui.viewmodel.StatsViewModel

// Which screen is shown for which route. Every screen gets its own ViewModel, created for its
// back stack entry; the screens themselves only receive state and lambdas.
@Composable
fun LibraryNavHost(
    navController: NavHostController,
    modifier: Modifier = Modifier
) {
    val container = (LocalContext.current.applicationContext as LibraryApplication).container
    val authState by container.authRepository.authState.collectAsStateWithLifecycle()
    val signedIn = authState.isSignedIn

    fun openItem(itemId: Int) = navController.navigate(Screen.ItemDetail.createRoute(itemId))
    fun openLogin() = navController.navigate(Screen.Login.route) { launchSingleTop = true }
    fun openRegister() = navController.navigate(Screen.Register.route) { launchSingleTop = true }

    // Protection of restricted screens: a guest (or a user whose session just ended) sees an invitation
    // to sign in instead of the screen. The server refuses these requests as well.
    @Composable
    fun Restricted(title: String, message: String, content: @Composable () -> Unit) {
        if (signedIn) content() else SignInRequired(title, message, onSignIn = ::openLogin, onCreateAccount = ::openRegister)
    }

    NavHost(
        navController = navController,
        startDestination = Screen.Catalog.route,
        modifier = modifier
    ) {
        composable(Screen.Catalog.route) {
            val viewModel: CatalogViewModel = viewModel(factory = AppViewModelProvider.Factory)
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            CatalogScreen(
                state = state,
                onQueryChange = viewModel::onQueryChange,
                onTypeFilterChange = viewModel::onTypeFilterChange,
                onOnlyAvailableChange = viewModel::onOnlyAvailableChange,
                onOnlySavedChange = viewModel::onOnlySavedChange,
                onRefresh = viewModel::refresh,
                onToggleSaved = viewModel::toggleSaved,
                onAddItem = { navController.navigate(Screen.ItemForm.createRoute()) },
                onSearchOnline = { navController.navigate(Screen.Discover.route) },
                onSignIn = ::openLogin,
                onBorrow = viewModel::borrow,
                onReturn = viewModel::returnItem,
                onItemClick = ::openItem
            )
        }

        composable(Screen.Members.route) {
            Restricted("Members are private", "Sign in to see readers, their loans and fines.") {
                val viewModel: MembersViewModel = viewModel(factory = AppViewModelProvider.Factory)
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                MembersScreen(
                    state = state,
                    onRefresh = viewModel::refresh,
                    onAddMember = viewModel::startAdding,
                    onRenameMember = viewModel::startRenaming,
                    onEditorNameChange = viewModel::onEditorNameChange,
                    onSaveEditor = viewModel::saveEditor,
                    onDismissEditor = viewModel::dismissEditor,
                    onDeleteMember = viewModel::deleteMember,
                    onReturn = viewModel::returnItem,
                    onPayFines = viewModel::payFines
                )
            }
        }

        composable(Screen.Loans.route) {
            Restricted("The loan desk needs an account", "Sign in to lend items, renew loans and manage reservations.") {
                val viewModel: LoansViewModel = viewModel(factory = AppViewModelProvider.Factory)
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                LoansScreen(
                    state = state,
                    onRefresh = viewModel::refresh,
                    onRenew = viewModel::renew,
                    onReturn = viewModel::returnItem,
                    onPickUp = viewModel::pickUp,
                    onCancelReservation = viewModel::cancelReservation,
                    onItemClick = ::openItem
                )
            }
        }

        composable(Screen.Stats.route) {
            val viewModel: StatsViewModel = viewModel(factory = AppViewModelProvider.Factory)
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            StatsScreen(state = state, onRefresh = viewModel::refresh, onSignIn = ::openLogin)
        }

        composable(Screen.Profile.route) {
            val viewModel: ProfileViewModel = viewModel(factory = AppViewModelProvider.Factory)
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            ProfileScreen(
                state = state,
                canNotify = container.notificationHelper::canNotify,
                onRefresh = viewModel::refresh,
                onSignIn = ::openLogin,
                onRegister = ::openRegister,
                onLogout = viewModel::logout,
                onEditName = viewModel::startEditing,
                onEditorNameChange = viewModel::onEditorNameChange,
                onSaveName = viewModel::saveName,
                onDismissEditor = viewModel::dismissEditor,
                onRemindersChange = viewModel::setRemindersEnabled,
                onCheckNow = viewModel::checkNow
            )
        }

        composable(Screen.Login.route) {
            val viewModel: LoginViewModel = viewModel(factory = AppViewModelProvider.Factory)
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            LoginScreen(
                state = state,
                onEmailChange = viewModel::onEmailChange,
                onPasswordChange = viewModel::onPasswordChange,
                onSubmit = viewModel::submit,
                onOpenRegister = {
                    navController.navigate(Screen.Register.route) {
                        popUpTo(Screen.Login.route) { inclusive = true }
                    }
                },
                onDone = { navController.popBackStack() }
            )
        }

        composable(Screen.Register.route) {
            val viewModel: RegisterViewModel = viewModel(factory = AppViewModelProvider.Factory)
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            RegisterScreen(
                state = state,
                onNameChange = viewModel::onNameChange,
                onEmailChange = viewModel::onEmailChange,
                onPasswordChange = viewModel::onPasswordChange,
                onConfirmChange = viewModel::onConfirmChange,
                onSubmit = viewModel::submit,
                onOpenLogin = {
                    navController.navigate(Screen.Login.route) {
                        popUpTo(Screen.Register.route) { inclusive = true }
                    }
                },
                onDone = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.ItemDetail.route,
            arguments = listOf(navArgument(Screen.ItemDetail.ARG_ITEM_ID) { type = NavType.IntType })
        ) { backStackEntry ->
            val viewModel: ItemDetailViewModel = viewModel(factory = AppViewModelProvider.Factory)
            val state by viewModel.uiState.collectAsStateWithLifecycle()

            // The item was deleted: leave the screen
            LaunchedEffect(viewModel) {
                viewModel.closeEvents.collect { navController.popBackStack() }
            }

            ItemDetailScreen(
                state = state,
                onToggleSaved = viewModel::toggleSaved,
                onSignIn = ::openLogin,
                onBorrow = viewModel::borrow,
                onReturn = viewModel::returnItem,
                onRenew = viewModel::renew,
                onReserve = viewModel::reserve,
                onCancelReservation = viewModel::cancelReservation,
                onEdit = {
                    val itemId = backStackEntry.arguments?.getInt(Screen.ItemDetail.ARG_ITEM_ID) ?: return@ItemDetailScreen
                    navController.navigate(Screen.ItemForm.createRoute(itemId))
                },
                onDelete = viewModel::deleteItem
            )
        }

        composable(Screen.Discover.route) {
            val viewModel: DiscoverViewModel = viewModel(factory = AppViewModelProvider.Factory)
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            DiscoverScreen(
                state = state,
                onQueryChange = viewModel::onQueryChange,
                onSearch = viewModel::search,
                onRetry = viewModel::retry,
                // The form opens pre-filled; saving it sends the book to the server
                onAddToCatalog = { book -> navController.navigate(Screen.ItemForm.createRoute(book)) }
            )
        }

        composable(
            route = Screen.ItemForm.route,
            arguments = listOf(navArgument(Screen.ItemForm.ARG_ITEM_ID) { type = NavType.IntType }) +
                Screen.ItemForm.optionalArguments.map { name ->
                    navArgument(name) {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                }
        ) {
            Restricted("Sign in to edit the catalog", "Only signed-in users can add or change items.") {
                val viewModel: ItemFormViewModel = viewModel(factory = AppViewModelProvider.Factory)
                val state by viewModel.uiState.collectAsStateWithLifecycle()

                // Saved: go back to where the form was opened from
                LaunchedEffect(viewModel) {
                    viewModel.closeEvents.collect { navController.popBackStack() }
                }

                ItemFormScreen(
                    state = state,
                    onTypeChange = viewModel::onTypeChange,
                    onTitleChange = viewModel::onTitleChange,
                    onYearChange = viewModel::onYearChange,
                    onAuthorChange = viewModel::onAuthorChange,
                    onPagesChange = viewModel::onPagesChange,
                    onGenreChange = viewModel::onGenreChange,
                    onIssueChange = viewModel::onIssueChange,
                    onMinutesChange = viewModel::onMinutesChange,
                    onSave = viewModel::save,
                    onCancel = { navController.popBackStack() }
                )
            }
        }
    }
}
