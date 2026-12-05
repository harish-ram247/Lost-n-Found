package com.lostnfound.api.moderation

import com.lostnfound.api.item.ItemResponse
import com.lostnfound.api.user.Role
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Instant
import java.util.UUID

/** Why a member reports an item. */
enum class ReportReason { SPAM, OFFENSIVE, FAKE, PERSONAL_INFO, OTHER }

enum class ModerationAction { HIDE_ITEM, RESTORE_ITEM, REMOVE_ITEM, BLOCK_USER, UNBLOCK_USER }

data class CreateReportRequest(
    val reason: ReportReason,
    @Size(max = 300) val note: String? = null,
)

/** Staff only: block a user for some days. The reason is shown to them. */
data class BlockRequest(
    @Min(1) @Max(365) val days: Int,
    @NotBlank @Size(min = 3, max = 300) val reason: String,
)

/**
 * One report as staff see it. Who made it is left out on purpose: staff judge the item,
 * not the reporter, and a reporter shouldn't fear being named to the poster.
 */
data class ReportSummary(val reason: ReportReason, val note: String?, val createdAt: Instant)

data class UserRef(val id: UUID, val email: String)

/** An item in the staff review queue, with its open reports. */
data class ReportedItemResponse(
    val item: ItemResponse,
    /** Who posted it, so staff can block them if the post was abuse. */
    val postedBy: UserRef,
    val reports: List<ReportSummary>,
)

data class ReportQueueResponse(val items: List<ReportedItemResponse>)

/** A user as staff see them on the admin screen. */
data class AdminUserResponse(
    val id: UUID,
    val email: String,
    val displayName: String?,
    val role: Role,
    val blockedUntil: Instant?,
    val blockedReason: String?,
    /** Rejected claims in the claim-pause window (decision 0006), after any reset by staff. */
    val recentRejectedClaims: Int,
    /** Open reports against this user's items. */
    val openReportsAgainst: Int,
)

data class AdminUserListResponse(val users: List<AdminUserResponse>)

@ConfigurationProperties("app.moderation")
data class ModerationProperties(
    /** Open reports from this many different people hide an item until staff review it. */
    val hideAfterReports: Int = 3,
    /** Reports one person can make per day. */
    val reportsPerUserPerDay: Int = 10,
    /** Users with at least this many recent rejected claims or open reports appear on the admin screen. */
    val flagThreshold: Int = 2,
)
