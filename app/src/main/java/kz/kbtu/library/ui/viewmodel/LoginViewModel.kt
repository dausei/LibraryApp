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

class LoginViewModel(private val auth: AuthRepository) : ViewModel() {

    private val _state = MutableStateFlow(LoginState())
    val uiState: StateFlow<LoginState> = _state.asStateFlow()

    fun onEmailChange(value: String) = _state.update { it.copy(email = value.take(120), emailError = null, formError = null) }
    fun onPasswordChange(value: String) = _state.update { it.copy(password = value.take(72), passwordError = null, formError = null) }

    fun submit() {
        val current = _state.value
        if (current.isLoading) return
        val emailError = AuthValidator.email(current.email)
        val passwordError = "Enter your password".takeIf { current.password.isEmpty() }
        if (emailError != null || passwordError != null) {
            _state.update { it.copy(emailError = emailError, passwordError = passwordError) }
            return
        }
        _state.update { it.copy(isLoading = true, formError = null) }
        viewModelScope.launch {
            val result = auth.login(current.email, current.password)
            _state.update {
                when (result) {
                    is AuthResult.Success -> it.copy(isLoading = false, done = true)
                    AuthResult.InvalidCredentials -> it.copy(isLoading = false, formError = "Wrong email or password")
                    AuthResult.TooManyAttempts ->
                        it.copy(isLoading = false, formError = "Too many failed attempts. Try again in a few minutes")
                    AuthResult.EmailTaken -> it.copy(isLoading = false, formError = "Something went wrong. Try again")
                    is AuthResult.Invalid ->
                        it.copy(isLoading = false, formError = result.fields.values.firstOrNull() ?: "Check your input")
                    is AuthResult.Failed -> it.copy(isLoading = false, formError = result.error.userMessage())
                }
            }
        }
    }
}
