package com.lostnfound.api.item

import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.readValue
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/** Position in the feed: the last item seen. The next page starts strictly after it. */
data class FeedCursor(val createdAt: Instant, val id: UUID)

data class FeedFilter(val type: ItemType?, val category: Category?)

/**
 * All SQL for items is written by hand with JdbcClient (decision 0008), so every
 * query the app runs is visible here.
 */
@Repository
class ItemRepository(private val jdbc: JdbcClient, private val json: JsonMapper) {

    private val select = """
        SELECT i.id, i.type, i.reporter_id, i.title, i.description, i.category, i.attributes::text AS attributes,
               i.place_id, p.name AS place_name, i.place_note, i.event_time, i.custody, i.status,
               i.created_at, i.expires_at, i.claim_question, i.hidden_at
        FROM items i
        LEFT JOIN places p ON p.id = i.place_id
    """.trimIndent()

    private val mapper = RowMapper { rs, _ ->
        Item(
            id = rs.getObject("id", UUID::class.java),
            type = ItemType.valueOf(rs.getString("type")),
            reporterId = rs.getObject("reporter_id", UUID::class.java),
            title = rs.getString("title"),
            description = rs.getString("description"),
            category = Category.valueOf(rs.getString("category")),
            attributes = json.readValue<Map<String, String>>(rs.getString("attributes")),
            placeId = rs.getObject("place_id", UUID::class.java),
            placeName = rs.getString("place_name"),
            placeNote = rs.getString("place_note"),
            eventTime = rs.getObject("event_time", OffsetDateTime::class.java).toInstant(),
            custody = rs.getString("custody")?.let(Custody::valueOf),
            status = ItemStatus.valueOf(rs.getString("status")),
            createdAt = rs.getObject("created_at", OffsetDateTime::class.java).toInstant(),
            expiresAt = rs.getObject("expires_at", OffsetDateTime::class.java).toInstant(),
            claimQuestion = rs.getString("claim_question"),
            hiddenAt = rs.getObject("hidden_at", OffsetDateTime::class.java)?.toInstant(),
        )
    }

    fun insert(reporterId: UUID, req: CreateItemRequest, now: Instant, expiresAt: Instant): UUID =
        jdbc.sql(
            """
            INSERT INTO items (type, reporter_id, title, description, category, attributes,
                               place_id, place_note, event_time, custody, created_at, expires_at, claim_question)
            VALUES (:type, :reporterId, :title, :description, :category, CAST(:attributes AS jsonb),
                    :placeId, :placeNote, :eventTime, :custody, :createdAt, :expiresAt, :claimQuestion)
            RETURNING id
            """,
        )
            .param("type", req.type.name)
            .param("reporterId", reporterId)
            .param("title", req.title.trim())
            .param("description", req.description.trim())
            .param("category", req.category.name)
            .param("attributes", json.writeValueAsString(req.attributes))
            .param("placeId", req.placeId)
            .param("placeNote", req.placeNote?.trim()?.ifEmpty { null })
            .param("eventTime", req.eventTime.toUtc())
            .param("custody", req.custody?.name)
            .param("createdAt", now.toUtc())
            .param("expiresAt", expiresAt.toUtc())
            .param("claimQuestion", req.claimQuestion?.trim()?.ifEmpty { null })
            .query(UUID::class.java)
            .single()

    fun findById(id: UUID): Item? =
        jdbc.sql("$select WHERE i.id = :id")
            .param("id", id)
            .query(mapper)
            .optional()
            .orElse(null)

    /**
     * Like findById, but locks the item row until the transaction ends. `OF i` locks only the
     * item: PostgreSQL won't lock the nullable side of a LEFT JOIN, and places needn't be locked.
     */
    fun findByIdForUpdate(id: UUID): Item? =
        jdbc.sql("$select WHERE i.id = :id FOR UPDATE OF i")
            .param("id", id)
            .query(mapper)
            .optional()
            .orElse(null)

    /**
     * Open, unexpired items, newest first, using keyset pagination: instead of
     * "skip 40 rows" (OFFSET), ask for rows that come after the last one seen.
     * It stays fast on deep pages and never repeats or skips items when new ones arrive.
     */
    fun findFeed(filter: FeedFilter, cursor: FeedCursor?, limit: Int, now: Instant): List<Item> {
        val where = mutableListOf("i.status = 'OPEN'", "i.expires_at > :now", "i.hidden_at IS NULL")
        val params = mutableMapOf<String, Any>("now" to now.toUtc(), "limit" to limit)

        filter.type?.let { where += "i.type = :type"; params["type"] = it.name }
        filter.category?.let { where += "i.category = :category"; params["category"] = it.name }
        return page(where, params, cursor)
    }

    /**
     * Everything one user reported, in any status and including expired items (until the
     * cleanup job deletes them), newest first. A user has few items, so the existing
     * reporter_id index is enough; no extra index for the sort.
     */
    fun findByReporter(reporterId: UUID, cursor: FeedCursor?, limit: Int): List<Item> =
        page(mutableListOf("i.reporter_id = :reporterId"), mutableMapOf("reporterId" to reporterId, "limit" to limit), cursor)

    /** Shared by both lists: adds the keyset condition, newest-first order and the limit. */
    private fun page(where: MutableList<String>, params: MutableMap<String, Any>, cursor: FeedCursor?): List<Item> {
        cursor?.let {
            // Row comparison: (a, b) < (x, y) means a < x, or a = x and b < y
            where += "(i.created_at, i.id) < (:cursorCreatedAt, :cursorId)"
            params["cursorCreatedAt"] = it.createdAt.toUtc()
            params["cursorId"] = it.id
        }

        return jdbc.sql(
            """
            $select
            WHERE ${where.joinToString(" AND ")}
            ORDER BY i.created_at DESC, i.id DESC
            LIMIT :limit
            """,
        )
            .params(params)
            .query(mapper)
            .list()
    }

    /**
     * Ids of items that expired before [cutoff], locked for deletion. SKIP LOCKED makes a second
     * server running the same job take different rows instead of waiting for these ones.
     */
    fun lockExpiredIds(cutoff: Instant, limit: Int): List<UUID> =
        jdbc.sql(
            """
            SELECT id FROM items
            WHERE expires_at < :cutoff
            ORDER BY expires_at
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """,
        )
            .param("cutoff", cutoff.toUtc())
            .param("limit", limit)
            .query(UUID::class.java)
            .list()
            .filterNotNull()

    fun deleteAll(ids: Collection<UUID>): Int =
        if (ids.isEmpty()) 0 else jdbc.sql("DELETE FROM items WHERE id IN (:ids)").param("ids", ids).update()

    /** Returns false if the item isn't there. Callers check type and status first. */
    fun updateCustody(id: UUID, custody: Custody): Boolean =
        jdbc.sql("UPDATE items SET custody = :custody WHERE id = :id")
            .param("custody", custody.name)
            .param("id", id)
            .update() == 1

    /** Claims: an approved claim takes the item out of the feed. */
    fun updateStatus(id: UUID, status: ItemStatus): Boolean =
        jdbc.sql("UPDATE items SET status = :status WHERE id = :id")
            .param("status", status.name)
            .param("id", id)
            .update() == 1

    /** Moderation (decision 0022): hide an item from everyone but its reporter and staff, or show it again. */
    fun setHidden(id: UUID, at: Instant?): Boolean =
        jdbc.sql("UPDATE items SET hidden_at = :at WHERE id = :id")
            .param("at", at?.toUtc())
            .param("id", id)
            .update() == 1

    fun delete(id: UUID): Boolean =
        jdbc.sql("DELETE FROM items WHERE id = :id").param("id", id).update() == 1

    // The PostgreSQL driver accepts OffsetDateTime for timestamptz, but not Instant.
    private fun Instant.toUtc(): OffsetDateTime = atOffset(ZoneOffset.UTC)
}
