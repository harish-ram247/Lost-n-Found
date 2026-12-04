package com.lostnfound.api.push

import com.lostnfound.api.error.ApiException
import com.lostnfound.api.user.AppUser
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/**
 * This app install's Firebase Installation ID (FID), FCM's address for it.
 * Sent in the body, not the URL, so it doesn't end up in access logs.
 */
data class DeviceRequest(
    @field:NotBlank @field:Size(max = 4096) @field:Pattern(regexp = "\\S+", message = "must not contain spaces")
    val fid: String,
)

data class TestPushResponse(val devices: Int, val sent: Int, val removed: Int, val failed: Int)

class PushDisabledException : ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Notifications aren't set up on this server.")

@Repository
class DeviceRepository(private val jdbc: JdbcClient) {

    /**
     * Registers install [fid] for [userId]. If another account had it (a shared or handed-down phone),
     * it moves to this account, so that phone stops getting the other account's notifications.
     */
    fun upsert(userId: UUID, fid: String) {
        jdbc.sql(
            """
            INSERT INTO devices (user_id, fid) VALUES (:userId, :fid)
            ON CONFLICT (fid) DO UPDATE SET user_id = EXCLUDED.user_id, last_seen_at = now()
            """,
        ).param("userId", userId).param("fid", fid).update()
    }

    /** Keeps the user's [keep] most recently seen devices and deletes the rest. */
    fun trim(userId: UUID, keep: Int): Int =
        jdbc.sql(
            """
            DELETE FROM devices WHERE user_id = :userId AND id NOT IN (
                SELECT id FROM devices WHERE user_id = :userId ORDER BY last_seen_at DESC, id LIMIT :keep
            )
            """,
        ).param("userId", userId).param("keep", keep).update()

    /** Only the owner can remove a device, so knowing someone's FID isn't enough to unsubscribe them. */
    fun delete(userId: UUID, fid: String): Boolean =
        jdbc.sql("DELETE FROM devices WHERE user_id = :userId AND fid = :fid")
            .param("userId", userId).param("fid", fid).update() == 1

    /** Used when FCM says an install is gone, whoever owns it. */
    fun deleteFid(fid: String) {
        jdbc.sql("DELETE FROM devices WHERE fid = :fid").param("fid", fid).update()
    }

    fun fidsOf(userId: UUID): List<String> =
        jdbc.sql("SELECT fid FROM devices WHERE user_id = :userId ORDER BY last_seen_at DESC")
            .param("userId", userId).query(String::class.java).list().filterNotNull()
}

@Service
class DeviceService(
    private val devices: DeviceRepository,
    private val sender: PushSender,
    private val props: PushProperties,
) {

    @Transactional
    fun register(user: AppUser, fid: String) {
        devices.upsert(user.id, fid)
        devices.trim(user.id, props.maxDevicesPerUser)
    }

    fun unregister(user: AppUser, fid: String) {
        devices.delete(user.id, fid)
    }

    /**
     * Sends [message] to every device of [userId], and forgets installs FCM says are gone.
     * Phase 3 will call this from a background job with retries (the notification outbox).
     */
    fun sendToUser(userId: UUID, message: PushMessage): TestPushResponse {
        if (!sender.enabled) throw PushDisabledException()
        val fids = devices.fidsOf(userId)
        var sent = 0
        var removed = 0
        var failed = 0
        for (fid in fids) {
            when (sender.send(fid, message)) {
                SendResult.Sent -> sent++
                SendResult.Gone -> { devices.deleteFid(fid); removed++ }
                is SendResult.Failed -> failed++
            }
        }
        return TestPushResponse(devices = fids.size, sent = sent, removed = removed, failed = failed)
    }
}

@RestController
@Tag(name = "Devices", description = "Push notification registration")
@RequestMapping("/api/me/devices")
class DeviceController(private val service: DeviceService) {

    /** The app calls this after sign-in and whenever Firebase registers the install. PUT: repeating it is harmless. */
    @Operation(summary = "Register this app install for notifications")
    @PutMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun register(user: AppUser, @Valid @RequestBody req: DeviceRequest) = service.register(user, req.fid)

    /** The app calls this before signing out. */
    @Operation(summary = "Stop notifications to this app install")
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun unregister(user: AppUser, @Valid @RequestBody req: DeviceRequest) = service.unregister(user, req.fid)

    /** Only ever to your own devices, so it can't be used to message other people. */
    @Operation(summary = "Send a test notification to your own devices")
    @PostMapping("/test")
    fun test(user: AppUser): TestPushResponse =
        service.sendToUser(
            user.id,
            PushMessage(
                title = "LostnFound test",
                body = "Notifications work on this phone.",
                data = mapOf("type" to "TEST"),
            ),
        )
}
