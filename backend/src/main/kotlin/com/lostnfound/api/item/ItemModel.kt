package com.lostnfound.api.item

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import com.lostnfound.api.photo.Photo
import com.lostnfound.api.photo.PhotoResponse
import com.lostnfound.api.photo.toResponse
import java.time.Duration
import java.time.Instant
import java.util.UUID

enum class ItemType { LOST, FOUND }

enum class Category { ELECTRONICS, ID_CARD, WALLET, KEYS, BAG, CLOTHING, BOTTLE, BOOKS, JEWELLERY, OTHER }

/** Who is holding a found item. */
enum class Custody { WITH_FINDER, AT_DESK }

enum class ItemStatus { OPEN, CLAIMED, RETURNED, CLOSED }

/** A row of the `items` table, with the place name joined in. */
data class Item(
    val id: UUID,
    val type: ItemType,
    val reporterId: UUID,
    val title: String,
    val description: String,
    val category: Category,
    val attributes: Map<String, String>,
    val placeId: UUID?,
    val placeName: String?,
    val placeNote: String?,
    val eventTime: Instant,
    val custody: Custody?,
    val status: ItemStatus,
    val createdAt: Instant,
    val expiresAt: Instant,
    /** The finder's question for claimants; null means the default question (decision 0018). */
    val claimQuestion: String?,
    /** Hidden after enough reports, until staff review it (decision 0022). Null: visible. */
    val hiddenAt: Instant? = null,
)

/** What the app sends to report a lost or found item. Field rules are checked by @Valid. */
data class CreateItemRequest(
    val type: ItemType,
    @NotBlank @Size(min = 3, max = 80) val title: String,
    @NotBlank @Size(max = 1000) val description: String,
    val category: Category,
    val attributes: Map<String, String> = emptyMap(),
    val placeId: UUID? = null,
    @Size(max = 200) val placeNote: String? = null,
    /** When the item was lost or found. */
    val eventTime: Instant,
    /** Required for FOUND items, must be absent for LOST items. */
    val custody: Custody? = null,
    /**
     * FOUND items only: a question only the owner can answer, e.g. "What's on the keyring?".
     * Everyone can read it, so it must not give the answer away.
     */
    @Size(min = 5, max = 200) val claimQuestion: String? = null,
)

/** Staff only: where a found item is now held. */
data class SetCustodyRequest(val custody: Custody)

data class PlaceRef(val id: UUID, val name: String)

/**
 * What the API returns for an item. The reporter's identity and contact details are
 * deliberately left out: they are only shared after a claim is accepted (Phase 3).
 */
data class ItemResponse(
    val id: UUID,
    val type: ItemType,
    val title: String,
    val description: String,
    val category: Category,
    val attributes: Map<String, String>,
    val place: PlaceRef?,
    val placeNote: String?,
    val eventTime: Instant,
    val custody: Custody?,
    val status: ItemStatus,
    val createdAt: Instant,
    val expiresAt: Instant,
    /** When the item and its photos are deleted from the server (decision 0014). */
    val deletesAt: Instant,
    /** True when the signed-in user reported this item. */
    val mine: Boolean,
    /** FOUND items: what a claimant must answer (the finder's question, or the default). Null for LOST. */
    val claimQuestion: String?,
    /** In display order. Fetch each with GET /api/photos/{id}. */
    val photos: List<PhotoResponse>,
    /**
     * Hidden from the feed after several reports, until staff review it (decision 0022). Only the
     * item's reporter and staff can see a hidden item, so only they ever see true here.
     */
    val hidden: Boolean,
)

/** Used when the finder didn't set a question. */
const val DEFAULT_CLAIM_QUESTION =
    "Describe something about it that only the owner would know: marks, contents, lock screen, engraving."

data class ItemPage(val items: List<ItemResponse>, val nextCursor: String?)

fun Item.toResponse(viewerId: UUID, deleteAfterExpiry: Duration, photos: List<Photo> = emptyList()) = ItemResponse(
    id = id,
    type = type,
    title = title,
    description = description,
    category = category,
    attributes = attributes,
    place = if (placeId != null && placeName != null) PlaceRef(placeId, placeName) else null,
    placeNote = placeNote,
    eventTime = eventTime,
    custody = custody,
    status = status,
    createdAt = createdAt,
    expiresAt = expiresAt,
    deletesAt = expiresAt.plus(deleteAfterExpiry),
    mine = reporterId == viewerId,
    claimQuestion = if (type == ItemType.FOUND) claimQuestion ?: DEFAULT_CLAIM_QUESTION else null,
    photos = photos.map { it.toResponse() },
    hidden = hiddenAt != null,
)
