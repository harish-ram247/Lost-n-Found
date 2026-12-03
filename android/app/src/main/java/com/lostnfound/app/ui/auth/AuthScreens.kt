package com.lostnfound.app.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostnfound.app.BuildConfig

@Composable
fun SignInScreen(vm: AuthViewModel) {
    val form by vm.form.collectAsStateWithLifecycle()
    AuthLayout {
        Text("LostnFound", style = MaterialTheme.typography.headlineLarge)
        Text(
            if (form.creatingAccount) "Create an account with your college email."
            else "Sign in with your college email.",
            style = MaterialTheme.typography.bodyLarge,
        )
        OutlinedTextField(
            value = form.email,
            onValueChange = vm::onEmailChange,
            label = { Text("Email") },
            placeholder = { Text("name@${BuildConfig.CAMPUS_EMAIL_DOMAIN}") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = form.password,
            onValueChange = vm::onPasswordChange,
            label = { Text("Password") },
            supportingText = if (form.creatingAccount) ({ Text("At least 8 characters") }) else null,
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { vm.submit() }),
            modifier = Modifier.fillMaxWidth(),
        )
        Messages(form.error, form.info)
        Button(onClick = vm::submit, enabled = !form.busy, modifier = Modifier.fillMaxWidth()) {
            if (form.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else Text(if (form.creatingAccount) "Create account" else "Sign in")
        }
        TextButton(onClick = vm::toggleMode, enabled = !form.busy) {
            Text(if (form.creatingAccount) "I already have an account" else "New here? Create an account")
        }
        if (!form.creatingAccount) {
            TextButton(onClick = vm::resetPassword, enabled = !form.busy) { Text("Forgot password") }
        }
    }
}

@Composable
fun VerifyEmailScreen(email: String, vm: AuthViewModel) {
    val form by vm.form.collectAsStateWithLifecycle()
    AuthLayout {
        Text("Verify your email", style = MaterialTheme.typography.headlineMedium)
        Text(
            "We sent a link to $email. Open it, then come back and tap the button below. " +
                "This proves the address belongs to you.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Messages(form.error, form.info)
        Button(onClick = vm::checkVerified, enabled = !form.busy, modifier = Modifier.fillMaxWidth()) {
            if (form.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else Text("I've verified my email")
        }
        OutlinedButton(onClick = vm::resendVerification, enabled = !form.busy, modifier = Modifier.fillMaxWidth()) {
            Text("Send the email again")
        }
        TextButton(onClick = vm::signOut, enabled = !form.busy) { Text("Use a different account") }
    }
}

@Composable
private fun Messages(error: String?, info: String?) {
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    info?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
}

@Composable
private fun AuthLayout(content: @Composable () -> Unit) {
    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { content() }
    }
}
