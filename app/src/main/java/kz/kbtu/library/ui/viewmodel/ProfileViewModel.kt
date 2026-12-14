package kz.kbtu.library.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kz.kbtu.library.data.repository.AuthRepository
import kz.kbtu.library.data.repository.FavoritesRepository
import kz.kbtu.library.data.sync.WorkManagerScheduler
import kz.kbtu.library.model.AuthState
import kz.kbtu.library.model.DataError
import kz.kbtu.library.model.ProfileResult
import kz.kbtu.library.model.UserProfile
import kz.kbtu.library.notifications.ReminderSettings
import kz.kbtu.library.ui.Messenger
import kz.kbtu.library.ui.util.shortMessage

// The name dialog
data class NameEditor(val name: String, val error: String? = null, val isSaving: Boolean = false)

data class ProfileUiState(
    val auth: AuthState = AuthState.Guest,
    val profile: UserProfile? = null,      // as the server described it (cached for offline)
    val isRefreshing: Boolean = false,
    val loadError: DataError? = null,      // the profile could not be loaded; the cached one is shown
    val remindersEnabled: Boolean = true,
    val lastCheck: ReminderSettings.LastCheck? = null,
    val editor: NameEditor? = null
)

class ProfileViewModel(
    private val auth: AuthRepository,
    private val favorites: FavoritesRepository,
    private val reminders: ReminderSettings,
    private val scheduler: WorkManagerScheduler,
    private val messenger: Messenger
) : ViewModel() {

    private val loading = MutableStateFlow(false)
    private val loadError = MutableStateFlow<DataError?>(null)
    private val editor = MutableStateFlow<NameEditor?>(null)

    private val remote = combine(loading, loadError, editor) { loading, error, editor -> Triple(loading, error, editor) }
    private val settings = combine(reminders.enabled, reminders.lastCheck) { enabled, last -> enabled to last }

    val uiState: StateFlow<ProfileUiState> = combine(
        auth.authState, auth.cachedProfile, remote, settings
    ) { state, cached, (loading, error, editor), (enabled, last) ->
        ProfileUiState(
            auth = state,
            profile = cached,
            isRefreshing = loading,
            loadError = error,
            remindersEnabled = enabled,
            lastCheck = last,
            editor = editor
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProfileUiState())

    init {
        // Load the profile whenever somebody is signed in: when the screen opens already signed in,
        // and also right after signing in (this ViewModel may have been created while a guest)
        viewModelScope.launch {
            auth.authState.map { it is AuthState.SignedIn }.distinctUntilChanged().filter { it }.collect { refresh() }
        }
    }

    // Downloads the real profile from the server (shown when the screen opens and on pull to refresh)
    fun refresh() {
        if (auth.authState.value !is AuthState.SignedIn || loading.value) return
        loading.value = true
        viewModelScope.launch {
            when (val result = auth.refreshProfile()) {
                is ProfileResult.Success -> loadError.value = null
                is ProfileResult.Invalid -> loadError.value = DataError.Unknown
                is ProfileResult.Failed -> loadError.value = result.error
            }
            loading.value = false
            favorites.sync() // the saved-items count comes from the server too
        }
    }

    fun logout() {
        viewModelScope.launch {
            auth.logout()
            messenger.show("Signed out")
        }
    }

    fun setRemindersEnabled(value: Boolean) = reminders.setEnabled(value)

    // Runs the background check now instead of waiting for the schedule
    fun checkNow() {
        scheduler.checkNow()
        messenger.show("Checking now. A notification appears if something needs attention")
    }

    // ---- Changing the name ----

    fun startEditing() {
        editor.value = NameEditor(uiState.value.profile?.name ?: (auth.authState.value as? AuthState.SignedIn)?.user?.name.orEmpty())
    }

    fun onEditorNameChange(value: String) = editor.update { it?.copy(name = value.take(40), error = null) }

    fun dismissEditor() { editor.value = null }

    fun saveName() {
        val current = editor.value ?: return
        AuthValidator.name(current.name)?.let { message ->
            editor.update { it?.copy(error = message) }
            return
        }
        editor.update { it?.copy(isSaving = true) }
        viewModelScope.launch {
            when (val result = auth.rename(current.name)) {
                is ProfileResult.Success -> {
                    editor.value = null
                    messenger.show("Name changed to \"${result.profile.name}\"")
                }
                is ProfileResult.Invalid ->
                    editor.update { it?.copy(isSaving = false, error = result.fields["name"] ?: "Check the name") }
                is ProfileResult.Failed ->
                    editor.update { it?.copy(isSaving = false, error = result.error.shortMessage()) }
            }
        }
    }
}
