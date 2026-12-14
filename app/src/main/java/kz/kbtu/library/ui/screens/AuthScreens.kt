package kz.kbtu.library.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kz.kbtu.library.ui.components.AuthField
import kz.kbtu.library.ui.viewmodel.LoginState
import kz.kbtu.library.ui.viewmodel.RegisterState

@Composable
fun LoginScreen(
    state: LoginState,
    onEmailChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onOpenRegister: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(state.done) { if (state.done) onDone() }

    Column(
        modifier = modifier.imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Welcome back", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Sign in to lend items, manage the catalog and sync your saved list.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        AuthField(state.email, onEmailChange, "Email", state.emailError, keyboardType = KeyboardType.Email, enabled = !state.isLoading)
        AuthField(
            state.password, onPasswordChange, "Password", state.passwordError,
            isPassword = true, imeAction = ImeAction.Done, onDone = onSubmit, enabled = !state.isLoading
        )
        state.formError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        SubmitButton("Sign in", state.isLoading, onSubmit)
        TextButton(onClick = onOpenRegister, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("No account yet? Create one")
        }
    }
}

@Composable
fun RegisterScreen(
    state: RegisterState,
    onNameChange: (String) -> Unit,
    onEmailChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onConfirmChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onOpenLogin: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(state.done) { if (state.done) onDone() }

    Column(
        modifier = modifier.imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Create your account", style = MaterialTheme.typography.headlineSmall)
        Text(
            "An account lets you run the lending desk and keeps your saved items on every device.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        AuthField(state.name, onNameChange, "Name", state.nameError, enabled = !state.isLoading)
        AuthField(state.email, onEmailChange, "Email", state.emailError, keyboardType = KeyboardType.Email, enabled = !state.isLoading)
        AuthField(state.password, onPasswordChange, "Password", state.passwordError, isPassword = true, enabled = !state.isLoading)
        AuthField(
            state.confirm, onConfirmChange, "Repeat password", state.confirmError,
            isPassword = true, imeAction = ImeAction.Done, onDone = onSubmit, enabled = !state.isLoading
        )
        Text(
            "At least 8 characters, with a letter and a digit.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        state.formError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        SubmitButton("Create account", state.isLoading, onSubmit)
        TextButton(onClick = onOpenLogin, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("Already have an account? Sign in")
        }
    }
}

// The button shows a spinner while the request runs and cannot be pressed twice
@Composable
private fun SubmitButton(label: String, isLoading: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = !isLoading, modifier = Modifier.fillMaxWidth()) {
        if (isLoading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(label)
    }
}
