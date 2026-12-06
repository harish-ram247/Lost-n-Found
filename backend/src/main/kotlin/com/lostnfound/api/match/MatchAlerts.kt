package com.lostnfound.api.match

import com.lostnfound.api.embedding.EmbeddingProperties
import com.lostnfound.api.item.Item
import com.lostnfound.api.item.ItemService
import com.lostnfound.api.item.ItemStatus
import com.lostnfound.api.item.ItemType
import com.lostnfound.api.notify.NotificationOutbox
import com.lostnfound.api.notify.NotificationType
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.stereotype.Repository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

@Repository
class MatchAlertRepository(private val jdbc: JdbcClient) {

    /** Items whose vector from [model] hasn't been checked for strong matches yet, oldest first. */
    fun unchecked(model: String, limit: Int): List<UUID> =
        jdbc.sql(
            """
            SELECT item_id FROM item_embeddings
            WHERE model_name = :model AND alerts_checked_at IS NULL
            ORDER BY created_at, item_id
            LIMIT :limit
            """,
        ).param("model", model).param("limit", limit).query { rs, _ -> rs.getObject("item_id", UUID::class.java) }.list()

    /**
     * Marks the vector checked. False if it already was: another server got there first (its
     * UPDATE holds the row until it commits, then ours finds nothing to change), or the item is gone.
     */
    fun markChecked(itemId: UUID, model: String, now: Instant): Boolean =
        jdbc.sql(
            """
            UPDATE item_embeddings SET alerts_checked_at = :now
            WHERE item_id = :id AND model_name = :model AND alerts_checked_at IS NULL
            """,
        ).param("now", now.toUtc()).param("id", itemId).param("model", model).update() == 1

    /**
     * Locks the lost report until the transaction ends, so two found items checked at once
     * take turns counting against its cap instead of both seeing room for one more.
     */
    fun lockLostReport(lostId: UUID) {
        jdbc.sql("SELECT id FROM items WHERE id = :id FOR UPDATE").param("id", lostId).query(UUID::class.java).optional()
    }

    fun pushedSince(lostId: UUID, since: Instant): Int =
        jdbc.sql("SELECT count(*) FROM match_alerts WHERE lost_item_id = :id AND notified AND created_at > :since")
            .param("id", lostId).param("since", since.toUtc()).query(Int::class.java).single()

    /** Records the pair. False if it was recorded before: a pair is never alerted twice. */
    fun record(lostId: UUID, foundId: UUID, model: String, score: Double, notified: Boolean, now: Instant): Boolean =
        jdbc.sql(
            """
            INSERT INTO match_alerts (lost_item_id, found_item_id, model_name, score, notified, created_at)
            VALUES (:lost, :found, :model, :score, :notified, :now)
            ON CONFLICT DO NOTHING
            """,
        )
            .param("lost", lostId).param("found", foundId).param("model", model).param("score", score)
            .param("notified", notified).param("now", now.toUtc())
            .update() == 1

    private fun Instant.toUtc(): OffsetDateTime = atOffset(ZoneOffset.UTC)
}

/** Checks one newly embedded item for strong matches and alerts the owners of lost reports (decision 0030). */
@Service
class MatchAlertService(
    private val repo: MatchAlertRepository,
    private val matches: MatchRepository,
    private val items: ItemService,
    private val outbox: NotificationOutbox,
    private val props: MatchingProperties,
    private val embeddings: EmbeddingProperties,
    private val clock: Clock,
) {
    /**
     * One transaction: marking the vector checked, recording the pairs and queueing the
     * notifications all commit together. If anything fails, none of it happened, and the item
     * is checked again on the next run. Returns how many pushes were queued.
     */
    @Transactional
    fun check(itemId: UUID): Int {
        val now = clock.instant()
        val model = embeddings.model
        if (!repo.markChecked(itemId, model, now)) return 0

        val item = items.get(itemId)
        if (item.status != ItemStatus.OPEN || item.hiddenAt != null || !item.expiresAt.isAfter(now)) return 0

        // The same query as "Possible matches", so an alert always points at something the owner
        // can see there. Candidates are already open, visible, someone else's, and time-plausible.
        val strong = matches.hybrid(itemId, model, props, now, props.alertCandidates).orEmpty()
            .filter { it.score >= props.alertThreshold }

        // Locks are taken in id order, so two checks running at once can't each hold a report the
        // other is waiting for (a deadlock). Each report appears at most once here, so the order
        // doesn't change who is alerted.
        val pairs = strong.map { s ->
            val other = items.get(s.id)
            val (lost, found) = if (item.type == ItemType.LOST) item to other else other to item
            Triple(lost, found, s.score)
        }.sortedBy { it.first.id }

        var pushed = 0
        for ((lost, found, score) in pairs) {
            repo.lockLostReport(lost.id)
            val underCap = repo.pushedSince(lost.id, now.minus(DAY)) < props.alertsPerDay
            if (!repo.record(lost.id, found.id, model, score, underCap, now)) continue
            if (underCap) {
                notify(lost, found)
                pushed++
            }
        }
        return pushed
    }

    private fun notify(lost: Item, found: Item) {
        outbox.enqueue(
            lost.reporterId, NotificationType.MATCH_FOUND,
            title = "Possible match",
            body = "Someone found something that looks like your \"${short(lost.title)}\". Check if it's yours.",
            // itemId opens the lost report, where the match is listed under "Possible matches"
            data = mapOf("itemId" to lost.id.toString(), "matchItemId" to found.id.toString()),
        )
    }

    private fun short(title: String) = if (title.length <= 40) title else title.take(39) + "…"

    private companion object {
        val DAY: Duration = Duration.ofHours(24)
    }
}

/**
 * Looks for strong matches a few seconds after each item gets its vector (decision 0030).
 * Each item is checked once, in its own transaction, so one failure doesn't hold up the rest.
 */
@Component
class MatchAlertJob(
    private val repo: MatchAlertRepository,
    private val service: MatchAlertService,
    private val embeddings: EmbeddingProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    data class Result(val checked: Int = 0, val pushed: Int = 0, val failed: Int = 0)

    @Scheduled(fixedDelayString = "\${app.matching.alert-poll-delay:PT5S}")
    fun scheduledRun() {
        val result = run()
        if (result.pushed > 0 || result.failed > 0) log.info("Match alerts: {}", result)
    }

    /**
     * One batch per run. A failed item stays unchecked and is tried again next run; looping here
     * would pick it straight back up.
     */
    fun run(): Result {
        var result = Result()
        for (id in repo.unchecked(embeddings.model, BATCH)) {
            result = try {
                val pushed = service.check(id)
                result.copy(checked = result.checked + 1, pushed = result.pushed + pushed)
            } catch (e: Exception) {
                log.warn("Couldn't check item {} for match alerts", id, e)
                result.copy(failed = result.failed + 1)
            }
        }
        return result
    }

    private companion object {
        const val BATCH = 50
    }
}
