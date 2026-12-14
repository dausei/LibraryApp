package kz.kbtu.library.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kz.kbtu.library.data.repository.AuthRepository
import kz.kbtu.library.model.AuthResult
import kz.kbtu.library.ui.util.userMessage

class RegisterViewModel(private val auth: AuthRepository) : ViewModel() {

    private val _state = MutableStateFlow(RegisterState())
    val uiState: StateFlow<RegisterState> = _state.asStateFlow()

    fun onNameChange(value: String) = _state.update { it.copy(name = value.take(40), nameError = null, formError = null) }
    fun onEmailChange(value: String) = _state.update { it.copy(email = value.take(120), emailError = null, formError = null) }
    fun onPasswordChange(value: String) = _state.update { it.copy(password = value.take(72), passwordError = null, formError = null) }
    fun onConfirmChange(value: String) = _state.update { it.copy(confirm = value.take(72), confirmError = null, formError = null) }

    fun submit() {
        val s = _state.value
        if (s.isLoading) return
        val nameError = AuthValidator.name(s.name)
        val emailError = AuthValidator.email(s.email)
        val passwordError = AuthValidator.newPassword(s.password)
        val confirmError = AuthValidator.confirmation(s.password, s.confirm)
        if (listOf(nameError, emailError, passwordError, confirmError).any { it != null }) {
            _state.update {
                it.copy(nameError = nameError, emailError = emailError, passwordError = passwordError, confirmError = confirmError)
            }
            return
        }
        _state.update { it.copy(isLoading = true, formError = null) }
        viewModelScope.launch {
            val result = auth.register(s.name, s.email, s.password)
            _state.update {
                when (result) {
                    is AuthResult.Success -> it.copy(isLoading = false, done = true)
                    AuthResult.EmailTaken -> it.copy(isLoading = false, emailError = "An account with this email already exists")
                    is AuthResult.Invalid -> it.copy(
                        isLoading = false,
                        nameError = result.fields["name"],
                        emailError = result.fields["email"],
                        passwordError = result.fields["password"]
                    )
                    AuthResult.InvalidCredentials, AuthResult.TooManyAttempts ->
                        it.copy(isLoading = false, formError = "Something went wrong. Try again")
                    is AuthResult.Failed -> it.copy(isLoading = false, formError = result.error.userMessage())
                }
            }
        }
    }
}
