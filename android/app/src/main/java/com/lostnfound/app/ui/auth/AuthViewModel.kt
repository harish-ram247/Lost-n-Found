package com.lostnfound.app.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostnfound.app.BuildConfig
import com.lostnfound.app.data.AuthRepository
import com.lostnfound.app.data.DeviceRegistrar
import com.lostnfound.app.data.AuthState
import com.lostnfound.app.data.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AuthForm(
    val email: String = "",
    val password: String = "",
    val creatingAccount: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val info: String? = null,
)

/** Backs the sign-in, sign-up and verify-email screens. */
@dagger.hilt.android.lifecycle.HiltViewModel
class AuthViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val devices: DeviceRegistrar,
) : ViewModel() {

    val authState: StateFlow<AuthState> = auth.state

    private val _form = MutableStateFlow(AuthForm())
    val form: StateFlow<AuthForm> = _form.asStateFlow()

    fun onEmailChange(value: String) = _form.update { it.copy(email = value, error = null) }

    fun onPasswordChange(value: String) = _form.update { it.copy(password = value, error = null) }

    fun toggleMode() = _form.update { it.copy(creatingAccount = !it.creatingAccount, error = null, info = null) }

    fun submit() {
        val f = _form.value
        val problem = validate(f.email.trim(), f.password, f.creatingAccount)
        if (problem != null) {
            _form.update { it.copy(error = problem) }
            return
        }
        run {
            if (f.creatingAccount) auth.signUp(f.email, f.password) else auth.signIn(f.email, f.password)
            _form.update { it.copy(password = "") }
        }
    }

    fun resetPassword() {
        val email = _form.value.email.trim()
        if (!email.contains('@')) {
            _form.update { it.copy(error = "Enter your email first, then tap \"Forgot password\".") }
            return
        }
        run {
            auth.sendPasswordReset(email)
            _form.update { it.copy(info = "If an account exists for $email, a reset link is on its way.") }
        }
    }

    fun resendVerification() = run {
        auth.resendVerification()
        _form.update { it.copy(info = "Sent. Check your inbox and spam folder.") }
    }

    fun checkVerified() = run {
        if (!auth.checkVerified()) {
            _form.update { it.copy(info = "Not verified yet. Open the link in the email, then try again.") }
        }
    }

    /** Signed in (or the app started signed in): make sure the server can notify this device. */
    fun registerDevice() {
        viewModelScope.launch { devices.register() }
    }

    /**
     * Stops notifications to this phone first, while the sign-in token still works,
     * so the next person to use the phone doesn't get this account's notifications.
     */
    fun signOut() {
        if (_form.value.busy) return
        _form.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                devices.unregister() // time-limited and never throws
            } finally {
                auth.signOut()
                _form.value = AuthForm()
            }
        }
    }

    /** Runs a Firebase call, showing a spinner and turning failures into a message. */
    private fun run(block: suspend () -> Unit) {
        if (_form.value.busy) return
        _form.update { it.copy(busy = true, error = null, info = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _form.update { it.copy(error = e.userMessage()) }
            } finally {
                _form.update { it.copy(busy = false) }
            }
        }
    }

    companion object {
        /** Client-side checks give quick feedback; the server enforces the real rules. */
        fun validate(email: String, password: String, creatingAccount: Boolean): String? {
            val domain = BuildConfig.CAMPUS_EMAIL_DOMAIN
            return when {
                !email.contains('@') -> "Enter your email address."
                !email.endsWith("@$domain", ignoreCase = true) -> "Use your @$domain email."
                password.isEmpty() -> "Enter your password."
                creatingAccount && password.length < 8 -> "Use a password of at least 8 characters."
                else -> null
            }
        }
    }
}
