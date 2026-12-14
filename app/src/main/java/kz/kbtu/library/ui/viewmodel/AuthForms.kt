package kz.kbtu.library.ui.viewmodel

// Checks done on the phone before anything is sent (the server checks the same rules again).
// null = the field is fine.
object AuthValidator {
    private val EMAIL = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$")

    fun name(value: String): String? =
        "Name must be 2 to 40 characters".takeIf { value.trim().length !in 2..40 }

    fun email(value: String): String? =
        "Enter a valid email address".takeIf { !EMAIL.matches(value.trim()) }

    fun newPassword(value: String): String? = when {
        value.length < 8 -> "Use at least 8 characters"
        value.length > 72 -> "At most 72 characters"
        value.none(Char::isLetter) || value.none(Char::isDigit) -> "Include a letter and a digit"
        else -> null
    }

    fun confirmation(password: String, confirm: String): String? =
        "Passwords do not match".takeIf { password != confirm }
}

data class LoginState(
    val email: String = "",
    val password: String = "",
    val emailError: String? = null,
    val passwordError: String? = null,
    val formError: String? = null, // wrong password, no network...
    val isLoading: Boolean = false,
    val done: Boolean = false
)

data class RegisterState(
    val name: String = "",
    val email: String = "",
    val password: String = "",
    val confirm: String = "",
    val nameError: String? = null,
    val emailError: String? = null,
    val passwordError: String? = null,
    val confirmError: String? = null,
    val formError: String? = null,
    val isLoading: Boolean = false,
    val done: Boolean = false
)
