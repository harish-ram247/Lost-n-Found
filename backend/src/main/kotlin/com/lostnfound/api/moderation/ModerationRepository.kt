package com.lostnfound.api.moderation

import com.lostnfound.api.user.Role
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/** Reports on items, and the users staff should look at (decision 0022). */
@Repository
class ReportRepository(private val jdbc: JdbcClient) {

    fun exists(itemId: UUID, reporterId: UUID): Boolean =
        jdbc.sql("SELECT EXISTS (SELECT 1 FROM item_reports WHERE item_id = :itemId AND reporter_id = :reporterId)")
            .param("itemId", itemId).param("reporterId", reporterId).query(Boolean::class.java).single()

    fun insert(itemId: UUID, reporterId: UUID, reason: ReportReason, note: String?, now: Instant) {
        jdbc.sql(
            """
            INSERT INTO item_reports (item_id, reporter_id, reason, note, created_at)
            VALUES (:itemId, :reporterId, :reason, :note, :now)
            """,
        )
            .param("itemId", itemId).param("reporterId", reporterId).param("reason", reason.name)
            .param("note", note).param("now", now.toUtc())
            .update()
    }

    fun countOpen(itemId: UUID): Int =
        jdbc.sql("SELECT count(*) FROM item_reports WHERE item_id = :itemId AND status = 'OPEN'")
            .param("itemId", itemId).query(Int::class.java).single()

    fun countByReporterSince(reporterId: UUID, since: Instant): Int =
        jdbc.sql("SELECT count(*) FROM item_reports WHERE reporter_id = :id AND created_at > :since")
            .param("id", reporterId).param("since", since.toUtc()).query(Int::class.java).single()

    /** Staff restored the item: its open reports are dealt with. Returns how many. */
    fun dismissOpen(itemId: UUID): Int =
        jdbc.sql("UPDATE item_reports SET status = 'DISMISSED' WHERE item_id = :itemId AND status = 'OPEN'")
            .param("itemId", itemId).update()

    /** Items with open reports: hidden ones first, then the most reported. */
    fun queueItemIds(limit: Int): List<UUID> =
        jdbc.sql(
            """
            SELECT r.item_id FROM item_reports r JOIN items i ON i.id = r.item_id
            WHERE r.status = 'OPEN'
            GROUP BY r.item_id, i.hidden_at
            ORDER BY (i.hidden_at IS NULL), count(*) DESC, min(r.created_at)
            LIMIT :limit
            """,
        ).param("limit", limit).query(UUID::class.java).list().filterNotNull()

    fun openReportsFor(itemIds: Collection<UUID>): Map<UUID, List<ReportSummary>> {
        if (itemIds.isEmpty()) return emptyMap()
        return jdbc.sql(
            """
            SELECT item_id, reason, note, created_at FROM item_reports
            WHERE item_id IN (:ids) AND status = 'OPEN' ORDER BY created_at
            """,
        ).param("ids", itemIds).query { rs, _ ->
            rs.getObject("item_id", UUID::class.java) to ReportSummary(
                ReportReason.valueOf(rs.getString("reason")),
                rs.getString("note"),
                rs.getObject("created_at", OffsetDateTime::class.java).toInstant(),
            )
        }.list().groupBy({ it.first }, { it.second })
    }

    /**
     * Users worth a look: blocked now, or with several recent rejected claims, or several open reports
     * against their items. With [email], just that user, flagged or not.
     */
    fun adminUsers(rejectedSince: Instant, threshold: Int, email: String?, limit: Int): List<AdminUserResponse> {
        val filter = if (email != null) "lower(u.email) = lower(:email)"
        else "u.blocked_until > now() OR coalesce(rej.n, 0) >= :threshold OR coalesce(rep.n, 0) >= :threshold"
        return jdbc.sql(
            """
            WITH rej AS (
                SELECT c.claimant_id AS user_id, count(*) AS n FROM claims c JOIN users u ON u.id = c.claimant_id
                WHERE c.status = 'REJECTED' AND c.decided_by IS NOT NULL
                  AND c.decided_at > greatest(:since, coalesce(u.claims_reset_at, :since))
                GROUP BY c.claimant_id
            ), rep AS (
                SELECT i.reporter_id AS user_id, count(*) AS n FROM item_reports r JOIN items i ON i.id = r.item_id
                WHERE r.status = 'OPEN' GROUP BY i.reporter_id
            )
            SELECT u.id, u.email, u.display_name, u.role,
                   CASE WHEN u.blocked_until > now() THEN u.blocked_until END AS blocked_until,
                   CASE WHEN u.blocked_until > now() THEN u.blocked_reason END AS blocked_reason,
                   coalesce(rej.n, 0) AS rejected, coalesce(rep.n, 0) AS reported
            FROM users u
            LEFT JOIN rej ON rej.user_id = u.id
            LEFT JOIN rep ON rep.user_id = u.id
            WHERE $filter
            ORDER BY (u.blocked_until > now()) IS TRUE DESC, coalesce(rep.n, 0) + coalesce(rej.n, 0) DESC, u.email
            LIMIT :limit
            """,
        )
            .param("since", rejectedSince.toUtc())
            .param("threshold", threshold)
            .param("email", email?.trim())
            .param("limit", limit)
            .query { rs, _ ->
                AdminUserResponse(
                    id = rs.getObject("id", UUID::class.java),
                    email = rs.getString("email"),
                    displayName = rs.getString("display_name"),
                    role = Role.valueOf(rs.getString("role")),
                    blockedUntil = rs.getObject("blocked_until", OffsetDateTime::class.java)?.toInstant(),
                    blockedReason = rs.getString("blocked_reason"),
                    recentRejectedClaims = rs.getInt("rejected"),
                    openReportsAgainst = rs.getInt("reported"),
                )
            }.list()
    }
}

/**
 * The moderation log: one row per action, by staff or by the system (actor null). Written in the
 * same transaction as the action, so there's never an action without its record.
 */
@Component
class ModerationLog(private val jdbc: JdbcClient) {

    @Transactional(propagation = Propagation.MANDATORY)
    fun record(actorId: UUID?, action: ModerationAction, itemId: UUID? = null, userId: UUID? = null, reason: String? = null) {
        jdbc.sql(
            """
            INSERT INTO moderation_log (actor_id, action, item_id, user_id, reason)
            VALUES (:actor, :action, :itemId, :userId, :reason)
            """,
        )
            .param("actor", actorId).param("action", action.name)
            .param("itemId", itemId).param("userId", userId).param("reason", reason?.take(300))
            .update()
    }
}

private fun Instant.toUtc(): OffsetDateTime = atOffset(ZoneOffset.UTC)
