package com.lostnfound.api.notify

import com.lostnfound.api.push.DeviceRepository
import com.lostnfound.api.push.PushMessage
import com.lostnfound.api.push.PushSender
import com.lostnfound.api.push.SendResult
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.readValue
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

enum class NotificationType { CLAIM_RECEIVED, CLAIM_APPROVED, CLAIM_REJECTED, ITEMS_HIDDEN, MATCH_FOUND }

@ConfigurationProperties("app.outbox")
data class OutboxProperties(
    /** How often the job looks for notifications to send. */
    val pollDelay: Duration = Duration.ofSeconds(10),
    /** Rows taken per round. */
    val batchSize: Int = 50,
    /** Attempts before giving up. The notification is still in the database for the app to fetch. */
    val maxAttempts: Int = 6,
    /** Gap before the first retry; doubles each time (30 s, 1 min, 2 min, ...). */
    val firstRetryDelay: Duration = Duration.ofSeconds(30),
    val maxRetryDelay: Duration = Duration.ofHours(1),
    /**
     * How long a row stays reserved while it is being sent. If the server dies mid-send,
     * the row becomes due again after this, so it is retried rather than lost.
     */
    val lease: Duration = Duration.ofMinutes(2),
)

/** A notification taken by the job for sending. */
data class OutboxRow(
    val id: UUID,
    val userId: UUID,
    val type: NotificationType,
    val title: String,
    val body: String,
    val data: Map<String, String>,
    /** Including the one about to be made. */
    val attempts: Int,
)

@Repository
class NotificationRepository(private val jdbc: JdbcClient, private val json: JsonMapper) {

    fun insert(userId: UUID, type: NotificationType, title: String, body: String, data: Map<String, String>, now: Instant): UUID =
        jdbc.sql(
            """
            INSERT INTO notifications (user_id, type, title, body, data, created_at, next_try_at)
            VALUES (:userId, :type, :title, :body, CAST(:data AS jsonb), :now, :now)
            RETURNING id
            """,
        )
            .param("userId", userId)
            .param("type", type.name)
            .param("title", title)
            .param("body", body)
            .param("data", json.writeValueAsString(data))
            .param("now", now.toUtc())
            .query(UUID::class.java)
            .single()

    /**
     * Starts a group: inserts unless this user already has an unread notification in [groupKey].
     * Returns null in that case (including when another transaction got there first: the INSERT
     * waits for it, then finds the conflict).
     */
    fun insertGroupStart(
        userId: UUID, type: NotificationType, groupKey: String, title: String, body: String,
        data: Map<String, String>, now: Instant,
    ): UUID? =
        jdbc.sql(
            """
            INSERT INTO notifications (user_id, type, title, body, data, created_at, next_try_at, group_key)
            VALUES (:userId, :type, :title, :body, CAST(:data AS jsonb), :now, :now, :groupKey)
            ON CONFLICT (user_id, group_key) WHERE read_at IS NULL AND group_key IS NOT NULL DO NOTHING
            RETURNING id
            """,
        )
            .param("userId", userId).param("type", type.name).param("title", title).param("body", body)
            .param("data", json.writeValueAsString(data)).param("now", now.toUtc()).param("groupKey", groupKey)
            .query(UUID::class.java)
            .optional().orElse(null)

    /**
     * Adds one event to the user's unread notification in [groupKey], if there is one, and returns
     * its ID and new count. The row stays locked until the transaction ends, so two claims can't
     * both read count 2 and both write 3. push_status is untouched: a sent group isn't sent again.
     */
    fun bumpGroup(userId: UUID, groupKey: String, data: Map<String, String>): Pair<UUID, Int>? =
        jdbc.sql(
            """
            UPDATE notifications SET group_count = group_count + 1, data = data || CAST(:data AS jsonb)
            WHERE user_id = :userId AND group_key = :groupKey AND read_at IS NULL
            RETURNING id, group_count
            """,
        )
            .param("userId", userId).param("groupKey", groupKey).param("data", json.writeValueAsString(data))
            .query { rs, _ -> rs.getObject("id", UUID::class.java) to rs.getInt("group_count") }
            .optional().orElse(null)

    fun setText(id: UUID, title: String, body: String) {
        jdbc.sql("UPDATE notifications SET title = :title, body = :body WHERE id = :id")
            .param("title", title).param("body", body).param("id", id).update()
    }

    /**
     * Takes up to [limit] due rows and reserves them until [leaseUntil], in one statement (so one
     * short transaction). SKIP LOCKED: a second server running the job takes other rows instead of
     * waiting. The lease means no lock is held while we talk to FCM over the network.
     */
    fun leaseDue(now: Instant, leaseUntil: Instant, limit: Int): List<OutboxRow> =
        jdbc.sql(
            """
            UPDATE notifications SET next_try_at = :leaseUntil, attempts = attempts + 1
            WHERE id IN (
                SELECT id FROM notifications
                WHERE push_status = 'PENDING' AND next_try_at <= :now
                ORDER BY next_try_at
                LIMIT :limit
                FOR UPDATE SKIP LOCKED
            )
            RETURNING id, user_id, type, title, body, data::text AS data, attempts
            """,
        )
            .param("now", now.toUtc())
            .param("leaseUntil", leaseUntil.toUtc())
            .param("limit", limit)
            .query { rs, _ ->
                OutboxRow(
                    id = rs.getObject("id", UUID::class.java),
                    userId = rs.getObject("user_id", UUID::class.java),
                    type = NotificationType.valueOf(rs.getString("type")),
                    title = rs.getString("title"),
                    body = rs.getString("body"),
                    data = json.readValue<Map<String, String>>(rs.getString("data")),
                    attempts = rs.getInt("attempts"),
                )
            }
            .list()

    fun markDone(id: UUID, status: String, now: Instant, error: String?) {
        jdbc.sql(
            """
            UPDATE notifications SET push_status = :status, sent_at = CASE WHEN :status = 'SENT' THEN :now END,
                                     last_error = :error
            WHERE id = :id AND push_status = 'PENDING'
            """,
        ).param("status", status).param("now", now.toUtc()).param("error", error).param("id", id).update()
    }

    fun markRetry(id: UUID, nextTry: Instant, error: String) {
        jdbc.sql("UPDATE notifications SET next_try_at = :next, last_error = :error WHERE id = :id AND push_status = 'PENDING'")
            .param("next", nextTry.toUtc()).param("error", error).param("id", id).update()
    }

    private fun Instant.toUtc(): OffsetDateTime = atOffset(ZoneOffset.UTC)
}

/**
 * Where other services record a notification (decision 0019). They call [enqueue] inside their own
 * transaction; nothing is sent here. [NotificationOutboxJob] sends it later.
 */
@Component
class NotificationOutbox(private val repo: NotificationRepository, private val clock: Clock) {

    /**
     * MANDATORY: Spring throws if there is no transaction already running. A notification saved
     * on its own could survive a rolled-back event (a claim that never happened), or the other
     * way round; joining the caller's transaction makes the two commit or fail together.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    fun enqueue(userId: UUID, type: NotificationType, title: String, body: String, data: Map<String, String>): UUID =
        repo.insert(userId, type, title, body, data, clock.instant())

    /**
     * Grouped notifications (decision 0021). The first event in [groupKey] makes a notification,
     * which is pushed. Later events, while the user hasn't read it yet, only update its count and
     * text: no new push. Once read, the next event starts a new notification, and a new push.
     *
     * [text] gives the title and body for a count. If the first push hasn't gone out yet, it goes
     * out with the latest text.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    fun enqueueGrouped(
        userId: UUID,
        type: NotificationType,
        groupKey: String,
        data: Map<String, String>,
        text: (count: Int) -> Pair<String, String>,
    ): UUID {
        // Two passes at most: if another transaction starts the group between our UPDATE and our
        // INSERT, the INSERT does nothing and the second UPDATE finds that row.
        repeat(2) {
            repo.bumpGroup(userId, groupKey, data)?.let { (id, count) ->
                val (title, body) = text(count)
                repo.setText(id, title, body)
                return id
            }
            val (title, body) = text(1)
            repo.insertGroupStart(userId, type, groupKey, title, body, data, clock.instant())?.let { return it }
        }
        error("Couldn't add to notification group $groupKey")
    }
}

/**
 * Sends notifications from the outbox through FCM, retrying with growing gaps (decision 0019).
 * Delivery is "at least once": a crash after FCM accepted a message but before we recorded it
 * means it is sent again, so every message carries its notification ID for the app to ignore repeats.
 */
@Component
class NotificationOutboxJob(
    private val repo: NotificationRepository,
    private val devices: DeviceRepository,
    private val sender: PushSender,
    private val props: OutboxProperties,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    data class Result(val sent: Int = 0, val noDevice: Int = 0, val retrying: Int = 0, val failed: Int = 0) {
        operator fun plus(o: Result) = Result(sent + o.sent, noDevice + o.noDevice, retrying + o.retrying, failed + o.failed)
        val total get() = sent + noDevice + retrying + failed
    }

    @Scheduled(fixedDelayString = "\${app.outbox.poll-delay:PT10S}")
    fun scheduledRun() {
        val result = run()
        if (result.total > 0) log.info("Notification outbox: {}", result)
    }

    fun run(): Result {
        // Notifications off: leave rows waiting rather than use up their attempts.
        if (!sender.enabled) return Result()
        var total = Result()
        while (true) {
            val now = clock.instant()
            val batch = repo.leaseDue(now, now.plus(props.lease), props.batchSize)
            batch.forEach { total += deliver(it) }
            if (batch.size < props.batchSize) break
        }
        return total
    }

    private fun deliver(n: OutboxRow): Result {
        val fids = devices.fidsOf(n.userId)
        if (fids.isEmpty()) {
            // Not a failure: the user has no phone registered. The app can still show it in a list later.
            repo.markDone(n.id, "NO_DEVICE", clock.instant(), null)
            return Result(noDevice = 1)
        }
        val message = PushMessage(
            title = n.title,
            body = n.body,
            data = n.data + mapOf("notificationId" to n.id.toString(), "type" to n.type.name),
            tag = n.id.toString(),
        )
        var sent = 0
        var gone = 0
        var lastError: String? = null
        for (fid in fids) {
            val result = try {
                sender.send(fid, message)
            } catch (e: Exception) {
                SendResult.Failed(e.javaClass.simpleName)
            }
            when (result) {
                SendResult.Sent -> sent++
                SendResult.Gone -> { devices.deleteFid(fid); gone++ }
                is SendResult.Failed -> lastError = result.reason
            }
        }
        val now = clock.instant()
        return when {
            // Reached at least one phone. Retrying would duplicate it on the phones that got it.
            sent > 0 -> { repo.markDone(n.id, "SENT", now, lastError); Result(sent = 1) }
            gone == fids.size -> { repo.markDone(n.id, "NO_DEVICE", now, null); Result(noDevice = 1) }
            n.attempts >= props.maxAttempts -> {
                log.warn("Giving up on notification {} after {} attempts: {}", n.id, n.attempts, lastError)
                repo.markDone(n.id, "FAILED", now, lastError)
                Result(failed = 1)
            }
            else -> { repo.markRetry(n.id, now.plus(retryDelay(n.attempts)), lastError ?: "unknown"); Result(retrying = 1) }
        }
    }

    /** Exponential backoff: first gap after attempt 1, doubling, capped. */
    internal fun retryDelay(attempts: Int): Duration {
        val doubled = props.firstRetryDelay.multipliedBy(1L shl (attempts - 1).coerceIn(0, 20))
        return if (doubled > props.maxRetryDelay) props.maxRetryDelay else doubled
    }
}
