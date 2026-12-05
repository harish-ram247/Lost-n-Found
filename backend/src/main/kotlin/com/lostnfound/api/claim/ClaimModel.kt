package com.lostnfound.api.claim

import com.lostnfound.api.item.Custody
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * The claim state machine (decision 0018). PENDING is the only state that can change:
 *
 *     PENDING ──approve (decider)──▶ APPROVED
 *        │    ──reject (decider)───▶ REJECTED   (also when another claim on the item is approved)
 *        └────withdraw (claimant)──▶ WITHDRAWN
 */
enum class ClaimStatus { PENDING, APPROVED, REJECTED, WITHDRAWN }

/** A row of `claims`, with the item and user fields needed to show it. */
data class Claim(
    val id: UUID,
    val itemId: UUID,
    val claimantId: UUID,
    val question: String,
    val answer: String,
    val status: ClaimStatus,
    val createdAt: Instant,
    val decidedAt: Instant?,
    val decisionNote: String?,
    val itemTitle: String,
    val itemCustody: Custody?,
    val itemReporterId: UUID,
    /** Personal details: only shown to the other side after approval. */
    val claimantEmail: String,
    val reporterEmail: String,
)

data class CreateClaimRequest(
    @field:NotBlank @field:Size(min = 3, max = 500)
    val answer: String,
)

data class RejectClaimRequest(
    /** Optional, shown to the claimant. Keep it general: don't reveal the right answer. */
    @field:Size(max = 300)
    val note: String? = null,
)

data class ClaimResponse(
    val id: UUID,
    val itemId: UUID,
    val itemTitle: String,
    val status: ClaimStatus,
    val question: String,
    /** Only the claimant and whoever decides ever receive this. */
    val answer: String,
    val decisionNote: String?,
    val createdAt: Instant,
    val decidedAt: Instant?,
    /** True when the signed-in user made this claim. */
    val mine: Boolean,
    /** After approval: what to do next, for this viewer. */
    val handover: String?,
    /** After approval: the other side's email, so they can arrange the handover. Null before. */
    val contactEmail: String?,
)

/** Claims on one item, as the signed-in user may see them. */
data class ItemClaimsResponse(
    /** True if this user approves or rejects claims on the item (the finder, or desk staff). */
    val canDecide: Boolean,
    /** All claims for a decider; otherwise only the user's own. Newest first. */
    val claims: List<ClaimResponse>,
)

data class MyClaimsResponse(val claims: List<ClaimResponse>)

/** Spam limits from decision 0006. Starting values, to tune in the pilot. */
@ConfigurationProperties("app.claims")
data class ClaimProperties(
    /** New claims per user in any 24 hours. */
    val perUserPerDay: Int = 5,
    /** Pending claims one item can have at once. */
    val pendingPerItem: Int = 5,
    /** This many rejections within [rejectionWindow] blocks new claims... */
    val rejectionsBeforeBlock: Int = 3,
    /** ...until the oldest of them is older than this. */
    val rejectionWindow: Duration = Duration.ofDays(7),
)
