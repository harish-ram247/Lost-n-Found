package com.lostnfound.api.moderation

import com.lostnfound.api.claim.ClaimProperties
import com.lostnfound.api.error.BadRequestException
import com.lostnfound.api.error.ConflictException
import com.lostnfound.api.error.ForbiddenException
import com.lostnfound.api.error.NotFoundException
import com.lostnfound.api.error.TooManyRequestsException
import com.lostnfound.api.item.Item
import com.lostnfound.api.item.ItemRepository
import com.lostnfound.api.item.ItemService
import com.lostnfound.api.notify.NotificationOutbox
import com.lostnfound.api.notify.NotificationType
import com.lostnfound.api.user.AppUser
import com.lostnfound.api.user.UserRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.util.UUID

/**
 * Abuse reports and the staff tools that act on them (decision 0022).
 *
 * Members report; enough different reporters hide an item at once; staff then restore or remove
 * it, and can block the person behind it. Every action lands in the moderation log.
 */
@Service
class ModerationService(
    private val reports: ReportRepository,
    private val items: ItemRepository,
    private val itemService: ItemService,
    private val users: UserRepository,
    private val log: ModerationLog,
    private val outbox: NotificationOutbox,
    private val props: ModerationProperties,
    private val claimProps: ClaimProperties,
    private val clock: Clock,
) {

    /** Lock order as in ClaimService: user, then item. */
    @Transactional
    fun report(user: AppUser, itemId: UUID, req: CreateReportRequest) {
        user.requireNotBlocked()
        // Serialises this user's reports, so the daily limit can't be beaten with parallel requests.
        users.lock(user.id)
        // Serialises reports on this item, so the third report hides it exactly once.
        val item = items.findByIdForUpdate(itemId)
        if (item == null || (item.hiddenAt != null && item.reporterId != user.id && !user.isStaffOrAdmin)) {
            throw NotFoundException("Item not found.")
        }
        if (item.reporterId == user.id) throw BadRequestException("You can't report your own item. Delete it instead.")
        if (reports.exists(item.id, user.id)) throw ConflictException("You've already reported this item.")
        val now = clock.instant()
        if (reports.countByReporterSince(user.id, now.minus(Duration.ofDays(1))) >= props.reportsPerUserPerDay) {
            throw TooManyRequestsException("You can report up to ${props.reportsPerUserPerDay} items a day. Try again tomorrow.")
        }

        reports.insert(item.id, user.id, req.reason, req.note?.trim()?.ifEmpty { null }, now)

        val open = reports.countOpen(item.id)
        if (item.hiddenAt == null && open >= props.hideAfterReports) hide(item, open)
    }

    /**
     * Enough different people agree: take it out of the feed now, and let staff decide. One person
     * can't hide anything, and a hidden item is only hidden, so a wrong hide is undone by Restore.
     */
    private fun hide(item: Item, reportCount: Int) {
        items.setHidden(item.id, clock.instant())
        log.record(null, ModerationAction.HIDE_ITEM, itemId = item.id, userId = item.reporterId, reason = "$reportCount reports")
        // Grouped (decision 0021): one push per staff member until they've looked at the list.
        users.staffIds().forEach { staff ->
            outbox.enqueueGrouped(
                staff, NotificationType.ITEMS_HIDDEN, groupKey = "items-hidden",
                data = mapOf("itemId" to item.id.toString()),
            ) { count ->
                if (count == 1) "Item hidden for review" to "\"${short(item.title)}\" was reported by $reportCount people and is hidden. Review it."
                else "Items hidden for review" to "$count items were reported and hidden. Review them."
            }
        }
    }

    /** Staff: items with open reports, worst first. */
    fun queue(staff: AppUser): ReportQueueResponse {
        staff.requireStaff("Only staff can review reports.")
        val ids = reports.queueItemIds(QUEUE_LIMIT)
        val byId = ids.mapNotNull(items::findById).associateBy(Item::id)
        val found = ids.mapNotNull(byId::get)
        val responses = itemService.responses(found, staff.id)
        val reportsBy = reports.openReportsFor(ids)
        val posters = found.map(Item::reporterId).distinct().mapNotNull(users::findById).associateBy(AppUser::id)
        return ReportQueueResponse(
            found.zip(responses).mapNotNull { (item, response) ->
                val poster = posters[item.reporterId] ?: return@mapNotNull null
                ReportedItemResponse(response, UserRef(poster.id, poster.email), reportsBy[item.id].orEmpty())
            },
        )
    }

    /**
     * Staff looked and the item is fine: show it again and close its reports. Repeating it is
     * harmless. Those reporters can't report it again (one report per person per item, ever).
     */
    @Transactional
    fun restore(staff: AppUser, itemId: UUID): Item {
        staff.requireStaff("Only staff can restore items.")
        val item = items.findByIdForUpdate(itemId) ?: throw NotFoundException("Item not found.")
        val dismissed = reports.dismissOpen(item.id)
        if (item.hiddenAt != null) items.setHidden(item.id, null)
        if (item.hiddenAt != null || dismissed > 0) {
            log.record(staff.id, ModerationAction.RESTORE_ITEM, itemId = item.id, userId = item.reporterId, reason = "$dismissed reports dismissed")
        }
        return items.findById(item.id)!!
    }

    /** Staff: users worth a look, or one user by email. */
    fun users(staff: AppUser, email: String?): AdminUserListResponse {
        staff.requireStaff("Only staff can see user accounts.")
        return AdminUserListResponse(
            reports.adminUsers(rejectionSince(), props.flagThreshold, email?.trim()?.ifEmpty { null }, USERS_LIMIT),
        )
    }

    /** Blocking again replaces the end date and reason. */
    @Transactional
    fun block(staff: AppUser, userId: UUID, req: BlockRequest): AdminUserResponse {
        staff.requireStaff("Only staff can block accounts.")
        val target = users.findByIdForUpdate(userId) ?: throw NotFoundException("User not found.")
        if (target.id == staff.id) throw BadRequestException("You can't block yourself.")
        // Staff accounts are managed by role changes (decision 0016), not blocks: one staff member
        // shouldn't be able to lock another out.
        if (target.isStaffOrAdmin) throw ForbiddenException("Staff accounts can't be blocked. An admin changes roles instead.")
        val reason = req.reason.trim()
        users.setBlock(target.id, clock.instant().plus(Duration.ofDays(req.days.toLong())), reason)
        log.record(staff.id, ModerationAction.BLOCK_USER, userId = target.id, reason = "${req.days} days: $reason")
        return adminView(target.email)
    }

    /**
     * Ends a block, and also lifts an automatic claim pause (decision 0006): rejected claims
     * before now stop counting. Both are "staff looked and this person is fine".
     */
    @Transactional
    fun unblock(staff: AppUser, userId: UUID): AdminUserResponse {
        staff.requireStaff("Only staff can unblock accounts.")
        val target = users.findByIdForUpdate(userId) ?: throw NotFoundException("User not found.")
        users.setBlock(target.id, null, null)
        users.setClaimsReset(target.id, clock.instant())
        log.record(staff.id, ModerationAction.UNBLOCK_USER, userId = target.id)
        return adminView(target.email)
    }

    private fun adminView(email: String) =
        reports.adminUsers(rejectionSince(), props.flagThreshold, email, 1).single()

    private fun rejectionSince() = clock.instant().minus(claimProps.rejectionWindow)

    private fun short(title: String) = if (title.length <= 40) title else title.take(39) + "…"

    companion object {
        const val QUEUE_LIMIT = 50
        const val USERS_LIMIT = 50
    }
}
