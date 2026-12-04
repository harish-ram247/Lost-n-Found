package com.lostnfound.api.photo

import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.util.UUID

data class Photo(val id: UUID, val itemId: UUID, val position: Int, val width: Int, val height: Int)

@Repository
class PhotoRepository(private val jdbc: JdbcClient) {

    private val mapper = RowMapper { rs, _ ->
        Photo(
            id = rs.getObject("id", UUID::class.java),
            itemId = rs.getObject("item_id", UUID::class.java),
            position = rs.getInt("position"),
            width = rs.getInt("width"),
            height = rs.getInt("height"),
        )
    }

    /**
     * Puts the photo in the item's lowest free slot (0, 1 or 2) and returns it,
     * or null when all three are taken. Two simultaneous uploads may pick the same slot;
     * the unique constraint then rejects one with DuplicateKeyException.
     */
    fun insertInFreeSlot(id: UUID, itemId: UUID, width: Int, height: Int): Int? =
        jdbc.sql(
            """
            INSERT INTO item_photos (id, item_id, position, width, height)
            SELECT :id, :itemId, slot, :width, :height
            FROM generate_series(0, 2) AS slot
            WHERE NOT EXISTS (SELECT 1 FROM item_photos p WHERE p.item_id = :itemId AND p.position = slot)
            ORDER BY slot
            LIMIT 1
            RETURNING position
            """,
        )
            .param("id", id)
            .param("itemId", itemId)
            .param("width", width)
            .param("height", height)
            .query(Int::class.java)
            .optional()
            .orElse(null)

    fun findById(id: UUID): Photo? =
        jdbc.sql("SELECT id, item_id, position, width, height FROM item_photos WHERE id = :id")
            .param("id", id)
            .query(mapper)
            .optional()
            .orElse(null)

    /** Photos for a whole page of items in one query, instead of one query per item (the "N+1" problem). */
    fun findByItemIds(itemIds: Collection<UUID>): List<Photo> {
        if (itemIds.isEmpty()) return emptyList()
        return jdbc.sql(
            "SELECT id, item_id, position, width, height FROM item_photos WHERE item_id IN (:ids) ORDER BY item_id, position",
        )
            .param("ids", itemIds)
            .query(mapper)
            .list()
    }

    fun delete(id: UUID): Boolean =
        jdbc.sql("DELETE FROM item_photos WHERE id = :id").param("id", id).update() == 1
}
