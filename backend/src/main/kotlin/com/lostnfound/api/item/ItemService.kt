package com.lostnfound.api.item

import com.lostnfound.api.config.CleanupProperties
import com.lostnfound.api.config.ItemProperties
import com.lostnfound.api.error.BadRequestException
import com.lostnfound.api.error.ConflictException
import com.lostnfound.api.error.ForbiddenException
import com.lostnfound.api.error.NotFoundException
import com.lostnfound.api.moderation.ModerationAction
import com.lostnfound.api.moderation.ModerationLog
import com.lostnfound.api.photo.PhotoService
import com.lostnfound.api.place.PlaceRepository
import com.lostnfound.api.user.AppUser
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.UUID

@Service
class ItemService(
    private val items: ItemRepository,
    private val places: PlaceRepository,
    private val props: ItemProperties,
    private val clock: Clock,
    private val photos: PhotoService,
    private val cleanup: CleanupProperties,
    private val moderationLog: ModerationLog,
) {

    /** API responses for a list of items, with all their photos loaded in one query. */
    fun responses(list: List<Item>, viewerId: UUID): List<ItemResponse> {
        val byItem = photos.photosFor(list.map(Item::id))
        val grace = Duration.ofDays(cleanup.graceDays)
        return list.map { it.toResponse(viewerId, grace, byItem[it.id].orEmpty()) }
    }

    @Transactional
    fun create(user: AppUser, req: CreateItemRequest): Item {
        user.requireNotBlocked()
        validate(req)
        // "At the security desk" sends people to the desk, so only the desk may say it (decision 0016).
        if (req.custody == Custody.AT_DESK) {
            user.requireStaff("Only security desk staff can post an item as at the desk. Choose WITH_FINDER.")
        }
        val now = clock.instant()
        val id = items.insert(user.id, req, now, now.plus(Duration.ofDays(props.lifetimeDays)))
        return items.findById(id) ?: error("Item $id missing right after insert")
    }

    fun get(id: UUID): Item = items.findById(id) ?: throw NotFoundException("Item not found.")

    /**
     * An item as [viewer] may see it. A hidden item (decision 0022) is "not found" to everyone but
     * its reporter and staff, the same answer as a deleted one, so the page reveals nothing.
     */
    fun get(id: UUID, viewer: AppUser): Item {
        val item = get(id)
        if (item.hiddenAt != null && item.reporterId != viewer.id && !viewer.isStaffOrAdmin) {
            throw NotFoundException("Item not found.")
        }
        return item
    }

    fun feed(filter: FeedFilter, cursor: String?, limit: Int): Pair<List<Item>, String?> =
        paged(cursor, limit) { c -> items.findFeed(filter, c, limit, clock.instant()) }

    /** The signed-in user's own reports, whatever their status. */
    fun mine(user: AppUser, cursor: String?, limit: Int): Pair<List<Item>, String?> =
        paged(cursor, limit) { c -> items.findByReporter(user.id, c, limit) }

    private fun paged(cursor: String?, limit: Int, load: (FeedCursor?) -> List<Item>): Pair<List<Item>, String?> {
        if (limit !in 1..MAX_PAGE_SIZE) throw BadRequestException("limit must be between 1 and $MAX_PAGE_SIZE.")
        val page = load(cursor?.let(::decodeCursor))
        // A full page means there may be more; a short page is the end of the list.
        val next = if (page.size == limit) page.last().let { encodeCursor(FeedCursor(it.createdAt, it.id)) } else null
        return page to next
    }

    @Transactional
    fun delete(user: AppUser, id: UUID) {
        val item = get(id)
        if (item.reporterId != user.id && !user.isStaffOrAdmin) {
            throw ForbiddenException("You can only delete items you reported.")
        }
        val photoIds = photos.photosFor(listOf(id))[id].orEmpty().map { it.id }
        items.delete(id) // photo rows (and any reports) go too (ON DELETE CASCADE)
        // Staff removing someone else's item is a moderation action: keep a record (decision 0022).
        if (item.reporterId != user.id) {
            moderationLog.record(user.id, ModerationAction.REMOVE_ITEM, itemId = id, userId = item.reporterId, reason = item.title)
        }
        photos.deleteFilesAfterCommit(photoIds)
    }

    /**
     * Desk staff record that a finder handed an item in (AT_DESK), or undo a mistake (WITH_FINDER).
     * Lock the row so a delete or cleanup running at the same moment can't interleave.
     */
    @Transactional
    fun setCustody(user: AppUser, id: UUID, custody: Custody): Item {
        user.requireStaff("Only security desk staff can change where an item is held.")
        val item = items.findByIdForUpdate(id) ?: throw NotFoundException("Item not found.")
        if (item.type != ItemType.FOUND) throw BadRequestException("Only found items have custody.")
        if (item.status != ItemStatus.OPEN) throw ConflictException("This item is ${item.status.name.lowercase()}; its custody can't change.")
        if (item.custody != custody) items.updateCustody(id, custody)
        return get(id)
    }

    /** Rules that need more than one field, or the database, to check. */
    private fun validate(req: CreateItemRequest) {
        when (req.type) {
            ItemType.FOUND -> if (req.custody == null) {
                throw BadRequestException("Say who is holding a found item: custody is WITH_FINDER or AT_DESK.")
            }
            ItemType.LOST -> {
                if (req.custody != null) throw BadRequestException("custody only applies to found items.")
                if (req.claimQuestion != null) throw BadRequestException("claimQuestion only applies to found items.")
            }
        }
        if (req.placeId == null && req.placeNote.isNullOrBlank()) {
            throw BadRequestException("Give a place or a short note on where.")
        }
        if (req.placeId != null && !places.exists(req.placeId)) {
            throw BadRequestException("Unknown place.")
        }
        val now = clock.instant()
        if (req.eventTime.isAfter(now.plus(CLOCK_SKEW))) {
            throw BadRequestException("eventTime can't be in the future.")
        }
        if (req.eventTime.isBefore(now.minus(MAX_EVENT_AGE))) {
            throw BadRequestException("eventTime is more than ${MAX_EVENT_AGE.toDays()} days ago.")
        }
        if (req.attributes.size > MAX_ATTRIBUTES ||
            req.attributes.any { (k, v) -> k.isBlank() || k.length > 40 || v.length > 100 }
        ) {
            throw BadRequestException("Up to $MAX_ATTRIBUTES attributes; keys up to 40 characters, values up to 100.")
        }
    }

    private fun encodeCursor(c: FeedCursor): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString("${c.createdAt}|${c.id}".toByteArray())

    private fun decodeCursor(s: String): FeedCursor =
        try {
            val (time, id) = String(Base64.getUrlDecoder().decode(s)).split('|', limit = 2)
            FeedCursor(Instant.parse(time), UUID.fromString(id))
        } catch (e: Exception) {
            throw BadRequestException("Invalid cursor.")
        }

    companion object {
        const val MAX_PAGE_SIZE = 50
        const val MAX_ATTRIBUTES = 10
        private val CLOCK_SKEW: Duration = Duration.ofMinutes(5)
        private val MAX_EVENT_AGE: Duration = Duration.ofDays(90)
    }
}
