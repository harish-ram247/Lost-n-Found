package com.lostnfound.api.notify

import com.lostnfound.api.error.BadRequestException
import com.lostnfound.api.user.AppUser
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import jakarta.validation.constraints.Size
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.readValue
import java.time.Clock
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/** One entry in the app's notification list. The same ID travels in the push, for de-duplication. */
data class NotificationResponse(
    val id: UUID,
    val type: NotificationType,
    val title: String,
    val body: String,
    /** IDs the app can open, e.g. itemId and claimId. */
    val data: Map<String, String>,
    val createdAt: Instant,
    val read: Boolean,
)

data class NotificationListResponse(
    /** For the badge: all unread notifications, not only those in this page. */
    val unreadCount: Int,
    /** Newest first. */
    val notifications: List<NotificationResponse>,
)

data class MarkReadRequest(
    @field:Size(min = 1, max = 100)
    val ids: List<UUID>,
)

/**
 * The outbox rows, read back as each user's notifications (decision 0020). Every query is
 * limited to the signed-in user, so one user can never read or mark another's notifications.
 */
@Repository
class NotificationInboxRepository(private val jdbc: JdbcClient, private val json: JsonMapper) {

    fun list(userId: UUID, limit: Int): List<NotificationResponse> =
        jdbc.sql(
            """
            SELECT id, type, title, body, data::text AS data, created_at, read_at IS NOT NULL AS read
            FROM notifications WHERE user_id = :userId
            ORDER BY created_at DESC, id DESC
            LIMIT :limit
            """,
        )
            .param("userId", userId).param("limit", limit)
            .query { rs, _ ->
                NotificationResponse(
                    id = rs.getObject("id", UUID::class.java),
                    type = NotificationType.valueOf(rs.getString("type")),
                    title = rs.getString("title"),
                    body = rs.getString("body"),
                    data = json.readValue<Map<String, String>>(rs.getString("data")),
                    createdAt = rs.getObject("created_at", OffsetDateTime::class.java).toInstant(),
                    read = rs.getBoolean("read"),
                )
            }
            .list()

    fun unreadCount(userId: UUID): Int =
        jdbc.sql("SELECT count(*) FROM notifications WHERE user_id = :userId AND read_at IS NULL")
            .param("userId", userId).query(Int::class.java).single()

    /** Marks the user's own notifications among [ids]. Others' IDs, unknown IDs and already-read ones are skipped. */
    fun markRead(userId: UUID, ids: Collection<UUID>, now: Instant): Int =
        jdbc.sql("UPDATE notifications SET read_at = :now WHERE user_id = :userId AND id IN (:ids) AND read_at IS NULL")
            .param("now", now.atOffset(ZoneOffset.UTC)).param("userId", userId).param("ids", ids)
            .update()

    /** Retention: the nightly cleanup removes notifications older than [cutoff]. */
    fun deleteCreatedBefore(cutoff: Instant): Int =
        jdbc.sql("DELETE FROM notifications WHERE created_at < :cutoff")
            .param("cutoff", cutoff.atOffset(ZoneOffset.UTC)).update()
}

@RestController
@Tag(name = "Me", description = "The signed-in user")
@RequestMapping("/api/me/notifications")
class NotificationController(private val inbox: NotificationInboxRepository, private val clock: Clock) {

    /** The app calls this when it opens, so a push that never arrived is still seen. */
    @Operation(summary = "Your notifications, newest first, with the unread count")
    @GetMapping
    fun list(user: AppUser, @RequestParam(defaultValue = "50") limit: Int): NotificationListResponse {
        if (limit !in 1..MAX_LIMIT) throw BadRequestException("limit must be between 1 and $MAX_LIMIT.")
        return NotificationListResponse(inbox.unreadCount(user.id), inbox.list(user.id, limit))
    }

    /** Repeating it changes nothing, so the app can retry freely. */
    @Operation(summary = "Mark some of your notifications as read")
    @PostMapping("/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun markRead(user: AppUser, @Valid @RequestBody req: MarkReadRequest) {
        inbox.markRead(user.id, req.ids.toSet(), clock.instant())
    }

    companion object {
        const val MAX_LIMIT = 100
    }
}
