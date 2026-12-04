package com.lostnfound.app.data

import android.util.Log
import com.google.firebase.installations.FirebaseInstallations
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.HTTP
import retrofit2.http.PUT
import javax.inject.Inject
import javax.inject.Singleton

// Push notifications (decision 0017). FCM addresses each app install by its Firebase
// Installation ID (FID). The server stores this install's FID under the signed-in account.

@Serializable
data class DeviceRequest(val fid: String)

/** The device endpoints, separate from LostnFoundApi so tests can fake just these two calls. */
interface DeviceApi {
    @PUT("api/me/devices")
    suspend fun register(@Body request: DeviceRequest): Response<Unit>

    /** DELETE with a body: the FID stays out of the URL, and so out of server access logs. */
    @HTTP(method = "DELETE", path = "api/me/devices", hasBody = true)
    suspend fun unregister(@Body request: DeviceRequest): Response<Unit>
}

/** This install's FCM registration. An interface so tests don't need Firebase. */
interface PushRegistration {
    /** This install's ID. Stays the same until the app is reinstalled, its data cleared, or [reset]. */
    suspend fun installationId(): String

    /** Makes sure FCM can deliver to this install. FCM then calls PushService.onRegistered. */
    suspend fun register()

    /**
     * Stops delivery to this install for good: unregisters from FCM, then deletes the FID so the
     * next sign-in gets a new one. Without the delete, FCM's auto-init would register the same FID
     * again at the next app start, and a server that missed the sign-out could still reach it.
     */
    suspend fun reset()
}

class FirebasePushRegistration @Inject constructor() : PushRegistration {
    override suspend fun installationId(): String = FirebaseInstallations.getInstance().id.await()

    override suspend fun register() {
        FirebaseMessaging.getInstance().register().await()
    }

    override suspend fun reset() {
        FirebaseMessaging.getInstance().unregister().await()
        FirebaseInstallations.getInstance().delete().await()
    }
}

/** Whether someone with a verified email is signed in, i.e. whether the server will accept a call. */
fun interface SignedInCheck {
    fun isSignedIn(): Boolean
}

/**
 * Keeps the server's list of this user's devices right. Everything here is best effort:
 * notifications failing to register must never stop someone signing in or out.
 */
@Singleton
class DeviceRegistrar @Inject constructor(
    private val api: DeviceApi,
    private val fcm: PushRegistration,
    private val signedIn: SignedInCheck,
) {

    /** After sign-in and at each app start. Returns false if it didn't work (it's tried again next start). */
    suspend fun register(): Boolean {
        // Even if FCM registration fails now, auto-init retries it; the server should still know the FID.
        attempt("FCM register") { fcm.register() }
        return attempt("register") { api.register(DeviceRequest(fcm.installationId())).ensureOk() }
    }

    /**
     * FCM registered this install (at app start, after register(), or with a new FID after a
     * reinstall or cleared data). Tell the server, if someone is signed in.
     */
    suspend fun onRegistered(fid: String): Boolean {
        if (!signedIn.isSignedIn()) return false
        return attempt("register FID") { api.register(DeviceRequest(fid)).ensureOk() }
    }

    /**
     * Before sign-out, while the sign-in token still works. Two steps, each limited in time:
     * remove the install from the server, then reset it on the phone. The second is the real
     * guarantee: a deleted FID can't receive anything, even if the server never heard.
     */
    suspend fun unregister() {
        withTimeoutOrNull(STEP_TIMEOUT_MS) {
            attempt("unregister") { api.unregister(DeviceRequest(fcm.installationId())).ensureOk() }
        }
        withTimeoutOrNull(STEP_TIMEOUT_MS) {
            attempt("reset installation") { fcm.reset() }
        }
    }

    private suspend fun attempt(what: String, block: suspend () -> Unit): Boolean =
        try {
            block()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logWarning("Push $what failed: $e")
            false
        }

    private fun Response<Unit>.ensureOk() {
        if (!isSuccessful) throw retrofit2.HttpException(this)
    }

    companion object {
        const val STEP_TIMEOUT_MS = 3_000L
    }
}

/** android.util.Log isn't available in plain unit tests; this swallows that. */
private fun logWarning(message: String) {
    try {
        Log.w("LostnFoundPush", message)
    } catch (e: RuntimeException) {
        // Running in a JVM unit test
    }
}
