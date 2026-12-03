package com.lostnfound.app.data

import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

sealed interface AuthState {
    /** Firebase hasn't reported yet whether someone is signed in. */
    data object Loading : AuthState
    data object SignedOut : AuthState
    /** Signed up, but hasn't clicked the link in the verification email yet. */
    data class NeedsVerification(val email: String) : AuthState
    data class SignedIn(val email: String) : AuthState
}

/** Wraps Firebase Auth: who is signed in, and the actions that change it. */
@Singleton
class AuthRepository @Inject constructor(private val auth: FirebaseAuth) {

    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    val state: StateFlow<AuthState> = _state.asStateFlow()

    init {
        // Fires on sign-in and sign-out, and once at startup with the saved session.
        auth.addAuthStateListener { refresh() }
    }

    suspend fun signIn(email: String, password: String) {
        auth.signInWithEmailAndPassword(email.trim(), password).await()
        refresh()
    }

    suspend fun signUp(email: String, password: String) {
        val result = auth.createUserWithEmailAndPassword(email.trim(), password).await()
        result.user?.sendEmailVerification()?.await()
        refresh()
    }

    suspend fun resendVerification() {
        auth.currentUser?.sendEmailVerification()?.await()
    }

    /**
     * Call after the user clicks the verification link. Reloads the user from Firebase,
     * then forces a new ID token: the old token still says email_verified=false, and the
     * server would keep rejecting it until it expired.
     */
    suspend fun checkVerified(): Boolean {
        val user = auth.currentUser ?: return false
        user.reload().await()
        val verified = auth.currentUser?.isEmailVerified == true
        if (verified) auth.currentUser?.getIdToken(true)?.await()
        refresh()
        return verified
    }

    suspend fun sendPasswordReset(email: String) {
        auth.sendPasswordResetEmail(email.trim()).await()
    }

    fun signOut() {
        auth.signOut()
        refresh()
    }

    private fun refresh() {
        _state.value = stateOf(auth.currentUser)
    }

    private fun stateOf(user: FirebaseUser?): AuthState = when {
        user == null -> AuthState.SignedOut
        !user.isEmailVerified -> AuthState.NeedsVerification(user.email.orEmpty())
        else -> AuthState.SignedIn(user.email.orEmpty())
    }
}

/**
 * Adds "Authorization: Bearer <Firebase ID token>" to every API request.
 * Firebase caches the token and refreshes it shortly before it expires (about an hour).
 */
class AuthTokenInterceptor @Inject constructor(private val auth: FirebaseAuth) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val user = auth.currentUser ?: return chain.proceed(chain.request())
        val token = try {
            // OkHttp runs this on a background thread, so waiting here doesn't freeze the UI.
            Tasks.await(user.getIdToken(false), 10, TimeUnit.SECONDS).token
        } catch (e: Exception) {
            throw IOException("Couldn't get a sign-in token", e)
        }
        val request = chain.request().newBuilder()
            .header("Authorization", "Bearer $token")
            .build()
        return chain.proceed(request)
    }
}
