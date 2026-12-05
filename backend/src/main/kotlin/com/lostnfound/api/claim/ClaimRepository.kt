package com.lostnfound.api.claim

import com.lostnfound.api.item.Custody
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

@Repository
class ClaimRepository(private val jdbc: JdbcClient) {

    private val select = """
        SELECT c.id, c.item_id, c.claimant_id, c.question, c.answer, c.status, c.created_at, c.decided_at,
               c.decision_note, i.title AS item_title, i.custody AS item_custody, i.reporter_id AS item_reporter_id,
               cu.email AS claimant_email, ru.email AS reporter_email
        FROM claims c
        JOIN items i ON i.id = c.item_id
        JOIN users cu ON cu.id = c.claimant_id
        JOIN users ru ON ru.id = i.reporter_id
    """.trimIndent()

    private val mapper = RowMapper { rs, _ ->
        Claim(
            id = rs.getObject("id", UUID::class.java),
            itemId = rs.getObject("item_id", UUID::class.java),
            claimantId = rs.getObject("claimant_id", UUID::class.java),
            question = rs.getString("question"),
            answer = rs.getString("answer"),
            status = ClaimStatus.valueOf(rs.getString("status")),
            createdAt = rs.getObject("created_at", OffsetDateTime::class.java).toInstant(),
            decidedAt = rs.getObject("decided_at", OffsetDateTime::class.java)?.toInstant(),
            decisionNote = rs.getString("decision_note"),
            itemTitle = rs.getString("item_title"),
            itemCustody = rs.getString("item_custody")?.let(Custody::valueOf),
            itemReporterId = rs.getObject("item_reporter_id", UUID::class.java),
            claimantEmail = rs.getString("claimant_email"),
            reporterEmail = rs.getString("reporter_email"),
        )
    }

    fun insert(itemId: UUID, claimantId: UUID, question: String, answer: String, now: Instant): UUID =
        jdbc.sql(
            """
            INSERT INTO claims (item_id, claimant_id, question, answer, created_at)
            VALUES (:itemId, :claimantId, :question, :answer, :now)
            RETURNING id
            """,
        )
            .param("itemId", itemId).param("claimantId", claimantId)
            .param("question", question).param("answer", answer).param("now", now.toUtc())
            .query(UUID::class.java)
            .single()

    fun findById(id: UUID): Claim? =
        jdbc.sql("$select WHERE c.id = :id").param("id", id).query(mapper).optional().orElse(null)

    /** Locks only the claim row (`OF c`); the caller has already locked the item. */
    fun findByIdForUpdate(id: UUID): Claim? =
        jdbc.sql("$select WHERE c.id = :id FOR UPDATE OF c").param("id", id).query(mapper).optional().orElse(null)

    fun findByItem(itemId: UUID): List<Claim> =
        jdbc.sql("$select WHERE c.item_id = :itemId ORDER BY c.created_at DESC")
            .param("itemId", itemId).query(mapper).list()

    fun findByItemAndClaimant(itemId: UUID, claimantId: UUID): List<Claim> =
        jdbc.sql("$select WHERE c.item_id = :itemId AND c.claimant_id = :claimantId ORDER BY c.created_at DESC")
            .param("itemId", itemId).param("claimantId", claimantId).query(mapper).list()

    fun findByClaimant(claimantId: UUID, limit: Int): List<Claim> =
        jdbc.sql("$select WHERE c.claimant_id = :claimantId ORDER BY c.created_at DESC LIMIT :limit")
            .param("claimantId", claimantId).param("limit", limit).query(mapper).list()

    /** Moves a PENDING claim to [status]. Returns false if it wasn't pending. */
    fun decide(id: UUID, status: ClaimStatus, by: UUID?, now: Instant, note: String?): Boolean =
        jdbc.sql(
            """
            UPDATE claims SET status = :status, decided_at = :now, decided_by = :by, decision_note = :note
            WHERE id = :id AND status = 'PENDING'
            """,
        )
            .param("status", status.name).param("now", now.toUtc()).param("by", by)
            .param("note", note).param("id", id)
            .update() == 1

    /**
     * Rejects every other pending claim on an item once one is approved. decided_by stays NULL:
     * the system closed these, so they don't count towards the claimant's rejection block.
     * Returns the claimants, to tell them.
     */
    fun closeOtherPending(itemId: UUID, now: Instant): List<UUID> =
        jdbc.sql(
            """
            UPDATE claims SET status = 'REJECTED', decided_at = :now, decision_note = 'Another claim was approved.'
            WHERE item_id = :itemId AND status = 'PENDING'
            RETURNING claimant_id
            """,
        ).param("itemId", itemId).param("now", now.toUtc()).query(UUID::class.java).list().filterNotNull()

    // --- limits (decision 0006) ---------------------------------------------------------------

    fun hasActive(itemId: UUID, claimantId: UUID): Boolean = exists(
        "item_id = :itemId AND claimant_id = :claimantId AND status IN ('PENDING', 'APPROVED')", itemId, claimantId,
    )

    /** Rejected by a person (not closed by the system because someone else won). */
    fun wasRejected(itemId: UUID, claimantId: UUID): Boolean = exists(
        "item_id = :itemId AND claimant_id = :claimantId AND status = 'REJECTED' AND decided_by IS NOT NULL", itemId, claimantId,
    )

    private fun exists(where: String, itemId: UUID, claimantId: UUID): Boolean =
        jdbc.sql("SELECT EXISTS (SELECT 1 FROM claims WHERE $where)")
            .param("itemId", itemId).param("claimantId", claimantId)
            .query(Boolean::class.java).single()

    fun countCreatedSince(claimantId: UUID, since: Instant): Int =
        jdbc.sql("SELECT count(*) FROM claims WHERE claimant_id = :id AND created_at > :since")
            .param("id", claimantId).param("since", since.toUtc()).query(Int::class.java).single()

    /** Rejections by a person since [since]. */
    fun countRejectedSince(claimantId: UUID, since: Instant): Int =
        jdbc.sql(
            """
            SELECT count(*) FROM claims
            WHERE claimant_id = :id AND status = 'REJECTED' AND decided_by IS NOT NULL AND decided_at > :since
            """,
        ).param("id", claimantId).param("since", since.toUtc()).query(Int::class.java).single()

    fun countPending(itemId: UUID): Int =
        jdbc.sql("SELECT count(*) FROM claims WHERE item_id = :itemId AND status = 'PENDING'")
            .param("itemId", itemId).query(Int::class.java).single()

    private fun Instant.toUtc(): OffsetDateTime = atOffset(ZoneOffset.UTC)
}
