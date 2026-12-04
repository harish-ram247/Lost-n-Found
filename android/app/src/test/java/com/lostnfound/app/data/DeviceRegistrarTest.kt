package com.lostnfound.app.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class) // currentTime reads the test clock
class DeviceRegistrarTest {

    private class FakeDeviceApi : DeviceApi {
        val registered = mutableListOf<String>()
        val unregistered = mutableListOf<String>()
        var fail: Exception? = null
        var status = 204
        var hang = false

        override suspend fun register(request: DeviceRequest): Response<Unit> {
            fail?.let { throw it }
            registered += request.fid
            return respond()
        }

        override suspend fun unregister(request: DeviceRequest): Response<Unit> {
            if (hang) awaitCancellation()
            fail?.let { throw it }
            unregistered += request.fid
            return respond()
        }

        private fun respond(): Response<Unit> =
            if (status in 200..299) Response.success(status, Unit)
            else Response.error(status, "".toResponseBody())
    }

    /** Pretends to be FCM and Firebase Installations: resetting deletes the FID, so a new one follows. */
    private class FakeFcm : PushRegistration {
        var fid = "fid-1"
        var registrations = 0
        var resets = 0
        var failRegister = false

        override suspend fun installationId() = fid
        override suspend fun register() {
            if (failRegister) throw IOException("no Play services")
            registrations++
        }
        override suspend fun reset() {
            resets++
            fid = "fid-${resets + 1}"
        }
    }

    private val api = FakeDeviceApi()
    private val fcm = FakeFcm()
    private var signedIn = true
    private val registrar = DeviceRegistrar(api, fcm) { signedIn }

    @Test
    fun `registers with FCM and sends this install's ID to the server`() = runTest {
        assertTrue(registrar.register())
        assertEquals(1, fcm.registrations)
        assertEquals(listOf("fid-1"), api.registered)
    }

    @Test
    fun `the server still learns the ID if FCM registration fails for now`() = runTest {
        fcm.failRegister = true
        assertTrue(registrar.register())
        assertEquals(listOf("fid-1"), api.registered)
    }

    @Test
    fun `a failed registration is reported, not thrown`() = runTest {
        api.fail = IOException("offline")
        assertFalse(registrar.register())
        api.fail = null
        api.status = 503
        assertFalse(registrar.register())
    }

    @Test
    fun `FCM's registration callback reaches the server only when someone is signed in`() = runTest {
        signedIn = false
        assertFalse(registrar.onRegistered("fid-new"))
        assertTrue(api.registered.isEmpty())

        signedIn = true
        assertTrue(registrar.onRegistered("fid-new"))
        assertEquals(listOf("fid-new"), api.registered)
    }

    @Test
    fun `sign-out removes the install from the server, then resets it so the old ID is dead`() = runTest {
        registrar.unregister()
        assertEquals(listOf("fid-1"), api.unregistered)
        assertEquals(1, fcm.resets)
        assertEquals("the next sign-in gets a new ID", "fid-2", fcm.installationId())
    }

    @Test
    fun `sign-out still resets the install when the server can't be reached`() = runTest {
        api.fail = IOException("offline")
        registrar.unregister()
        assertEquals(1, fcm.resets)
    }

    @Test
    fun `a server that never answers can't hold up sign-out`() = runTest {
        api.hang = true
        registrar.unregister()
        assertEquals(1, fcm.resets)
        // Virtual time: the wait was cut off at the step limit, not left running
        assertTrue(currentTime <= DeviceRegistrar.STEP_TIMEOUT_MS)
    }
}
