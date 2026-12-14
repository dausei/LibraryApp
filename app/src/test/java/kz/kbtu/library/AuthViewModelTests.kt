package kz.kbtu.library

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import kz.kbtu.library.data.repository.AuthRepository
import kz.kbtu.library.model.AuthResult
import kz.kbtu.library.model.AuthState
import kz.kbtu.library.model.DataError
import kz.kbtu.library.model.ItemResult
import kz.kbtu.library.model.ProfileResult
import kz.kbtu.library.model.UserProfile
import kz.kbtu.library.ui.Messenger
import kz.kbtu.library.ui.navigation.Screen
import kz.kbtu.library.ui.viewmodel.CatalogViewModel
import kz.kbtu.library.ui.viewmodel.ItemFormViewModel
import kz.kbtu.library.ui.viewmodel.LoginViewModel
import kz.kbtu.library.ui.viewmodel.RegisterViewModel
import androidx.lifecycle.SavedStateHandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class FakeAuthRepository : AuthRepository {
    val state = MutableStateFlow<AuthState>(AuthState.Guest)
    override val authState: StateFlow<AuthState> = state
    override val cachedProfile: Flow<UserProfile?> = MutableStateFlow(null)
    val calls = mutableListOf<String>()
    var result: AuthResult = AuthResult.Success(signedInUser)

    override suspend fun register(name: String, email: String, password: String): AuthResult {
        calls += "register:$name:$email"
        return result
    }

    override suspend fun login(email: String, password: String): AuthResult {
        calls += "login:$email"
        return result
    }

    override suspend fun logout() { calls += "logout" }
    override suspend fun onSessionRejected(token: String) = true
    override suspend fun refreshProfile(): ProfileResult = ProfileResult.Success(signedInUser)
    override suspend fun rename(name: String): ProfileResult = ProfileResult.Success(signedInUser.copy(name = name))
}

class LoginViewModelTest {
    @get:Rule val mainRule = MainDispatcherRule()
    private val auth = FakeAuthRepository()
    private val vm by lazy { LoginViewModel(auth) }

    @Test
    fun `an invalid form is not sent to the server`() {
        vm.onEmailChange("not-an-email")
        vm.submit()

        assertNotNull(vm.uiState.value.emailError)
        assertNotNull(vm.uiState.value.passwordError)
        assertTrue(auth.calls.isEmpty())
    }

    @Test
    fun `a correct sign-in finishes the screen`() = runTest {
        vm.onEmailChange("a@b.kz")
        vm.onPasswordChange("password1")
        vm.submit()

        assertEquals(listOf("login:a@b.kz"), auth.calls)
        assertTrue(vm.uiState.value.done)
        assertFalse(vm.uiState.value.isLoading)
    }

    @Test
    fun `wrong credentials show an error and keep the typed values`() = runTest {
        auth.result = AuthResult.InvalidCredentials
        vm.onEmailChange("a@b.kz")
        vm.onPasswordChange("password1")
        vm.submit()

        assertEquals("Wrong email or password", vm.uiState.value.formError)
        assertEquals("a@b.kz", vm.uiState.value.email)
        assertFalse(vm.uiState.value.done)

        vm.onPasswordChange("password12") // typing clears the error
        assertNull(vm.uiState.value.formError)
    }

    @Test
    fun `no network is explained to the user`() = runTest {
        auth.result = AuthResult.Failed(DataError.NoConnection)
        vm.onEmailChange("a@b.kz")
        vm.onPasswordChange("password1")
        vm.submit()

        assertTrue(vm.uiState.value.formError!!.contains("internet"))
    }
}

class RegisterViewModelTest {
    @get:Rule val mainRule = MainDispatcherRule()
    private val auth = FakeAuthRepository()
    private val vm by lazy { RegisterViewModel(auth) }

    private fun fill(password: String = "password1", confirm: String = password) {
        vm.onNameChange("Alex")
        vm.onEmailChange("alex@example.com")
        vm.onPasswordChange(password)
        vm.onConfirmChange(confirm)
    }

    @Test
    fun `every field is validated before sending`() {
        vm.submit()

        val s = vm.uiState.value
        assertNotNull(s.nameError)
        assertNotNull(s.emailError)
        assertNotNull(s.passwordError)
        assertTrue(auth.calls.isEmpty())
    }

    @Test
    fun `different passwords are caught on the phone`() {
        fill(confirm = "password2")
        vm.submit()

        assertEquals("Passwords do not match", vm.uiState.value.confirmError)
        assertTrue(auth.calls.isEmpty())
    }

    @Test
    fun `a taken email is shown under the email field`() = runTest {
        auth.result = AuthResult.EmailTaken
        fill()
        vm.submit()

        assertEquals("An account with this email already exists", vm.uiState.value.emailError)
        assertFalse(vm.uiState.value.done)
    }

    @Test
    fun `field errors from the server are placed under their fields`() = runTest {
        auth.result = AuthResult.Invalid(mapOf("password" to "too weak"))
        fill()
        vm.submit()

        assertEquals("too weak", vm.uiState.value.passwordError)
    }

    @Test
    fun `a valid form creates the account`() = runTest {
        fill()
        vm.submit()

        assertEquals(listOf("register:Alex:alex@example.com"), auth.calls)
        assertTrue(vm.uiState.value.done)
    }
}

class RolesAndOfflineTest {
    @get:Rule val mainRule = MainDispatcherRule()
    private val repository = FakeLibraryRepository()
    private val favorites = FakeFavoritesRepository(setOf(2))

    @Test
    fun `the catalog tells the screen who is looking`() = runTest {
        val auth = guest()
        val vm = CatalogViewModel(repository, favorites, auth, Messenger())
        collectIn(vm.uiState)
        assertFalse(vm.uiState.value.isSignedIn)

        auth.value = AuthState.SignedIn(signedInUser)
        assertTrue(vm.uiState.value.isSignedIn)
    }

    @Test
    fun `saved items can be filtered and survive without a network`() = runTest {
        repository.refreshResult = DataError.NoConnection
        repository.sync.value = kz.kbtu.library.model.SyncStatus(lastSyncedAt = NOW, error = DataError.NoConnection)
        val vm = CatalogViewModel(repository, favorites, guest(), Messenger())
        collectIn(vm.uiState)

        vm.onOnlySavedChange(true)

        val state = vm.uiState.value
        assertEquals(listOf("Dune"), state.entries.map { it.item.title })
        assertEquals(1, state.savedCount)
        // offline: the cache is still shown, with the error next to it
        assertEquals(DataError.NoConnection, state.sync.error)
        assertEquals(5, state.totalItems)
        assertFalse(state.isFirstLoadFailed)
    }

    @Test
    fun `toggling the heart adds and removes a saved item`() = runTest {
        val vm = CatalogViewModel(repository, favorites, guest(), Messenger())
        collectIn(vm.uiState)

        vm.toggleSaved(3)
        assertEquals(setOf(2, 3), favorites.saved.value)
        vm.toggleSaved(2)
        assertEquals(setOf(3), favorites.saved.value)
    }

    @Test
    fun `an empty cache with a failed first download is an error screen, not an empty catalog`() = runTest {
        repository.snapshot.value = repository.snapshot.value.copy(items = emptyList())
        repository.sync.value = kz.kbtu.library.model.SyncStatus(lastSyncedAt = null, error = DataError.NoConnection)
        val vm = CatalogViewModel(repository, favorites, guest(), Messenger())
        collectIn(vm.uiState)

        assertTrue(vm.uiState.value.isFirstLoadFailed)
        assertFalse(vm.uiState.value.isFirstLoad)
    }

    @Test
    fun `a server that rejects the item keeps the form open with the reason`() = runTest {
        repository.itemResult = ItemResult.Invalid(mapOf("year" to "Enter a year from 1000 to 2026"))
        val vm = ItemFormViewModel(
            repository, Messenger(), SavedStateHandle(mapOf(Screen.ItemForm.ARG_ITEM_ID to Screen.ItemForm.NEW))
        )
        vm.onTitleChange("Dune"); vm.onYearChange("1965"); vm.onAuthorChange("F"); vm.onPagesChange("5")

        vm.save()

        assertEquals("Enter a year from 1000 to 2026", vm.uiState.value.formError)
        assertFalse(vm.uiState.value.isSaving)
    }

    @Test
    fun `no network while saving keeps the form and says why`() = runTest {
        repository.itemResult = ItemResult.Failed(DataError.NoConnection)
        val vm = ItemFormViewModel(
            repository, Messenger(), SavedStateHandle(mapOf(Screen.ItemForm.ARG_ITEM_ID to Screen.ItemForm.NEW))
        )
        vm.onTitleChange("Dune"); vm.onYearChange("1965"); vm.onAuthorChange("F"); vm.onPagesChange("5")

        vm.save()

        assertTrue(vm.uiState.value.formError!!.contains("connection", ignoreCase = true))
        assertEquals("Dune", vm.uiState.value.title)
    }
}
