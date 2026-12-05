package com.lostnfound.api.claim

import com.lostnfound.api.error.BadRequestException
import com.lostnfound.api.error.ConflictException
import com.lostnfound.api.error.ForbiddenException
import com.lostnfound.api.error.NotFoundException
import com.lostnfound.api.error.TooManyRequestsException
import com.lostnfound.api.item.Custody
import com.lostnfound.api.item.DEFAULT_CLAIM_QUESTION
import com.lostnfound.api.item.Item
import com.lostnfound.api.item.ItemRepository
import com.lostnfound.api.item.ItemStatus
import com.lostnfound.api.item.ItemType
import com.lostnfound.api.notify.NotificationOutbox
import com.lostnfound.api.notify.NotificationType
import com.lostnfound.api.user.AppUser
import com.lostnfound.api.user.UserRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * Who approves or rejects claims on an item. The ONE place this rule lives (decision 0018):
 * the app asks the server (`canDecide`), and notifications go to [decidersOf].
 *
 * Items held at the security desk are decided by desk staff, who hold the item and check
 * student ID at handover. Otherwise the finder decides. Worked out at decision time, not stored,
 * so a finder's item handed in to the desk later moves to staff automatically.
 */
object ClaimRules {
    fun canDecide(item: Item, user: AppUser): Boolean =
        if (item.custody == Custody.AT_DESK) user.isStaffOrAdmin else item.reporterId == user.id

    fun decidersOf(item: Item, staffIds: () -> List<UUID>): List<UUID> =
        if (item.custody == Custody.AT_DESK) staffIds() else listOf(item.reporterId)
}

@Service
class ClaimService(
    private val claims: ClaimRepository,
    private val items: ItemRepository,
    private val users: UserRepository,
    private val outbox: NotificationOutbox,
    private val props: ClaimProperties,
    private val clock: Clock,
) {

    /**
     * Lock order, to avoid deadlocks: user, then item, then claim. Every method here takes
     * locks in that order (or a suffix of it).
     */
    @Transactional
    fun create(user: AppUser, itemId: UUID, answer: String): Claim {
        user.requireNotBlocked()
        // Serialises this user's claims, so "5 a day" can't become 6 with two requests at once.
        users.lock(user.id)
        // Serialises claims and decisions on this item: the per-item count, and no claim after approval.
        val item = items.findByIdForUpdate(itemId) ?: throw NotFoundException("Item not found.")
        val now = clock.instant()

        if (item.type != ItemType.FOUND) throw BadRequestException("Only found items can be claimed.")
        if (item.reporterId == user.id) throw BadRequestException("You can't claim an item you reported.")
        if (item.status != ItemStatus.OPEN || item.expiresAt.isBefore(now)) {
            throw ConflictException("This item can't be claimed any more.")
        }
        // Hidden after reports (decision 0022): as good as gone until staff restore it.
        if (item.hiddenAt != null) throw NotFoundException("Item not found.")
        if (claims.hasActive(item.id, user.id)) throw ConflictException("You already have a claim on this item.")
        if (claims.wasRejected(item.id, user.id)) {
            throw ConflictException("Your claim on this item was not accepted, so you can't claim it again.")
        }
        // Staff can lift a pause for an honest user: rejections before claimsResetAt don't count.
        val windowStart = maxOf(now.minus(props.rejectionWindow), user.claimsResetAt ?: Instant.EPOCH)
        if (claims.countRejectedSince(user.id, windowStart) >= props.rejectionsBeforeBlock) {
            throw TooManyRequestsException(
                "Several of your recent claims were not accepted, so claiming is paused for a few days. " +
                    "If this is a mistake, visit the security desk.",
            )
        }
        if (claims.countCreatedSince(user.id, now.minus(Duration.ofDays(1))) >= props.perUserPerDay) {
            throw TooManyRequestsException("You can make up to ${props.perUserPerDay} claims a day. Try again tomorrow.")
        }
        if (claims.countPending(item.id) >= props.pendingPerItem) {
            throw TooManyRequestsException("This item already has several claims waiting. Try again later.")
        }

        val id = claims.insert(item.id, user.id, item.claimQuestion ?: DEFAULT_CLAIM_QUESTION, answer.trim(), now)
        // Same transaction as the claim: both are saved, or neither (decision 0019).
        // Grouped per item (decision 0021): the first claim pushes; more claims before the decider
        // has looked only update the count, so a popular item doesn't flood their phone.
        ClaimRules.decidersOf(item, users::staffIds).forEach { decider ->
            outbox.enqueueGrouped(
                decider, NotificationType.CLAIM_RECEIVED,
                groupKey = "claims:${item.id}",
                data = mapOf("itemId" to item.id.toString(), "claimId" to id.toString()),
            ) { count ->
                if (count == 1) "New claim" to "Someone says \"${short(item.title)}\" is theirs. Check their answer."
                else "New claims" to "$count people say \"${short(item.title)}\" is theirs. Check their answers."
            }
        }
        return claims.findById(id) ?: error("Claim $id missing right after insert")
    }

    /** For the item page: a decider sees every claim, anyone else only their own. */
    fun forItem(user: AppUser, itemId: UUID): Pair<Boolean, List<Claim>> {
        val item = items.findById(itemId) ?: throw NotFoundException("Item not found.")
        val canDecide = ClaimRules.canDecide(item, user)
        return canDecide to if (canDecide) claims.findByItem(itemId) else claims.findByItemAndClaimant(itemId, user.id)
    }

    fun mine(user: AppUser): List<Claim> = claims.findByClaimant(user.id, MY_CLAIMS_LIMIT)

    /**
     * Two deciders pressing Approve on different claims at the same moment: both lock the item
     * row, so one waits for the other. The second then sees the item CLAIMED and gets 409. The
     * unique index on approved claims would catch it even if this locking were wrong.
     */
    @Transactional
    fun approve(user: AppUser, claimId: UUID): Claim {
        val (item, claim) = lockItemAndClaim(claimId)
        if (!ClaimRules.canDecide(item, user)) throw notDecider(item)
        when (claim.status) {
            ClaimStatus.APPROVED -> return claim // a retried request: same answer, nothing changes
            ClaimStatus.PENDING -> {}
            else -> throw ConflictException("This claim was already ${claim.status.name.lowercase()}.")
        }
        if (item.status != ItemStatus.OPEN) throw ConflictException("Another claim on this item was already approved.")

        val now = clock.instant()
        claims.decide(claim.id, ClaimStatus.APPROVED, user.id, now, null)
        items.updateStatus(item.id, ItemStatus.CLAIMED)
        val data = mapOf("itemId" to item.id.toString(), "claimId" to claim.id.toString())
        outbox.enqueue(
            claim.claimantId, NotificationType.CLAIM_APPROVED,
            title = "Claim approved",
            body = "Your claim on \"${short(item.title)}\" was approved. Open the app to see how to collect it.",
            data = data,
        )
        claims.closeOtherPending(item.id, now).forEach { other ->
            outbox.enqueue(
                other, NotificationType.CLAIM_REJECTED,
                title = "Claim closed",
                body = "\"${short(item.title)}\" was returned to someone else.",
                data = mapOf("itemId" to item.id.toString()),
            )
        }
        return claims.findById(claim.id)!!
    }

    @Transactional
    fun reject(user: AppUser, claimId: UUID, note: String?): Claim {
        val (item, claim) = lockItemAndClaim(claimId)
        if (!ClaimRules.canDecide(item, user)) throw notDecider(item)
        when (claim.status) {
            ClaimStatus.REJECTED -> return claim
            ClaimStatus.PENDING -> {}
            else -> throw ConflictException("This claim was already ${claim.status.name.lowercase()}.")
        }
        claims.decide(claim.id, ClaimStatus.REJECTED, user.id, clock.instant(), note?.trim()?.ifEmpty { null })
        outbox.enqueue(
            claim.claimantId, NotificationType.CLAIM_REJECTED,
            title = "Claim not accepted",
            body = "Your claim on \"${short(item.title)}\" was not accepted.",
            data = mapOf("itemId" to item.id.toString(), "claimId" to claim.id.toString()),
        )
        return claims.findById(claim.id)!!
    }

    @Transactional
    fun withdraw(user: AppUser, claimId: UUID): Claim {
        val (_, claim) = lockItemAndClaim(claimId)
        // 404, not 403: don't confirm to others that the claim exists
        if (claim.claimantId != user.id) throw NotFoundException("Claim not found.")
        when (claim.status) {
            ClaimStatus.WITHDRAWN -> return claim
            ClaimStatus.PENDING -> {}
            else -> throw ConflictException("This claim was already ${claim.status.name.lowercase()}.")
        }
        claims.decide(claim.id, ClaimStatus.WITHDRAWN, user.id, clock.instant(), null)
        return claims.findById(claim.id)!!
    }

    /** Item first, then claim: the same order as create(), so two transactions never wait on each other in a circle. */
    private fun lockItemAndClaim(claimId: UUID): Pair<Item, Claim> {
        val unlocked = claims.findById(claimId) ?: throw NotFoundException("Claim not found.")
        val item = items.findByIdForUpdate(unlocked.itemId) ?: throw NotFoundException("Claim not found.")
        val claim = claims.findByIdForUpdate(claimId) ?: throw NotFoundException("Claim not found.")
        return item to claim
    }

    private fun notDecider(item: Item) = ForbiddenException(
        if (item.custody == Custody.AT_DESK) "Security desk staff decide claims on items held at the desk."
        else "Only the person who found this item can decide claims on it.",
    )

    /** Item titles go in notifications; keep them short. They are public in the feed already. */
    private fun short(title: String) = if (title.length <= 40) title else title.take(39) + "…"

    companion object {
        const val MY_CLAIMS_LIMIT = 100
    }
}
